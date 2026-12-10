package com.intoglobe.clinicas.integracion.auth;

import java.util.UUID;

/**
 * Puerto de alta de cuentas en el servicio de identidad de InToGlobe.
 *
 * <p><strong>Por qué existe.</strong> {@code usuario.auth_user_id} guarda la identidad de la persona
 * en el servicio de identidad, no la clave primaria de la fila: es el {@code sub} del token con el
 * que se reconoce a quien hace una petición. Hasta ahora ese valor lo inventaba el backend con un
 * {@link UUID#randomUUID()}, lo que funciona en desarrollo —el emisor local
 * {@code tools/dev-auth} consulta la misma tabla y firma tokens para cualquier fila de
 * {@code usuario}— pero <em>no</em> contra la plataforma: allí la cuenta tiene que existir en Auth y
 * el identificador lo emite Auth. Este puerto aísla esa diferencia en un solo punto, de modo que los
 * servicios de cuentas ya no deciden de dónde sale la identidad.</p>
 *
 * <p><strong>Qué devuelve.</strong> El identificador de identidad que se persistirá en
 * {@code usuario.auth_user_id}. Es inmutable por diseño de la tabla ({@code updatable = false}):
 * cambiarlo partiría la auditoría de la persona en dos identidades.</p>
 *
 * <p><strong>Qué implementaciones hay hoy.</strong> Solo la local
 * ({@link RegistroLocalDeCuentas}), que es el modo por omisión y el que usan el desarrollo y las
 * pruebas. El modo {@code plataforma} aborta el arranque a propósito mientras el contrato de alta no
 * exista: nadie debe creer que contra staging las cuentas reales ya se crean. El estado de la
 * limitación, cómo se enciende el modo y cómo se verificará a mano están en
 * {@code docs/limitacion-alta-de-cuentas-auth.md}.</p>
 */
public interface RegistroDeCuentasDeIdentidad {

    /**
     * Registra una cuenta en el servicio de identidad.
     *
     * <p>Se llama dentro de la transacción que crea la fila de {@code usuario}: si el alta en
     * identidad falla, la fila no se escribe. Una cuenta sin identidad no podría iniciar sesión, así
     * que no hay un estado intermedio aceptable.</p>
     *
     * @param alta datos de la cuenta; ver {@link AltaDeCuenta}
     * @return identificador de identidad que se persiste en {@code usuario.auth_user_id}
     */
    UUID registrar(AltaDeCuenta alta);
}
