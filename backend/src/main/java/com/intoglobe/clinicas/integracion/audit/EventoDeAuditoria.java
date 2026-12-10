package com.intoglobe.clinicas.integracion.audit;

import java.time.Instant;
import java.util.Objects;

/**
 * Un evento de auditoría de acceso: quién hizo qué, sobre qué y cuándo.
 *
 * <p><strong>Qué lleva y qué no.</strong> Solo lo que la auditoría de accesos necesita —actor, tenant,
 * acción, recurso y momento— y <strong>ningún campo de texto libre</strong> donde alguien pudiera añadir
 * después el nombre, la CURP, el domicilio, el teléfono, la nota o el diagnóstico: el actor es un
 * {@link ActorDeLaPeticion}, la acción y el recurso son catálogos cerrados y el objeto es un id o un
 * conteo. Así la regla «la auditoría no guarda el contenido del dato» no depende de que cada quien se
 * acuerde de cumplirla.</p>
 *
 * <p><strong>El tenant viaja dentro del actor</strong> —{@code actor.organizacionId()}— porque es la
 * organización de quien pidió, la misma que el servicio contrastó contra el path antes de auditar: un
 * segundo campo de tenant podría afirmar algo distinto de lo que se comprobó. El {@code momento} lo
 * fija quien emite el evento con {@link Instant#now()}, para no depender del reloj de un servicio
 * remoto ni cambiar de instante cuando llegue el adaptador de plataforma.</p>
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
     * Exige los cinco campos: un evento incompleto no responde ninguna de las preguntas de la auditoría,
     * y descubrirlo al escribir el log sería tarde.
     */
    public EventoDeAuditoria {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(accion, "accion");
        Objects.requireNonNull(recurso, "recurso");
        Objects.requireNonNull(objeto, "objeto");
        Objects.requireNonNull(momento, "momento");
    }
}
