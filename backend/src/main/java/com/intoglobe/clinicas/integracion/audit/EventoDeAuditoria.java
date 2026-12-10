package com.intoglobe.clinicas.integracion.audit;

import java.time.Instant;
import java.util.Objects;

/**
 * Un evento de auditoría de acceso: quién hizo qué, sobre qué y cuándo.
 *
 * <p><strong>Qué lleva y qué no.</strong> Lleva las cinco cosas que la auditoría de accesos
 * necesita —actor, tenant, acción, recurso y momento— y ninguna más. No hay nombre, CURP,
 * domicilio, teléfono, nota ni diagnóstico, y tampoco un campo de texto donde alguien pudiera
 * añadirlos más tarde: el actor y el tenant son {@link ActorDeLaPeticion}, la acción y el recurso
 * son catálogos cerrados y el objeto auditado es un id o un conteo. Es la forma de que la regla
 * «la auditoría no guarda el contenido del dato» no dependa de que cada quien se acuerde de
 * cumplirla.</p>
 *
 * <p><strong>El tenant viaja dentro del actor</strong> —{@code actor.organizacionId()}— porque es
 * la organización de quien hizo la petición, la misma que el servicio contrastó contra el path
 * antes de auditar. Un segundo campo de tenant independiente podría afirmar algo distinto de lo
 * que se comprobó.</p>
 *
 * <p>El {@code momento} lo fija quien emite el evento, con {@link Instant#now()}, para que el
 * registro local no dependa del reloj de un servicio remoto y para que el adaptador de
 * plataforma, cuando exista, envíe el mismo instante que se registró en local.</p>
 *
 * @param actor   usuario y tenant de la petición
 * @param accion  operación realizada
 * @param recurso tipo de recurso sobre el que se realizó
 * @param objeto  el registro concreto o el conjunto contado
 * @param momento instante en que ocurrió la operación
 */
public record EventoDeAuditoria(ActorDeLaPeticion actor, AccionAuditada accion,
        RecursoAuditado recurso, ObjetoAuditado objeto, Instant momento) {

    /**
     * Exige los cinco campos: un evento incompleto no responde ninguna de las preguntas de la
     * auditoría, y descubrirlo al escribir el log sería tarde.
     */
    public EventoDeAuditoria {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(accion, "accion");
        Objects.requireNonNull(recurso, "recurso");
        Objects.requireNonNull(objeto, "objeto");
        Objects.requireNonNull(momento, "momento");
    }
}
