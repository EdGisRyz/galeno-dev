package com.intoglobe.clinicas.integracion.audit;

import java.time.Instant;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Única puerta de escritura del puerto de auditoría: arma el evento y absorbe el fallo del destino.
 *
 * <p>Vive aquí y no en cada servicio porque el aviso del fallo tiene que ser idéntico en todos: el mismo
 * {@code WARN} sin traza —un cliente HTTP futuro podría arrastrar parte del cuerpo de la petición— y sin
 * un solo dato del paciente ni de la cita, que es justo lo que un patrón copiado pierde de vista.</p>
 *
 * <p><strong>Es un bean y no una copia por servicio.</strong> Construirlo dentro de cada servicio dejaría dos
 * emisores donde debe haber uno, y de ahí a dos maneras de auditar solo hay un paso: aquí hay un solo
 * {@code catch} y un solo mensaje para toda la aplicación.</p>
 */
@Component
public final class EmisorDeAuditoria {

    /** Logger propio del aviso: la acción y el recurso ya dicen a qué operación pertenece. */
    private static final Logger AVISO = LoggerFactory.getLogger(EmisorDeAuditoria.class);

    private final RegistroDeAuditoria registroDeAuditoria;

    public EmisorDeAuditoria(RegistroDeAuditoria registroDeAuditoria) {
        this.registroDeAuditoria = Objects.requireNonNull(registroDeAuditoria, "registroDeAuditoria");
    }

    /**
     * Emite el evento de una operación que ya tuvo éxito, y nunca lanza: un destino caído, un tiempo de
     * espera agotado o un evento no serializable dejan el aviso y la operación responde igual. Un
     * {@link Error} de la JVM sí se propaga, porque enmascararlo mentiría sobre el estado del proceso.
     *
     * @param actor   usuario y organización del token, la atribución del acceso
     * @param accion  operación realizada, del catálogo cerrado
     * @param recurso tipo de recurso sobre el que se realizó
     * @param objeto  el registro concreto, el conjunto contado o el par que se reemplaza
     */
    public void emitir(ActorDeLaPeticion actor, AccionAuditada accion, RecursoAuditado recurso,
            ObjetoAuditado objeto) {
        try {
            registroDeAuditoria.registrar(
                    new EventoDeAuditoria(actor, accion, recurso, objeto, Instant.now()));
        } catch (RuntimeException excepcion) {
            AVISO.warn("No se pudo registrar el evento de auditoría {} sobre {} ({}): {} — la operación "
                    + "ya se realizó y se responde igual", accion, recurso,
                    excepcion.getClass().getSimpleName(), excepcion.getMessage());
        }
    }
}
