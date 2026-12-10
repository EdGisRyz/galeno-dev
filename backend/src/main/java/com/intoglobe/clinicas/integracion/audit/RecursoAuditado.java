package com.intoglobe.clinicas.integracion.audit;

/**
 * Tipo de recurso sobre el que ocurrió la acción.
 *
 * <p>Se nombra por su tipo y nunca por su contenido —«se consultó un paciente», no «se consultó a
 * María López, con domicilio en…»— y, igual que {@link AccionAuditada}, es un catálogo cerrado para que
 * no haya un campo donde quepa el dato clínico. Hoy solo hay pacientes porque es el primer módulo con
 * información de paciente, el disparador que ADR-014 esperaba.</p>
 */
public enum RecursoAuditado {

    PACIENTE
}
