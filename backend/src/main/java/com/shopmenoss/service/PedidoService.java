package com.shopmenoss.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.shopmenoss.dto.CrearPedidoRequest;
import com.shopmenoss.dto.DetallePedidoRequest;
import com.shopmenoss.dto.DetallePedidoResponse;
import com.shopmenoss.dto.MetodoPagoRequest;
import com.shopmenoss.dto.PedidoResponse;
import com.shopmenoss.model.DetallePedido;
import com.shopmenoss.model.MetodoPago;
import com.shopmenoss.model.Pedido;
import com.shopmenoss.model.Producto;
import com.shopmenoss.model.Usuario;
import com.shopmenoss.repository.DetallePedidoRepository;
import com.shopmenoss.repository.PedidoRepository;
import com.shopmenoss.repository.UsuarioRepository;

import jakarta.persistence.EntityNotFoundException;

@Service
public class PedidoService {

    public record ResultadoCreacionPedido(PedidoResponse pedido, boolean creado) {}

    private static final BigDecimal COSTO_ENVIO = new BigDecimal("10.00");
    private static final int MAX_CLAVE_IDEMPOTENCIA = 64;

    private final PedidoRepository pedidoRepository;
    private final DetallePedidoRepository detallePedidoRepository;
    private final InventarioService inventarioService;
    private final UsuarioRepository usuarioRepository;

    private String correoActual() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getName().equals("anonymousUser")) {
            throw new AccessDeniedException("Inicia sesión");
        }
        return auth.getName();
    }

    public PedidoService(
            PedidoRepository pedidoRepository,
            DetallePedidoRepository detallePedidoRepository,
            InventarioService inventarioService,
            UsuarioRepository usuarioRepository
    ) {
        this.pedidoRepository = pedidoRepository;
        this.detallePedidoRepository = detallePedidoRepository;
        this.inventarioService = inventarioService;
        this.usuarioRepository = usuarioRepository;
    }

    @Transactional
    public PedidoResponse crearPedido(CrearPedidoRequest request) {
        return crearPedidoConIdempotencia(request, null).pedido();
    }

    @Transactional
    public ResultadoCreacionPedido crearPedidoConIdempotencia(CrearPedidoRequest request, String claveIdempotenciaRaw) {
        String claveIdempotencia = normalizarClaveIdempotencia(claveIdempotenciaRaw);

        Usuario usuario = usuarioRepository.findByCorreo(correoActual())
                .orElseThrow(() -> new AccessDeniedException("Usuario no disponible"));

        if (claveIdempotencia != null) {
            Optional<Pedido> existente = pedidoRepository
                    .findByUsuarioIdAndClaveIdempotencia(usuario.getId(), claveIdempotencia);
            if (existente.isPresent()) {
                Pedido pedidoExistente = existente.get();
                List<DetallePedido> detallesExistentes = detallePedidoRepository.findByPedidoId(pedidoExistente.getId());
                return new ResultadoCreacionPedido(construirResponse(pedidoExistente, detallesExistentes), false);
            }
        }

        Pedido pedido = new Pedido();
        pedido.setUsuario(usuario);
        pedido.setClaveIdempotencia(claveIdempotencia);
        pedido.setDireccion(request.getDireccion().trim());
        pedido.setReferencia(request.getReferencia() == null || request.getReferencia().isBlank()
                ? null : request.getReferencia().trim());
        pedido.setMetodoPago(MetodoPago.valueOf(request.getMetodoPago().name()));
        pedido.setFechaCreacion(LocalDateTime.now());

        // Consolida productos repetidos y ordena por productoId ascendente para evitar
        // deadlocks cuando dos compras concurrentes adquieren bloqueos PESSIMISTIC_WRITE.
        Map<Long, Integer> cantidadesPorProducto = new TreeMap<>();
        for (DetallePedidoRequest detalleRequest : request.getDetalles()) {
            cantidadesPorProducto.merge(detalleRequest.getProductoId(), detalleRequest.getCantidad(), Integer::sum);
        }

        BigDecimal subtotal = BigDecimal.ZERO;
        List<DetallePedido> detalles = new ArrayList<>();

        for (Map.Entry<Long, Integer> entry : cantidadesPorProducto.entrySet()) {
            Long productoId = entry.getKey();
            int cantidad = entry.getValue();

            // La validacion y el descuento quedan centralizados en InventarioService.
            // La transaccion del pedido revierte los descuentos si ocurre un error.
            Producto producto = inventarioService.descontarStock(productoId, cantidad);

            BigDecimal precioUnitario = producto.getPrecio();
            BigDecimal subtotalDetalle = precioUnitario.multiply(BigDecimal.valueOf(cantidad));

            subtotal = subtotal.add(subtotalDetalle);

            DetallePedido detalle = new DetallePedido();
            detalle.setPedido(pedido);
            detalle.setProducto(producto);
            detalle.setNombreProducto(producto.getNombre());
            detalle.setCantidad(cantidad);
            detalle.setPrecioUnitario(precioUnitario);

            detalles.add(detalle);
        }

        pedido.setSubtotal(subtotal);
        pedido.setEnvio(COSTO_ENVIO);
        pedido.setTotal(subtotal.add(COSTO_ENVIO));

        Pedido pedidoGuardado = pedidoRepository.saveAndFlush(pedido);

        for (DetallePedido detalle : detalles) {
            detalle.setPedido(pedidoGuardado);
        }

        List<DetallePedido> detallesGuardados = detallePedidoRepository.saveAll(detalles);

        return new ResultadoCreacionPedido(construirResponse(pedidoGuardado, detallesGuardados), true);
    }

    @Transactional(readOnly = true)
    public Optional<PedidoResponse> buscarPorClaveIdempotencia(String claveIdempotenciaRaw) {
        String clave = normalizarClaveIdempotencia(claveIdempotenciaRaw);
        if (clave == null) {
            return Optional.empty();
        }
        return usuarioRepository.findByCorreo(correoActual())
                .flatMap(u -> pedidoRepository.findByUsuarioIdAndClaveIdempotencia(u.getId(), clave))
                .map(p -> construirResponse(p, detallePedidoRepository.findByPedidoId(p.getId())));
    }

    private String normalizarClaveIdempotencia(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > MAX_CLAVE_IDEMPOTENCIA) {
            throw new IllegalArgumentException("La clave de idempotencia no puede superar 64 caracteres");
        }
        return trimmed;
    }

    @Transactional(readOnly = true)
    public List<PedidoResponse> listarPedidos() {
        List<Pedido> pedidos = pedidoRepository.findByUsuarioCorreo(correoActual());
        List<PedidoResponse> respuesta = new ArrayList<>();

        for (Pedido pedido : pedidos) {
            List<DetallePedido> detalles = detallePedidoRepository.findByPedidoId(pedido.getId());
            respuesta.add(construirResponse(pedido, detalles));
        }

        return respuesta;
    }

    @Transactional(readOnly = true)
    public PedidoResponse obtenerPedido(Long id) {
        Pedido pedido = pedidoRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Pedido no encontrado: " + id));

        if (pedido.getUsuario() == null || !pedido.getUsuario().getCorreo().equals(correoActual()))
            throw new EntityNotFoundException("Pedido no encontrado: " + id);
        List<DetallePedido> detalles = detallePedidoRepository.findByPedidoId(pedido.getId());

        return construirResponse(pedido, detalles);
    }

    private PedidoResponse construirResponse(Pedido pedido, List<DetallePedido> detalles) {
        List<DetallePedidoResponse> detallesResponse = new ArrayList<>();

        for (DetallePedido detalle : detalles) {
            BigDecimal subtotalDetalle = detalle.getPrecioUnitario()
                    .multiply(BigDecimal.valueOf(detalle.getCantidad()));

            detallesResponse.add(new DetallePedidoResponse(
                    detalle.getId(),
                    detalle.getProducto().getId(),
                    detalle.getNombreProducto(),
                    detalle.getCantidad(),
                    detalle.getPrecioUnitario(),
                    subtotalDetalle
            ));
        }

        PedidoResponse response = new PedidoResponse();
        response.setId(pedido.getId());
        response.setDireccion(pedido.getDireccion());
        response.setReferencia(pedido.getReferencia());
        response.setMetodoPago(MetodoPagoRequest.valueOf(pedido.getMetodoPago().name()));
        response.setEstado(pedido.getEstado());
        response.setSubtotal(pedido.getSubtotal());
        response.setEnvio(pedido.getEnvio());
        response.setTotal(pedido.getTotal());
        response.setFechaCreacion(pedido.getFechaCreacion());
        response.setDetalles(detallesResponse);

        return response;
    }
}
