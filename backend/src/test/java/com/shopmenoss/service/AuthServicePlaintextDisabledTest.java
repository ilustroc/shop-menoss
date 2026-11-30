package com.shopmenoss.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import java.util.Optional;

import com.shopmenoss.model.Rol;
import com.shopmenoss.model.Usuario;
import com.shopmenoss.repository.UsuarioRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.web.server.ResponseStatusException;

import com.shopmenoss.dto.LoginRequest;

@SpringJUnitConfig(classes = AuthServiceTest.TestConfig.class)
class AuthServicePlaintextDisabledTest {

    @Autowired
    private AuthService authService;

    @Autowired
    private UsuarioRepository usuarioRepository;

    @BeforeEach
    void limpiarMocks() {
        reset(usuarioRepository);
    }

    @Test
    void rechazaTextoPlanoCuandoLaPropiedadNoEstaHabilitada() {
        String correo = "usuario@test.com";
        String password = "clave-de-prueba";
        Usuario usuario = new Usuario("Usuario", "Prueba", correo, password, Rol.CLIENTE);
        when(usuarioRepository.findByCorreo(correo)).thenReturn(Optional.of(usuario));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> authService.login(solicitud(correo, password)));

        assertEquals(401, exception.getStatusCode().value());
    }

    private static LoginRequest solicitud(String correo, String password) {
        LoginRequest request = new LoginRequest();
        request.setCorreo(correo);
        request.setPassword(password);
        return request;
    }
}
