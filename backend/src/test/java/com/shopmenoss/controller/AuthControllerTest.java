package com.shopmenoss.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Optional;

import com.shopmenoss.exception.GlobalExceptionHandler;
import com.shopmenoss.model.Rol;
import com.shopmenoss.model.Usuario;
import com.shopmenoss.repository.UsuarioRepository;
import com.shopmenoss.security.JwtService;
import com.shopmenoss.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AuthControllerTest {

    private UsuarioRepository usuarioRepository;
    private MockMvc mockMvc;

    @BeforeEach
    void configurarControlador() {
        usuarioRepository = mock(UsuarioRepository.class);
        JwtService jwtService = mock(JwtService.class);
        String hash = new BCryptPasswordEncoder().encode("clave-correcta");
        Usuario usuario = new Usuario(
                "Usuario", "Prueba", "usuario@test.com", hash, Rol.CLIENTE);
        when(usuarioRepository.findByCorreo("usuario@test.com"))
                .thenReturn(Optional.of(usuario));
        AuthService authService = new AuthService(
                usuarioRepository,
                new BCryptPasswordEncoder(),
                jwtService,
                false);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new AuthController(authService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void credencialesIncorrectasResponden401ConMensajeClaro() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "correo": "usuario@test.com",
                                  "password": "no-es-correcta"
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Credenciales incorrectas"));
    }
}
