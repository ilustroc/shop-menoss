package com.shopmenoss.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.shopmenoss.dto.ActualizarEstadoPedidoRequest;
import com.shopmenoss.dto.CrearPedidoRequest;
import com.shopmenoss.dto.DetallePedidoRequest;
import com.shopmenoss.dto.MetodoPagoRequest;
import com.shopmenoss.dto.PedidoResponse;
import com.shopmenoss.model.Categoria;
import com.shopmenoss.model.Producto;
import com.shopmenoss.model.Rol;
import com.shopmenoss.model.Usuario;
import com.shopmenoss.repository.CategoriaRepository;
import com.shopmenoss.repository.DetallePedidoRepository;
import com.shopmenoss.repository.PedidoRepository;
import com.shopmenoss.repository.ProductoRepository;
import com.shopmenoss.repository.UsuarioRepository;

@SpringBootTest
class PedidoConcurrenciaTest {

    @Autowired PedidoService pedidoService;
    @Autowired AdminPedidoService adminPedidoService;
    @Autowired ProductoRepository productoRepository;
    @Autowired CategoriaRepository categoriaRepository;
    @Autowired UsuarioRepository usuarioRepository;
    @Autowired PedidoRepository pedidoRepository;
    @Autowired DetallePedidoRepository detallePedidoRepository;
    @Autowired PasswordEncoder passwordEncoder;

    private final List<Long> pedidosCreados = new ArrayList<>();
    private Long productoId;
    private Long categoriaId;
    private Long usuarioId;

    @AfterEach
    void limpiarDatos() {
        SecurityContextHolder.clearContext();
        for (Long pedidoId : pedidosCreados) {
            detallePedidoRepository.findByPedidoId(pedidoId).forEach(detallePedidoRepository::delete);
            pedidoRepository.findById(pedidoId).ifPresent(pedidoRepository::delete);
        }
        pedidosCreados.clear();
        if (productoId != null) {
            productoRepository.findById(productoId).ifPresent(productoRepository::delete);
            productoId = null;
        }
        if (categoriaId != null) {
            categoriaRepository.findById(categoriaId).ifPresent(categoriaRepository::delete);
            categoriaId = null;
        }
        if (usuarioId != null) {
            usuarioRepository.findById(usuarioId).ifPresent(usuarioRepository::delete);
            usuarioId = null;
        }
    }

    @Test
    void comprasConcurrentesNoPierdenInventarioNiGeneranStockNegativo() throws Exception {
        Usuario cliente = usuarioRepository.save(new Usuario(
                "Concurrencia", "Cliente", "concurrencia@test.com",
                passwordEncoder.encode("ClaveSegura123!"), Rol.CLIENTE));
        usuarioId = cliente.getId();

        Categoria cat = new Categoria();
        cat.setNombre("ConcurrenciaCat");
        categoriaId = categoriaRepository.save(cat).getId();

        Producto prod = new Producto();
        prod.setNombre("Aceite Concurrente");
        prod.setPrecio(new BigDecimal("12.00"));
        prod.setStock(5);
        prod.setActivo(true);
        prod.setCategoria(categoriaRepository.findById(categoriaId).orElseThrow());
        productoId = productoRepository.save(prod).getId();

        int hilos = 8;
        ExecutorService pool = Executors.newFixedThreadPool(hilos);
        CountDownLatch inicio = new CountDownLatch(1);
        AtomicInteger exitosos = new AtomicInteger(0);
        AtomicInteger rechazados = new AtomicInteger(0);
        List<Future<?>> tareas = new ArrayList<>();

        for (int i = 0; i < hilos; i++) {
            final int idx = i;
            tareas.add(pool.submit(() -> {
                try {
                    inicio.await();
                    SecurityContextHolder.getContext().setAuthentication(
                            new UsernamePasswordAuthenticationToken(
                                    cliente.getCorreo(), null,
                                    List.of(new SimpleGrantedAuthority("ROLE_CLIENTE"))));
                    CrearPedidoRequest req = new CrearPedidoRequest();
                    req.setDireccion("Av. Concurrencia " + idx);
                    req.setMetodoPago(MetodoPagoRequest.EFECTIVO);
                    DetallePedidoRequest det = new DetallePedidoRequest();
                    det.setProductoId(productoId);
                    det.setCantidad(1);
                    req.setDetalles(List.of(det));

                    PedidoResponse creado = pedidoService
                            .crearPedidoConIdempotencia(req, "conc-" + idx)
                            .pedido();
                    synchronized (pedidosCreados) {
                        pedidosCreados.add(creado.getId());
                    }
                    exitosos.incrementAndGet();
                } catch (IllegalStateException ex) {
                    rechazados.incrementAndGet();
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));
        }

        inicio.countDown();
        for (Future<?> f : tareas) {
            f.get();
        }
        pool.shutdown();

        int stockFinal = productoRepository.findById(productoId).orElseThrow().getStock();
        assertEquals(5, exitosos.get(), "Solo deben concretarse 5 compras para stock inicial 5");
        assertEquals(3, rechazados.get(), "Las 3 compras excedentes deben rechazarse por stock insuficiente");
        assertEquals(0, stockFinal, "El stock final debe ser 0 y nunca negativo");
    }

    @Test
    void cancelacionesConcurrentesNoReponenStockDosVeces() throws Exception {
        Usuario cliente = usuarioRepository.save(new Usuario(
                "Cancelacion", "Cliente", "cancelacion.conc@test.com",
                passwordEncoder.encode("ClaveSegura123!"), Rol.CLIENTE));
        usuarioId = cliente.getId();

        Categoria cat = new Categoria();
        cat.setNombre("CancelacionCat");
        categoriaId = categoriaRepository.save(cat).getId();

        Producto prod = new Producto();
        prod.setNombre("Leche Concurrente");
        prod.setPrecio(new BigDecimal("6.50"));
        prod.setStock(10);
        prod.setActivo(true);
        prod.setCategoria(categoriaRepository.findById(categoriaId).orElseThrow());
        productoId = productoRepository.save(prod).getId();

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        cliente.getCorreo(), null,
                        List.of(new SimpleGrantedAuthority("ROLE_CLIENTE"))));
        CrearPedidoRequest req = new CrearPedidoRequest();
        req.setDireccion("Av. Cancelacion 100");
        req.setMetodoPago(MetodoPagoRequest.EFECTIVO);
        DetallePedidoRequest det = new DetallePedidoRequest();
        det.setProductoId(productoId);
        det.setCantidad(4);
        req.setDetalles(List.of(det));

        Long pedidoId = pedidoService.crearPedidoConIdempotencia(req, "cancel-001").pedido().getId();
        pedidosCreados.add(pedidoId);
        SecurityContextHolder.clearContext();

        assertEquals(6, productoRepository.findById(productoId).orElseThrow().getStock());

        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch inicio = new CountDownLatch(1);
        AtomicInteger cancelacionesExitosas = new AtomicInteger(0);
        AtomicInteger conflictos = new AtomicInteger(0);
        List<Future<?>> tareas = new ArrayList<>();

        for (int i = 0; i < 4; i++) {
            tareas.add(pool.submit(() -> {
                try {
                    inicio.await();
                    adminPedidoService.actualizarEstado(pedidoId, new ActualizarEstadoPedidoRequest("CANCELADO"));
                    cancelacionesExitosas.incrementAndGet();
                } catch (Exception ex) {
                    conflictos.incrementAndGet();
                }
            }));
        }

        inicio.countDown();
        for (Future<?> f : tareas) {
            f.get();
        }
        pool.shutdown();

        assertEquals(1, cancelacionesExitosas.get(), "Solo una cancelación debe tener éxito");
        assertTrue(conflictos.get() >= 3, "Las cancelaciones redundantes deben fallar");
        assertEquals(10, productoRepository.findById(productoId).orElseThrow().getStock(),
                "El stock debe volver exactamente a 10 sin doble reposición");
    }
}
