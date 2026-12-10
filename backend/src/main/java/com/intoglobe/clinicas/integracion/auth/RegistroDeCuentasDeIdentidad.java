package com.intoglobe.clinicas.integracion.auth;

import java.util.UUID;

/**
 * Puerto de alta de cuentas en el servicio de identidad de InToGlobe.
 *
 * <p><strong>Por qué existe.</strong> {@code usuario.auth_user_id} guarda el {@code sub} del token, no
 * la clave de la fila. En desarrollo lo inventa el backend con un {@link UUID#randomUUID()} y funciona
 * porque el emisor local {@code tools/dev-auth} consulta la misma tabla y firma tokens para cualquier
 * fila de {@code usuario}; contra la plataforma lo emite Auth. El puerto aísla esa diferencia en un
 * solo punto, así que los servicios de cuentas ya no deciden de dónde sale la identidad.</p>
 *
 * <p>Es inmutable por diseño de la tabla ({@code updatable = false}): cambiarlo partiría la auditoría
 * de la persona en dos identidades. Hoy solo hay implementación local
 * ({@link RegistroLocalDeCuentas}); {@code plataforma} aborta el arranque y el estado de la limitación
 * está en {@code docs/limitacion-alta-de-cuentas-auth.md}.</p>
 */
public interface RegistroDeCuentasDeIdentidad {

    /**
     * Registra una cuenta en el servicio de identidad.
     *
     * <p>Se llama dentro de la transacción que crea la fila de {@code usuario}: si el alta falla, la
     * fila no se escribe, porque una cuenta sin identidad no podría iniciar sesión.</p>
     *
     * @param alta datos de la cuenta; ver {@link AltaDeCuenta}
     * @return identificador de identidad que se persiste en {@code usuario.auth_user_id}
     */
    UUID registrar(AltaDeCuenta alta);
}
