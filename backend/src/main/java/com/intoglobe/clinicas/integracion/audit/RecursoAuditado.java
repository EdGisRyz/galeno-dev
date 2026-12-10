package com.intoglobe.clinicas.integracion.audit;

/**
 * Tipo de recurso sobre el que ocurrió la acción.
 *
 * <p>El recurso se nombra por su tipo y nunca por su contenido: el evento dice «se consultó un
 * paciente», no «se consultó a María López, con domicilio en…». Igual que
 * {@link AccionAuditada}, es un catálogo cerrado para que no haya un campo donde quepa el dato
 * clínico. Hoy solo hay pacientes porque es el primer módulo con información de paciente, que es
 * el disparador que ADR-014 esperaba; los demás tipos se agregan cuando exista su propio acceso
 * auditado.</p>
 */
public enum RecursoAuditado {

    /** El recurso es un paciente o el conjunto de pacientes de una organización. */
    PACIENTE
}
