package com.shopmenoss.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.shopmenoss.model.Categoria;
import com.shopmenoss.model.Producto;
import com.shopmenoss.model.Rol;
import com.shopmenoss.model.Usuario;
import com.shopmenoss.security.JwtService;
import com.shopmenoss.security.LoginRateLimiter;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.persistence.EntityManager;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SecurityHardeningIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired EntityManager em;
    @Autowired JwtService jwtService;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired LoginRateLimiter loginRateLimiter;

    @BeforeEach
    void limpiarRateLimiter() {
        loginRateLimiter.limpiar();
    }

    private Usuario crearUsuario(String correo, String passwordHash, Rol rol) {
        Usuario u = new Usuario("Test", "User", correo, passwordHash, rol);
        em.persist(u);
        em.flush();
        return u;
    }

    @Test
    void loginClienteYAdminConBcryptYRechazoTextoPlanoYHashInvalido() throws Exception {
        crearUsuario("cliente.ok@test.com", passwordEncoder.encode("ClaveSegura123!"), Rol.CLIENTE);
        crearUsuario("admin.ok@test.com", passwordEncoder.encode("AdminSegura123!"), Rol.ADMINISTRADOR);
        crearUsuario("plano@test.com", "ClaveSegura123!", Rol.ADMINISTRADOR);
        crearUsuario("corrupto@test.com", "$2a$10$hash-invalido", Rol.ADMINISTRADOR);

        mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"correo\":\"cliente.ok@test.com\",\"password\":\"ClaveSegura123!\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rol").value("CLIENTE"))
            .andExpect(jsonPath("$.token").isString());

        mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"correo\":\"admin.ok@test.com\",\"password\":\"AdminSegura123!\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rol").value("ADMINISTRADOR"))
            .andExpect(jsonPath("$.token").isString());

        mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"correo\":\"plano@test.com\",\"password\":\"ClaveSegura123!\"}"))
            .andExpect(status().isUnauthorized())
            .andExpect(content().contentType("application/json;charset=UTF-8"))
            .andExpect(jsonPath("$.token").doesNotExist())
            .andExpect(jsonPath("$.error").value("Credenciales incorrectas"));

        mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"correo\":\"corrupto@test.com\",\"password\":\"ClaveSegura123!\"}"))
            .andExpect(status().isUnauthorized())
            .andExpect(content().contentType("application/json;charset=UTF-8"))
            .andExpect(jsonPath("$.token").doesNotExist());
    }

    @Test
    void rechazaJwtManipuladoExpiradoOFirmadoConOtraClave() throws Exception {
        Usuario cliente = crearUsuario("jwt.cliente@test.com", passwordEncoder.encode("ClaveSegura123!"), Rol.CLIENTE);
        String tokenValido = jwtService.generarToken(cliente);
        String tokenManipulado = tokenValido.substring(0, tokenValido.length() - 4) + "AAAA";

        JwtService jwtExpirado = new JwtService("clave-de-prueba-jwt-solo-para-tests-minimo-32-bytes", -1000L);
        String tokenExpirado = jwtExpirado.generarToken(cliente);

        String tokenOtraClave = Jwts.builder()
                .subject(cliente.getCorreo())
                .claim("rol", "ADMINISTRADOR")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor("otra-clave-secreta-distinta-con-mas-de-32-bytes".getBytes(StandardCharsets.UTF_8)))
                .compact();

        mvc.perform(get("/api/pedidos").header("Authorization", "Bearer " + tokenManipulado))
            .andExpect(status().isUnauthorized())
            .andExpect(content().contentType("application/json;charset=UTF-8"));

        mvc.perform(get("/api/pedidos").header("Authorization", "Bearer " + tokenExpirado))
            .andExpect(status().isUnauthorized())
            .andExpect(content().contentType("application/json;charset=UTF-8"));

        mvc.perform(get("/api/admin/pedidos").header("Authorization", "Bearer " + tokenOtraClave))
            .andExpect(status().isUnauthorized())
            .andExpect(content().contentType("application/json;charset=UTF-8"));
    }

    @Test
    void tokenDeUsuarioEliminadoEsRechazadoCon401() throws Exception {
        Usuario usuario = crearUsuario("borrado@test.com", passwordEncoder.encode("ClaveSegura123!"), Rol.CLIENTE);
        String token = jwtService.generarToken(usuario);

        em.remove(usuario);
        em.flush();
        em.clear();

        mvc.perform(get("/api/pedidos").header("Authorization", "Bearer " + token))
            .andExpect(status().isUnauthorized())
            .andExpect(content().contentType("application/json;charset=UTF-8"));
    }

    @Test
    void tokenDeAdminDegradadoPierdeAccesoAdministrativoDeInmediato() throws Exception {
        Usuario admin = crearUsuario("exadmin@test.com", passwordEncoder.encode("ClaveSegura123!"), Rol.ADMINISTRADOR);
        String tokenAntiguo = jwtService.generarToken(admin);

        // El administrador es degradado a CLIENTE en la base de datos.
        admin.setRol(Rol.CLIENTE);
        em.merge(admin);
        em.flush();
        em.clear();

        // El token antiguo ya no debe otorgar acceso administrativo.
        mvc.perform(get("/api/admin/pedidos").header("Authorization", "Bearer " + tokenAntiguo))
            .andExpect(status().isForbidden())
            .andExpect(content().contentType("application/json;charset=UTF-8"));

        // Sigue pudiendo acceder como CLIENTE a sus propios pedidos.
        mvc.perform(get("/api/pedidos").header("Authorization", "Bearer " + tokenAntiguo))
            .andExpect(status().isOk());
    }

    @Test
    void registroPublicoNuncaAsignaRolAdministrador() throws Exception {
        mvc.perform(post("/api/auth/registro")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "nombre": "Intento",
                      "apellido": "Admin",
                      "correo": "intento.admin@test.com",
                      "password": "ClaveSegura123!",
                      "rol": "ADMINISTRADOR"
                    }
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.rol").value("CLIENTE"));

        Usuario guardado = em.createQuery(
                "select u from Usuario u where u.correo = :correo", Usuario.class)
            .setParameter("correo", "intento.admin@test.com")
            .getSingleResult();
        assertEquals(Rol.CLIENTE, guardado.getRol());
    }

    @Test
    void matrizDeAutorizacionYRespuestasUtf8Consistentes() throws Exception {
        Usuario cliente = crearUsuario("matriz.cliente@test.com", passwordEncoder.encode("ClaveSegura123!"), Rol.CLIENTE);
        Usuario admin = crearUsuario("matriz.admin@test.com", passwordEncoder.encode("ClaveSegura123!"), Rol.ADMINISTRADOR);

        // HTTP Basic rechazado con 401 JSON UTF-8.
        mvc.perform(get("/api/admin/pedidos").with(httpBasic("matriz.admin@test.com", "ClaveSegura123!")))
            .andExpect(status().isUnauthorized())
            .andExpect(content().contentType("application/json;charset=UTF-8"));

        // incluirInactivos=true restringido a ADMINISTRADOR.
        mvc.perform(get("/api/productos").param("incluirInactivos", "true"))
            .andExpect(status().isForbidden())
            .andExpect(content().contentType("application/json;charset=UTF-8"));

        mvc.perform(get("/api/productos").param("incluirInactivos", "true")
                .header("Authorization", "Bearer " + jwtService.generarToken(cliente)))
            .andExpect(status().isForbidden())
            .andExpect(content().contentType("application/json;charset=UTF-8"));

        mvc.perform(get("/api/productos").param("incluirInactivos", "true")
                .header("Authorization", "Bearer " + jwtService.generarToken(admin)))
            .andExpect(status().isOk());

        // 400 Bad Request UTF-8 JSON.
        mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"correo\":\"invalido\",\"password\":\"\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(content().contentType("application/json;charset=UTF-8"));

        // 404 Not Found UTF-8 JSON.
        mvc.perform(get("/api/productos/999999"))
            .andExpect(status().isNotFound())
            .andExpect(content().contentType("application/json;charset=UTF-8"));
    }

    @Test
    void reintentoDePedidoConMismaClaveIdempotenciaNoDuplicaNiDescuentaDosVeces() throws Exception {
        Usuario cliente = crearUsuario("idemp@test.com", passwordEncoder.encode("ClaveSegura123!"), Rol.CLIENTE);
        Categoria cat = new Categoria();
        cat.setNombre("Idempotencia");
        em.persist(cat);

        Producto prod = new Producto();
        prod.setNombre("Arroz Extra");
        prod.setPrecio(new BigDecimal("15.00"));
        prod.setStock(10);
        prod.setActivo(true);
        prod.setCategoria(cat);
        em.persist(prod);
        em.flush();

        String auth = "Bearer " + jwtService.generarToken(cliente);
        String body = "{\"direccion\":\"Av. Idempotente 123\",\"metodoPago\":\"EFECTIVO\",\"detalles\":[{\"productoId\":"
                + prod.getId() + ",\"cantidad\":2}]}";

        String primeraRespuesta = mvc.perform(post("/api/pedidos")
                .header("Authorization", auth)
                .header("Idempotency-Key", "clave-checkout-001")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.total").value(40.0))
            .andReturn().getResponse().getContentAsString();

        // Segundo intento con la misma clave de idempotencia devuelve 200 OK y el mismo pedido.
        String segundaRespuesta = mvc.perform(post("/api/pedidos")
                .header("Authorization", auth)
                .header("Idempotency-Key", "clave-checkout-001")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();

        assertEquals(primeraRespuesta, segundaRespuesta);

        em.flush();
        em.clear();

        // El stock debe haberse descontado una sola vez (10 - 2 = 8).
        assertEquals(8, em.find(Producto.class, prod.getId()).getStock());
        long totalPedidos = em.createQuery(
                "select count(p) from Pedido p where p.usuario.correo = :correo", Long.class)
            .setParameter("correo", "idemp@test.com")
            .getSingleResult();
        assertEquals(1L, totalPedidos);
    }
}
