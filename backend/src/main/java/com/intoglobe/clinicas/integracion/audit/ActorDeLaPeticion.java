package com.intoglobe.clinicas.integracion.audit;

import java.util.Objects;
import java.util.UUID;

/**
 * Quién hace la petición: el usuario autenticado y la organización —el tenant— a la que
 * pertenece.
 *
 * <p><strong>Por qué un registro y no dos {@link UUID} adyacentes.</strong> Un evento de
 * auditoría necesita dos identificadores que son del mismo tipo y de la misma forma: el usuario
 * del token ({@code sub}) y su organización ({@code tenantId}). Pasarlos como dos parámetros
 * seguidos hace que un intercambio accidental —{@code crear(organizacionId, usuarioId, ...)} en
 * lugar de {@code crear(organizacionId, tenantId, ...)}— compile sin una sola advertencia y
 * produzca un registro que atribuye el acceso a la organización equivocada. Con nombres
 * explícitos en los accesores ({@link #usuarioId()} y {@link #organizacionId()}) el error deja
 * de ser posible en el sitio de la llamada, y el evento conserva la atribución completa
 * —quién y sobre qué tenant— sin volver a consultar el token.</p>
 *
 * <p>El {@code organizacionId} es el tenant del token, no el {@code organizacionId} del path:
 * el del path es una afirmación del cliente y el servicio lo contrasta contra este antes de
 * auditar nada.</p>
 *
 * @param usuarioId      claim {@code sub} del token: la identidad del usuario autenticado
 * @param organizacionId organización del token, es decir el tenant de la petición
 */
public record ActorDeLaPeticion(UUID usuarioId, UUID organizacionId) {

    /**
     * Exige las dos identidades: un evento sin actor no atribuye el acceso a nadie.
     */
    public ActorDeLaPeticion {
        Objects.requireNonNull(usuarioId, "usuarioId");
        Objects.requireNonNull(organizacionId, "organizacionId");
    }
}
