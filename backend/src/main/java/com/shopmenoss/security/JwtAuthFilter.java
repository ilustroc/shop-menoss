package com.shopmenoss.security;

import java.io.IOException;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import com.shopmenoss.repository.UsuarioRepository;

/**
 * Autentica cada solicitud mediante JWT y valida siempre contra la base de datos
 * que el usuario siga existiendo y conserve el rol vigente.
 */
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final UsuarioRepository usuarioRepository;

    public JwtAuthFilter(JwtService jwtService, UsuarioRepository usuarioRepository) {
        this.jwtService = jwtService;
        this.usuarioRepository = usuarioRepository;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String header = request.getHeader("Authorization");

        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7).trim();

            if (!token.isEmpty()
                    && jwtService.esValido(token)
                    && SecurityContextHolder.getContext().getAuthentication() == null) {

                String correo = jwtService.extraerCorreo(token);

                if (correo != null && !correo.isBlank()) {
                    usuarioRepository.findByCorreo(correo.trim().toLowerCase())
                        .ifPresent(usuario -> {
                            UsernamePasswordAuthenticationToken autenticacion =
                                new UsernamePasswordAuthenticationToken(
                                    usuario.getCorreo(),
                                    null,
                                    List.of(new SimpleGrantedAuthority("ROLE_" + usuario.getRol().name()))
                                );
                            SecurityContextHolder.getContext().setAuthentication(autenticacion);
                        });
                }
            }
        }

        filterChain.doFilter(request, response);
    }
}
