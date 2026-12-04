package com.shopmenoss.config;

import java.nio.charset.StandardCharsets;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import com.shopmenoss.repository.UsuarioRepository;
import com.shopmenoss.security.JwtAuthFilter;
import com.shopmenoss.security.JwtService;

@Configuration
public class SecurityConfig {

    private static final String JSON_UTF8 = "application/json;charset=UTF-8";

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtService jwtService,
            UsuarioRepository usuarioRepository) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .httpBasic(basic -> basic.disable())
            .formLogin(form -> form.disable())
            .sessionManagement(session -> session
                .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
            )
            .authorizeHttpRequests(auth -> auth
                // Gestión administrativa: solo ADMINISTRADOR.
                // Sin credenciales válidas -> 401. Usuario CLIENTE -> 403.
                .requestMatchers("/api/admin/**").hasRole("ADMINISTRADOR")
                // Endpoints públicos de salud y autenticación.
                .requestMatchers("/api/auth/**", "/api/health").permitAll()
                // Lectura del catálogo público (incluirInactivos se restringe en ProductoController).
                .requestMatchers(HttpMethod.GET, "/api/productos/**", "/api/categorias/**").permitAll()
                // Escritura de catálogo e inventario completo: solo ADMINISTRADOR.
                .requestMatchers("/api/productos/**", "/api/categorias/**", "/api/inventario/**").hasRole("ADMINISTRADOR")
                // Pedidos del cliente y cualquier otro endpoint: requiere autenticación JWT.
                .anyRequest().authenticated()
            )
            .exceptionHandling(exceptions -> exceptions
                .authenticationEntryPoint((request, response, exception) -> {
                    response.setStatus(401);
                    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                    response.setContentType(JSON_UTF8);
                    response.getWriter().write("{\"error\":\"Autenticación requerida o sesión no válida\"}");
                })
                .accessDeniedHandler((request, response, exception) -> {
                    response.setStatus(403);
                    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                    response.setContentType(JSON_UTF8);
                    response.getWriter().write("{\"error\":\"Acceso denegado\"}");
                })
            )
            .addFilterBefore(
                new JwtAuthFilter(jwtService, usuarioRepository),
                UsernamePasswordAuthenticationFilter.class
            );

        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
