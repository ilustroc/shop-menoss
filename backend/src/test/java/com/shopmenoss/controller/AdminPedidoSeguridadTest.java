package com.shopmenoss.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.shopmenoss.config.SecurityConfig;
import com.shopmenoss.model.Rol;
import com.shopmenoss.model.Usuario;
import com.shopmenoss.repository.UsuarioRepository;
import com.shopmenoss.security.JwtService;
import com.shopmenoss.service.AdminPedidoService;

/**
 * Verifica que /api/admin/pedidos solo sea accesible para ADMINISTRADOR mediante JWT,
 * rechazando HTTP Basic, tokens inválidos y usuarios con rol CLIENTE.
 */
@WebMvcTest(AdminPedidoController.class)
@Import(SecurityConfig.class)
class AdminPedidoSeguridadTest {

    private static final String TOKEN_CLIENTE = "jwt-cliente-valido";
    private static final String TOKEN_ADMIN = "jwt-admin-valido";
    private static final String TOKEN_INVALIDO = "jwt-invalido";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private AdminPedidoService adminPedidoService;

    @MockitoBean
    private UsuarioRepository usuarioRepository;

    @BeforeEach
    void prepararUsuarios() {
        String passwordCifrada = new BCryptPasswordEncoder().encode("ClaveSegura123!");

        when(usuarioRepository.findByCorreo("cliente@test.com")).thenReturn(Optional.of(
                new Usuario("Ana", "Cliente", "cliente@test.com", passwordCifrada, Rol.CLIENTE)));
        when(usuarioRepository.findByCorreo("admin@test.com")).thenReturn(Optional.of(
                new Usuario("Luis", "Admin", "admin@test.com", passwordCifrada, Rol.ADMINISTRADOR)));

        when(jwtService.esValido(TOKEN_CLIENTE)).thenReturn(true);
        when(jwtService.extraerCorreo(TOKEN_CLIENTE)).thenReturn("cliente@test.com");

        when(jwtService.esValido(TOKEN_ADMIN)).thenReturn(true);
        when(jwtService.extraerCorreo(TOKEN_ADMIN)).thenReturn("admin@test.com");

        when(jwtService.esValido(TOKEN_INVALIDO)).thenReturn(false);

        when(adminPedidoService.listarPedidos(any())).thenReturn(List.of());
    }

    @Test
    void sinAutenticacionResponde401JsonUtf8() throws Exception {
        mockMvc.perform(get("/api/admin/pedidos"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType("application/json;charset=UTF-8"))
                .andExpect(jsonPath("$.error").isString());
    }

    @Test
    void httpBasicEsRechazadoCon401() throws Exception {
        mockMvc.perform(get("/api/admin/pedidos").with(httpBasic("admin@test.com", "ClaveSegura123!")))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType("application/json;charset=UTF-8"));
    }

    @Test
    void tokenInvalidoResponde401() throws Exception {
        mockMvc.perform(get("/api/admin/pedidos").header("Authorization", "Bearer " + TOKEN_INVALIDO))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType("application/json;charset=UTF-8"));
    }

    @Test
    void clienteRecibeAccesoDenegado403JsonUtf8() throws Exception {
        mockMvc.perform(get("/api/admin/pedidos").header("Authorization", "Bearer " + TOKEN_CLIENTE))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType("application/json;charset=UTF-8"))
                .andExpect(jsonPath("$.error").value("Acceso denegado"));
    }

    @Test
    void clienteNoPuedeCambiarEstado() throws Exception {
        mockMvc.perform(put("/api/admin/pedidos/1/estado")
                        .header("Authorization", "Bearer " + TOKEN_CLIENTE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estado\":\"CANCELADO\"}"))
                .andExpect(status().isForbidden());

        verify(adminPedidoService, never()).actualizarEstado(anyLong(), any());
    }

    @Test
    void administradorConJwtPuedeListarPedidos() throws Exception {
        mockMvc.perform(get("/api/admin/pedidos").header("Authorization", "Bearer " + TOKEN_ADMIN))
                .andExpect(status().isOk());
    }
}
