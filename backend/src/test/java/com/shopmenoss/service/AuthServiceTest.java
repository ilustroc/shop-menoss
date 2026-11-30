package com.shopmenoss.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import java.util.Optional;

import com.shopmenoss.model.Rol;
import com.shopmenoss.model.Usuario;
import com.shopmenoss.repository.UsuarioRepository;
import com.shopmenoss.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder.BCryptVersion;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import com.shopmenoss.dto.AuthResponse;
import com.shopmenoss.dto.LoginRequest;

@SpringJUnitConfig(classes = AuthServiceTest.TestConfig.class)
@TestPropertySource(properties = "auth.allow-plaintext-passwords=true")
class AuthServiceTest {

    private static final String CORREO = "usuario@test.com";
    private static final String PASSWORD = "clave-de-prueba";

    @Autowired
    private AuthService authService;

    @Autowired
    private UsuarioRepository usuarioRepository;

    @Autowired
    private JwtService jwtService;

    @BeforeEach
    void limpiarMocks() {
        reset(usuarioRepository, jwtService);
    }

    @Test
    void permiteLoginConTextoPlanoCuandoLaPropiedadEstaHabilitada() {
        Usuario usuario = usuarioConPassword(PASSWORD);
        prepararUsuario(usuario);

        AuthResponse response = authService.login(solicitud(PASSWORD));

        assertEquals("token-de-prueba", response.getToken());
    }

    @ParameterizedTest
    @EnumSource(value = BCryptVersion.class, names = {"$2A", "$2B", "$2Y"})
    void permiteLoginConHashesBcryptExistentes(BCryptVersion version) {
        String hash = new BCryptPasswordEncoder(version, 4).encode(PASSWORD);
        Usuario usuario = usuarioConPassword(hash);
        prepararUsuario(usuario);

        AuthResponse response = authService.login(solicitud(PASSWORD));

        assertNotNull(response.getToken());
    }

    private void prepararUsuario(Usuario usuario) {
        when(usuarioRepository.findByCorreo(CORREO)).thenReturn(Optional.of(usuario));
        when(jwtService.generarToken(any(Usuario.class))).thenReturn("token-de-prueba");
    }

    private static Usuario usuarioConPassword(String password) {
        return new Usuario("Usuario", "Prueba", CORREO, password, Rol.CLIENTE);
    }

    private static LoginRequest solicitud(String password) {
        LoginRequest request = new LoginRequest();
        request.setCorreo(CORREO);
        request.setPassword(password);
        return request;
    }

    @Configuration(proxyBeanMethods = false)
    @Import(AuthService.class)
    static class TestConfig {

        @Bean
        UsuarioRepository usuarioRepository() {
            return org.mockito.Mockito.mock(UsuarioRepository.class);
        }

        @Bean
        PasswordEncoder passwordEncoder() {
            return new BCryptPasswordEncoder();
        }

        @Bean
        JwtService jwtService() {
            return org.mockito.Mockito.mock(JwtService.class);
        }
    }
}
