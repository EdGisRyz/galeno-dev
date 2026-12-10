package com.intoglobe.clinicas.security;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * Identidad autenticada extraída de los claims del token RS256 emitido por el AuthService. Es el
 * principal del {@code SecurityContext} y la única fuente de verdad de {@code tenantId} y
 * {@code role}: el path nunca la sustituye (ADR-013).
 *
 * <p><strong>Los identificadores son {@link UUID}.</strong> {@code sub} y {@code medicoId} tienen que
 * ser UUID canónicos y, si no lo son, el filtro responde {@code 401}: {@code usuario.id} y
 * {@code organizacion_id} son columnas UUID, así que un valor con forma inválida acabaría reventando
 * como {@code 500} en la capa de persistencia.</p>
 *
 * <p>El {@code tenantId} admite además el slug de la organización, que es lo que emite la plataforma
 * (ADR-010): el filtro lo resuelve a UUID antes de construir el principal, y si no corresponde a
 * ninguna organización rechaza la petición con {@code 403}.</p>
 *
 * @param id       claim {@code sub}: identificador UUID del usuario
 * @param email    claim {@code email}; puede faltar en el token
 * @param role     claim {@code role}: {@code ADMIN}, {@code MEDICO}, {@code PACIENTE} o
 *                 {@code RECEPCIONISTA}
 * @param tenantId claim {@code tenantId}: UUID de la organización del usuario, ya resuelto desde el
 *                 slug si el token lo traía así
 * @param medicoId claim {@code medicoId}: UUID opcional, solo presente para usuarios médicos
 */
public record AuthenticatedUser(
        UUID id,
        String email,
        String role,
        UUID tenantId,
        UUID medicoId) {

    /**
     * Autoridades de Spring Security derivadas del rol del token.
     *
     * @return lista con la única autoridad {@code ROLE_<role>}
     */
    public List<GrantedAuthority> autoridades() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role));
    }
}
