package com.shopmenoss.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder.BCryptVersion;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import com.shopmenoss.dto.AuthResponse;
import com.shopmenoss.dto.LoginRequest;
import com.shopmenoss.dto.RegistroRequest;
import com.shopmenoss.model.Rol;
import com.shopmenoss.model.Usuario;
import com.shopmenoss.repository.UsuarioRepository;
import com.shopmenoss.security.JwtService;
import com.shopmenoss.security.LoginRateLimiter;

class AuthServiceTest {

    private static final String CORREO = "usuario@test.com";
    private static final String PASSWORD = "ClaveSegura123!";

    private UsuarioRepository usuarioRepository;
    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private LoginRateLimiter rateLimiter;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        usuarioRepository = mock(UsuarioRepository.class);
        passwordEncoder = new BCryptPasswordEncoder(4);
        jwtService = mock(JwtService.class);
        rateLimiter = new LoginRateLimiter(3, 300, true);
        authService = new AuthService(usuarioRepository, passwordEncoder, jwtService, rateLimiter);
    }

    @ParameterizedTest
    @EnumSource(value = BCryptVersion.class, names = {"$2A", "$2B", "$2Y"})
    void permiteLoginConHashesBcryptValidosParaClienteYAdmin(BCryptVersion version) {
        String hash = new BCryptPasswordEncoder(version, 4).encode(PASSWORD);
        Usuario admin = new Usuario("Admin", "Demo", CORREO, hash, Rol.ADMINISTRADOR);
        when(usuarioRepository.findByCorreo(CORREO)).thenReturn(Optional.of(admin));
        when(jwtService.generarToken(admin)).thenReturn("jwt-valido");

        AuthResponse response = authService.login(solicitudLogin(CORREO, PASSWORD), "127.0.0.1");

        assertNotNull(response.getToken());
        assertEquals("jwt-valido", response.getToken());
        assertEquals(Rol.ADMINISTRADOR, response.getRol());
    }

    @Test
    void rechazaPasswordEnTextoPlanoCon401SinGenerarJwt() {
        Usuario usuario = new Usuario("Admin", "Plano", CORREO, PASSWORD, Rol.ADMINISTRADOR);
        when(usuarioRepository.findByCorreo(CORREO)).thenReturn(Optional.of(usuario));

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> authService.login(solicitudLogin(CORREO, PASSWORD), "127.0.0.1")
        );

        assertEquals(401, ex.getStatusCode().value());
        verify(jwtService, never()).generarToken(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "texto-plano", "$2a$10$corto", "$2x$10$invalido", "md5:1234567890"})
    void rechazaHashesInvalidosCon401SinError500NiJwt(String hashInvalido) {
        Usuario usuario = new Usuario("Usuario", "Corrupto", CORREO, hashInvalido, Rol.CLIENTE);
        when(usuarioRepository.findByCorreo(CORREO)).thenReturn(Optional.of(usuario));

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> authService.login(solicitudLogin(CORREO, PASSWORD), "127.0.0.1")
        );

        assertEquals(401, ex.getStatusCode().value());
        verify(jwtService, never()).generarToken(any());
    }

    @Test
    void rechazaPasswordIncorrectaCon401() {
        String hash = passwordEncoder.encode(PASSWORD);
        Usuario usuario = new Usuario("Ana", "Cliente", CORREO, hash, Rol.CLIENTE);
        when(usuarioRepository.findByCorreo(CORREO)).thenReturn(Optional.of(usuario));

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> authService.login(solicitudLogin(CORREO, "OtraClave999!"), "127.0.0.1")
        );

        assertEquals(401, ex.getStatusCode().value());
        verify(jwtService, never()).generarToken(any());
    }

    @Test
    void bloqueaCon429TrasSuperarIntentosFallidos() {
        String hash = passwordEncoder.encode(PASSWORD);
        Usuario usuario = new Usuario("Ana", "Cliente", CORREO, hash, Rol.CLIENTE);
        when(usuarioRepository.findByCorreo(CORREO)).thenReturn(Optional.of(usuario));

        for (int i = 0; i < 3; i++) {
            ResponseStatusException fallo = assertThrows(
                    ResponseStatusException.class,
                    () -> authService.login(solicitudLogin(CORREO, "Incorrecta1!"), "10.0.0.1")
            );
            assertEquals(401, fallo.getStatusCode().value());
        }

        ResponseStatusException bloqueado = assertThrows(
                ResponseStatusException.class,
                () -> authService.login(solicitudLogin(CORREO, PASSWORD), "10.0.0.1")
        );

        assertEquals(429, bloqueado.getStatusCode().value());
        verify(jwtService, never()).generarToken(any());
    }

    @Test
    void rechazaRegistroDuplicadoCon409() {
        when(usuarioRepository.existsByCorreo(CORREO)).thenReturn(true);

        RegistroRequest req = new RegistroRequest();
        req.setNombre("Ana");
        req.setApellido("Lopez");
        req.setCorreo(CORREO);
        req.setPassword(PASSWORD);

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> authService.registrar(req)
        );

        assertEquals(409, ex.getStatusCode().value());
    }

    private static LoginRequest solicitudLogin(String correo, String password) {
        LoginRequest request = new LoginRequest();
        request.setCorreo(correo);
        request.setPassword(password);
        return request;
    }
}
