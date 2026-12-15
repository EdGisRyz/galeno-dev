package com.intoglobe.clinicas.integracion.audit;

/**
 * Qué operación se auditó.
 *
 * <p><strong>Catálogo cerrado a propósito:</strong> la acción se elige, no se escribe. Una acción de
 * texto libre invitaría a colar en ella lo que el evento no debe llevar —el nombre del paciente, un
 * diagnóstico—, que es justo lo que la auditoría de accesos no registra; un valor nuevo exige tocar
 * este enum, y ese cambio se revisa.</p>
 *
 * <p>Solo se audita la operación que tuvo éxito: un rechazo por organización ajena ({@code 403}) o por
 * paciente de otra organización ({@code 404}) no es un acceso concedido y no produce evento. Los
 * rechazos de seguridad tienen su registro propio (ADR-014).</p>
 */
public enum AccionAuditada {

    ALTA_DE_PACIENTE,

    CONSULTA_DE_PACIENTE,

    EDICION_DE_PACIENTE,

    BAJA_DE_PACIENTE,

    /**
     * Misma forma que la baja y mismo efecto: dejar el par baja/reactivación con un solo lado auditado
     * dejaría un hueco justo en la operación que devuelve un expediente a circulación.
     */
    REACTIVACION_DE_PACIENTE,

    /**
     * El listado expone el conjunto y no un expediente, así que el acceso es otro y se audita aparte de
     * {@link #CONSULTA_DE_PACIENTE}.
     */
    LISTADO_DE_PACIENTES,

    ALTA_DE_CITA,

    CAMBIO_DE_ESTADO_DE_CITA,

    /**
     * La fila guarda la categoría de quien canceló y no su usuario: sin este evento, el «quién» se pierde.
     */
    CANCELACION_DE_CITA,

    /**
     * Se audita la cita nueva; que reemplace a otra lo registra su {@code cita_origen_id}, no el evento.
     */
    REPROGRAMACION_DE_CITA,

    /**
     * La consulta por id se audita aparte del listado: abre el registro de una atención concreta.
     */
    CONSULTA_DE_CITA,

    /**
     * Una agenda es un acceso masivo, así que se audita por su tamaño y nunca por los id que expuso.
     */
    LISTADO_DE_CITAS,

    /**
     * Documenta una atención que ocurrió; sin este evento, escribir el expediente no dejaría rastro.
     */
    ALTA_DE_NOTA_DE_CONSULTA,

    /**
     * El borrador se edita antes de firmarlo, y esa escritura también accede al expediente.
     */
    EDICION_DE_NOTA_DE_CONSULTA,

    /**
     * Cerrar sella el registro clínico: es el acto que lo vuelve inmutable.
     */
    CIERRE_DE_NOTA_DE_CONSULTA,

    /**
     * La corrección es una fila nueva firmada por otro médico, y el evento deja constancia de quién la firmó.
     */
    CORRECCION_DE_NOTA_DE_CONSULTA,

    /**
     * La lectura por id abre una nota concreta del expediente de un paciente.
     */
    CONSULTA_DE_NOTA_DE_CONSULTA,

    /**
     * El conjunto de notas de una atención: se identifica por la cita, no por las notas que devolvió.
     */
    LISTADO_DE_NOTAS_DE_CITA,

    /**
     * La lectura del expediente completo es masiva: se audita por su tamaño y nunca por los id.
     */
    LISTADO_DE_NOTAS_DE_PACIENTE,

    /**
     * Abre los antecedentes del paciente —heredofamiliares y personales—, que son dato clínico aunque
     * vivan en su propia tabla y no en {@code nota_consulta}.
     */
    CONSULTA_DE_HISTORIA_CLINICA,

    /**
     * Escribe o reescribe los antecedentes; cubre tanto la primera alta perezosa como las ediciones
     * siguientes, porque las dos son la misma operación de negocio.
     */
    EDICION_DE_HISTORIA_CLINICA,

    /**
     * Agrega un medicamento a la receta de una nota en borrador.
     */
    ALTA_DE_PRESCRIPCION,

    /**
     * El conjunto de medicamentos de una nota: se identifica por la nota, no por las prescripciones
     * que devolvió.
     */
    LISTADO_DE_PRESCRIPCIONES_DE_NOTA,

    /**
     * Suspende o reactiva un medicamento; cubre las dos direcciones, igual que
     * {@code CAMBIO_DE_ESTADO_DE_CITA}.
     */
    CAMBIO_DE_ESTADO_DE_PRESCRIPCION,

    /**
     * Lista los expedientes que ya pasaron el piso de retención de cinco años (R18). Es una consulta
     * masiva de solo lectura —no borra nada—, así que se audita como
     * {@link ObjetoAuditado.ConjuntoDeRegistros}, igual que el listado de notas por paciente.
     */
    LISTADO_DE_CANDIDATOS_A_PURGA
}
