package com.intoglobe.clinicas.integracion.audit;

/**
 * Qué operación se auditó.
 *
 * <p>Es un catálogo cerrado a propósito: la acción se elige, no se escribe. Una acción como
 * texto libre invitaría a colar en ella lo que el evento no debe llevar —el nombre del paciente,
 * un diagnóstico, el motivo de la consulta—, que es exactamente el contenido que la auditoría de
 * accesos no registra. Un valor nuevo exige tocar este enum, y ese cambio se revisa.</p>
 *
 * <p>Solo se audita la operación que tuvo éxito: un rechazo por organización ajena (403) o por
 * paciente de otra organización (404) no es un acceso concedido y no produce evento. Los rechazos
 * de seguridad ya tienen su registro propio (R-SEG-10, ADR-014).</p>
 */
public enum AccionAuditada {

    /** Alta de un paciente. */
    ALTA_DE_PACIENTE,

    /** Consulta de un paciente concreto por identificador. */
    CONSULTA_DE_PACIENTE,

    /** Edición de los datos de un paciente existente. */
    EDICION_DE_PACIENTE,

    /** Baja lógica de un paciente. */
    BAJA_DE_PACIENTE,

    /**
     * Reactivación de un paciente dado de baja lógica.
     *
     * <p>Es una escritura con la misma forma que la baja y cambia el estado del registro, así que
     * dejar el par baja/reactivación con un solo lado auditado dejaría un hueco en la bitácora
     * justo en la operación que devuelve un expediente a circulación.</p>
     */
    REACTIVACION_DE_PACIENTE,

    /**
     * Consulta masiva: el listado de los pacientes de una organización.
     *
     * <p>Es una acción distinta de {@link #CONSULTA_DE_PACIENTE} porque el acceso también lo es:
     * el listado expone el conjunto, no un expediente.</p>
     */
    LISTADO_DE_PACIENTES
}
