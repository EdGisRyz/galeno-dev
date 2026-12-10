package com.intoglobe.clinicas.security;

import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Guardia de tenant de la petición: el {@code tenantId} del claim es la única fuente de verdad y
 * el {@code organizacionId} del path solo se contrasta con él.
 *
 * <p>El path nunca es fuente de verdad —lo controla el cliente— y aquí no se mira el rol a
 * propósito: ni {@code ADMIN} opera sobre otra organización. La regla vive en un solo sitio
 * ({@link #exigirMismoTenant(UUID, UUID)}) porque sus tres copias anteriores podían quedar
 * desactualizadas entre sí, y el rechazo lo traduce {@code GlobalExceptionHandler} al {@code 403}
 * con el evento registrado allí, sin token ni claims (ADR-021, ADR-014).</p>
 */
public class TenantAccessGuard {

    /**
     * Recupera la identidad autenticada de la petición. Sin principal se falla cerrado con la misma
     * denegación que un tenant que no coincide, en vez de dejar pasar la petición sin tenant.
     *
     * @return el usuario autenticado con el {@code tenantId} y el {@code role} del token
     * @throws AccessDeniedException si la petición no tiene un usuario autenticado de este
     *                               contrato de claims
     */
    public AuthenticatedUser usuarioActual() {
        Authentication autenticacion = SecurityContextHolder.getContext().getAuthentication();
        if (autenticacion == null || !autenticacion.isAuthenticated()
                || !(autenticacion.getPrincipal() instanceof AuthenticatedUser usuario)) {
            throw new AccessDeniedException("La petición no tiene un usuario autenticado del contrato de claims");
        }
        return usuario;
    }

    /**
     * Tenant del token de la petición.
     *
     * @return el {@code tenantId} del claim, la organización dueña de la sesión
     * @throws AccessDeniedException si la petición no tiene un usuario autenticado
     */
    public UUID tenantActual() {
        return usuarioActual().tenantId();
    }

    /**
     * Comprueba que el tenant de la ruta es el del token y devuelve el del token.
     *
     * @param organizacionIdDeLaRuta {@code organizacionId} del path, solo como validación cruzada
     * @return el {@code tenantId} del claim, listo para propagarse al servicio
     * @throws AccessDeniedException si el path no coincide con el claim; el manejador global lo
     *                               traduce a {@code 403} con {@code ErrorResponse}
     */
    public UUID exigirTenantDeLaRuta(UUID organizacionIdDeLaRuta) {
        return exigirMismoTenant(organizacionIdDeLaRuta, tenantActual());
    }

    /**
     * La regla de tenant en su única definición: el valor del path tiene que ser el del token.
     *
     * <p>Es {@code public static} y pura —sin repositorio ni {@code SecurityContext}— para que
     * cualquier capa que ya tenga los dos identificadores aplique el mismo criterio y el mismo
     * mensaje (ADR-021).</p>
     *
     * @param organizacionIdDeLaRuta {@code organizacionId} del path, solo como validación cruzada
     * @param tenantId               organización del token, la única fuente de verdad
     * @return el {@code tenantId} del claim, listo para propagarse al servicio
     * @throws AccessDeniedException si no coinciden o si el token no trae organización; el
     *                               manejador global lo traduce a {@code 403}
     */
    public static UUID exigirMismoTenant(UUID organizacionIdDeLaRuta, UUID tenantId) {
        if (tenantId == null || !tenantId.equals(organizacionIdDeLaRuta)) {
            throw new AccessDeniedException(
                    "El organizacionId de la ruta no corresponde al tenant del token");
        }
        return tenantId;
    }
}
