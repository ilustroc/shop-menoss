package com.shopmenoss.service;

import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.shopmenoss.dto.AuthResponse;
import com.shopmenoss.dto.LoginRequest;
import com.shopmenoss.dto.RegistroRequest;
import com.shopmenoss.model.Rol;
import com.shopmenoss.model.Usuario;
import com.shopmenoss.repository.UsuarioRepository;
import com.shopmenoss.security.JwtService;
import com.shopmenoss.security.LoginRateLimiter;

@Service
public class AuthService {

    private static final Pattern BCRYPT_PATTERN =
            Pattern.compile("^\\$2[aby]\\$\\d{2}\\$[./A-Za-z0-9]{53}$");

    // Hash BCrypt de relleno para reducir diferencias de tiempo cuando el correo no existe.
    private static final String DUMMY_BCRYPT_HASH =
            "$2a$10$7EqJtq98hPqEX7fNZaFWoOHi7q8xJ5B8K9rH0p2uL1M8v3w4x5y6u";

    private final UsuarioRepository usuarioRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final LoginRateLimiter loginRateLimiter;

    @Autowired
    public AuthService(
            UsuarioRepository usuarioRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            LoginRateLimiter loginRateLimiter) {
        this.usuarioRepository = usuarioRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.loginRateLimiter = loginRateLimiter;
    }

    public AuthService(
            UsuarioRepository usuarioRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService) {
        this(usuarioRepository, passwordEncoder, jwtService, new LoginRateLimiter(5, 300, false));
    }

    public AuthResponse registrar(RegistroRequest request) {

        String correo = request.getCorreo().trim().toLowerCase();

        if (usuarioRepository.existsByCorreo(correo)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Ya existe una cuenta registrada con este correo");
        }

        String passwordCifrada =
            passwordEncoder.encode(request.getPassword());

        // El registro público siempre asigna el rol CLIENTE.
        Usuario usuario = new Usuario(
            request.getNombre().trim(),
            request.getApellido().trim(),
            correo,
            passwordCifrada,
            Rol.CLIENTE
        );

        Usuario usuarioGuardado = usuarioRepository.save(usuario);

        return new AuthResponse(
            usuarioGuardado.getId(),
            usuarioGuardado.getNombre(),
            usuarioGuardado.getApellido(),
            usuarioGuardado.getCorreo(),
            usuarioGuardado.getRol(),
            "Usuario registrado correctamente"
        );
    }

    public AuthResponse login(LoginRequest request) {
        return login(request, "local");
    }

    public AuthResponse login(LoginRequest request, String origen) {

        String correo = request.getCorreo().trim().toLowerCase();
        String claveLimite = correo + "|" + (origen == null || origen.isBlank() ? "local" : origen.trim());

        loginRateLimiter.verificarNoBloqueado(claveLimite);

        // Mismo mensaje si falla el correo, la contraseña o el formato del hash,
        // para no revelar qué correos existen ni aceptar contraseñas en texto plano.
        Usuario usuario = usuarioRepository.findByCorreo(correo).orElse(null);

        if (usuario == null || !coincideBcrypt(request.getPassword(), usuario.getPassword())) {
            if (usuario == null) {
                passwordEncoder.matches(request.getPassword(), DUMMY_BCRYPT_HASH);
            }
            loginRateLimiter.registrarFallo(claveLimite);
            throw new ResponseStatusException(
                HttpStatus.UNAUTHORIZED, "Credenciales incorrectas");
        }

        loginRateLimiter.registrarExito(claveLimite);

        String token = jwtService.generarToken(usuario);

        return new AuthResponse(
            usuario.getId(),
            usuario.getNombre(),
            usuario.getApellido(),
            usuario.getCorreo(),
            usuario.getRol(),
            "Inicio de sesión exitoso",
            token
        );
    }

    private boolean coincideBcrypt(String passwordIngresada, String hashAlmacenado) {
        if (passwordIngresada == null || hashAlmacenado == null
                || !BCRYPT_PATTERN.matcher(hashAlmacenado).matches()) {
            passwordEncoder.matches(passwordIngresada == null ? "" : passwordIngresada, DUMMY_BCRYPT_HASH);
            return false;
        }
        try {
            return passwordEncoder.matches(passwordIngresada, hashAlmacenado);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
