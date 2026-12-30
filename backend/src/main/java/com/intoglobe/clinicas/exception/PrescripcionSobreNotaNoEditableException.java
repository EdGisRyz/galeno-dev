package com.intoglobe.clinicas.exception;

/**
 * Un medicamento se agrega mientras se documenta la consulta: solo sobre una nota original y todavía
 * en borrador. Una vez cerrada la nota es registro clínico, y una corrección no admite receta propia
 * —enmienda el texto libre de la original, no sus datos estructurados—.
 */
public class PrescripcionSobreNotaNoEditableException extends RuntimeException {

    private PrescripcionSobreNotaNoEditableException(String mensaje) {
        super(mensaje);
    }

    public static PrescripcionSobreNotaNoEditableException porNotaCerrada() {
        return new PrescripcionSobreNotaNoEditableException("La nota de consulta está cerrada: la "
                + "receta se agrega mientras la nota es un borrador, no sobre un registro ya cerrado");
    }

    public static PrescripcionSobreNotaNoEditableException porSerCorreccion() {
        return new PrescripcionSobreNotaNoEditableException("Esa nota es una corrección: la receta "
                + "se agrega siempre a la nota original, nunca a una de sus correcciones");
    }
}
