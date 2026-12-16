package com.intoglobe.clinicas.integracion.audit;

/**
 * Tipo de recurso sobre el que ocurrió la acción.
 *
 * <p>Se nombra por su tipo y nunca por su contenido —«se consultó un paciente», no «se consultó a
 * María López, con domicilio en…»— y, igual que {@link AccionAuditada}, es un catálogo cerrado para que
 * no haya un campo donde quepa el dato clínico.</p>
 */
public enum RecursoAuditado {

    PACIENTE,

    /**
     * Una cita enlaza paciente, médico y consultorio: el evento nombra la cita y su id, nunca a las partes.
     */
    CITA,

    /**
     * El expediente: el evento nombra la nota por su id, porque su contenido es el dato clínico que no se registra.
     */
    NOTA_DE_CONSULTA,

    /**
     * Los antecedentes del paciente: el evento nombra al paciente dueño de la fila, nunca su contenido.
     */
    HISTORIA_CLINICA,

    /**
     * Un medicamento de la receta: el evento nombra la prescripción o la nota por su id, nunca el
     * medicamento ni la dosis.
     */
    PRESCRIPCION,

    /**
     * El piso de retención de expedientes (R18): el evento nombra la organización y el conteo de
     * candidatos, nunca a los pacientes de la lista.
     */
    RETENCION
}
