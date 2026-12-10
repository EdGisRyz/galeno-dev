package com.intoglobe.clinicas.integracion.audit;

import java.time.format.DateTimeFormatter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Implementación local del registro de auditoría: una línea estructurada en un logger dedicado.
 *
 * <p><strong>Es el modo por omisión.</strong> Mientras falte el contrato HTTP del servicio de
 * auditoría de la plataforma, el log es el único destino disponible, y es suficiente para lo que
 * la auditoría tiene que responder: quién accedió, sobre qué organización, con qué acción, sobre
 * qué registro y cuándo. También es el modo de la suite de pruebas, que no depende de la red ni de
 * credenciales.</p>
 *
 * <p><strong>Qué escribe.</strong> Una sola línea por evento, con pares {@code clave=valor}:</p>
 * <pre>
 * accion=ALTA_DE_PACIENTE recurso=PACIENTE usuario=&lt;uuid&gt; organizacion=&lt;uuid&gt;
 * registro=&lt;uuid&gt; momento=2026-12-11T18:04:05.123Z
 * </pre>
 * <p>En un listado, el último par es {@code cantidad=<n>} y la línea no lleva ningún
 * identificador de paciente. Solo se escriben identificadores, nombres de acción y el instante:
 * ni el nombre, ni la CURP, ni el domicilio, ni el teléfono, ni la nota del paciente, ni el token
 * de la petición. El formato es de una línea a propósito, para que un colector lo pueda leer sin
 * analizar un bloque.</p>
 *
 * <p><strong>Logger dedicado.</strong> Los eventos salen por
 * {@value #NOMBRE_DEL_LOGGER}, no por el logger de la clase que audita. Eso permite enrutarlos,
 * conservarlos o silenciarlos por separado —una clínica puede querer el registro de auditoría en un
 * archivo propio— sin tocar el nivel de log del resto de la aplicación. La contrapartida, que está
 * en {@code application-example.properties}, es que apagar ese logger apaga la auditoría local:
 * con este modo no hay un segundo destino.</p>
 */
public final class AuditoriaLocal implements RegistroDeAuditoria {

    /** Nombre del logger dedicado: el destino enrutable de los eventos en modo local. */
    public static final String NOMBRE_DEL_LOGGER = "com.intoglobe.clinicas.auditoria";

    private static final Logger AUDITORIA = LoggerFactory.getLogger(NOMBRE_DEL_LOGGER);

    private static final DateTimeFormatter FORMATO_DEL_MOMENTO = DateTimeFormatter.ISO_INSTANT;

    /**
     * Escribe la línea del evento en el logger dedicado, a nivel {@code INFO}.
     *
     * @param evento evento completo; sus campos no admiten nulos
     */
    @Override
    public void registrar(EventoDeAuditoria evento) {
        AUDITORIA.info(linea(evento));
    }

    /**
     * Compone la línea del evento.
     *
     * <p>El objeto auditado se traduce con un {@code switch} exhaustivo sobre el tipo sellado, de
     * modo que una variante nueva de {@link ObjetoAuditado} no pueda quedar sin formato: el
     * compilador lo impide.</p>
     *
     * @param evento evento a formatear
     * @return la línea, sin salto final
     */
    private static String linea(EventoDeAuditoria evento) {
        var objeto = switch (evento.objeto()) {
            case ObjetoAuditado.RegistroUnico unico -> "registro=" + unico.id();
            case ObjetoAuditado.ConjuntoDeRegistros conjunto -> "cantidad=" + conjunto.cantidad();
        };
        return "accion=" + evento.accion()
                + " recurso=" + evento.recurso()
                + " usuario=" + evento.actor().usuarioId()
                + " organizacion=" + evento.actor().organizacionId()
                + " " + objeto
                + " momento=" + FORMATO_DEL_MOMENTO.format(evento.momento());
    }
}
