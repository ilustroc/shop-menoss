package com.shopmenoss.security;

import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Limita intentos fallidos consecutivos de inicio de sesión por clave (correo + IP)
 * mediante una ventana deslizante en memoria, sin afectar cuentas distintas.
 */
@Component
public class LoginRateLimiter {

    private static final class RegistroIntentos {
        int fallos;
        long ventanaInicioEpochSec;

        RegistroIntentos(int fallos, long ventanaInicioEpochSec) {
            this.fallos = fallos;
            this.ventanaInicioEpochSec = ventanaInicioEpochSec;
        }
    }

    private final ConcurrentHashMap<String, RegistroIntentos> intentos = new ConcurrentHashMap<>();
    private final int maxIntentos;
    private final long ventanaSegundos;
    private final boolean habilitado;

    public LoginRateLimiter(
            @Value("${auth.rate-limit.max-attempts:5}") int maxIntentos,
            @Value("${auth.rate-limit.window-seconds:300}") long ventanaSegundos,
            @Value("${auth.rate-limit.enabled:true}") boolean habilitado) {
        this.maxIntentos = maxIntentos;
        this.ventanaSegundos = ventanaSegundos;
        this.habilitado = habilitado;
    }

    public void verificarNoBloqueado(String clave) {
        if (!habilitado || clave == null || clave.isBlank()) {
            return;
        }

        long ahora = Instant.now().getEpochSecond();
        RegistroIntentos registro = intentos.get(clave);
        if (registro == null) {
            return;
        }

        synchronized (registro) {
            if (ahora - registro.ventanaInicioEpochSec >= ventanaSegundos) {
                intentos.remove(clave, registro);
                return;
            }
            if (registro.fallos >= maxIntentos) {
                throw new ResponseStatusException(
                        HttpStatus.TOO_MANY_REQUESTS,
                        "Demasiados intentos fallidos. Intenta nuevamente en unos minutos."
                );
            }
        }
    }

    public void registrarFallo(String clave) {
        if (!habilitado || clave == null || clave.isBlank()) {
            return;
        }

        long ahora = Instant.now().getEpochSecond();
        intentos.compute(clave, (k, existente) -> {
            if (existente == null || ahora - existente.ventanaInicioEpochSec >= ventanaSegundos) {
                return new RegistroIntentos(1, ahora);
            }
            synchronized (existente) {
                existente.fallos++;
                return existente;
            }
        });
    }

    public void registrarExito(String clave) {
        if (clave != null && !clave.isBlank()) {
            intentos.remove(clave);
        }
    }

    public void limpiar() {
        intentos.clear();
    }
}
