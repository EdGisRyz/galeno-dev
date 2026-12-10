package com.intoglobe.clinicas.security;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Comprobación de arranque de la clave pública del AuthService: el contexto se niega a levantarse si
 * {@code auth.public.key} falta, está en blanco, es una clave privada o no es una clave pública RSA
 * en PEM o en DER. Antes el default era la cadena vacía y el fallo aparecía tarde, en la primera
 * petición autenticada.
 *
 * <p><strong>No se condiciona a ningún perfil.</strong> Estuvo gated con {@code @Profile("!test")} y
 * eso era un bypass real: bastaba activar el perfil {@code test} para levantar la API sin clave. Las
 * pruebas que solo levantan el contexto reciben una clave pública de prueba desde
 * {@code application-test.properties}. {@code auth.issuer} y {@code auth.audience} deben estar
 * definidos en producción y pueden quedar en blanco en desarrollo (ADR-016).</p>
 */
@Configuration
public class AuthKeyStartupConfig {

    /**
     * Fuerza la lectura de la clave pública durante el arranque.
     *
     * @param entorno entorno del que se lee {@code auth.public.key} en PEM o en Base64 DER (SPKI)
     * @throws IllegalStateException si la clave pública falta, es una clave privada o es inválida
     */
    public AuthKeyStartupConfig(Environment entorno) {
        AuthPublicKey.desdeEntorno(entorno);
    }
}
