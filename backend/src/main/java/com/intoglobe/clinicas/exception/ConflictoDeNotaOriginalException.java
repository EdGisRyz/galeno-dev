package com.intoglobe.clinicas.exception;

/**
 * Cada cita documenta su atención una sola vez: la segunda nota es una corrección y se agrega a la original.
 * El alta no comprueba antes de insertar, así que la restricción de la tabla decide y aquí el rechazo se
 * nombra; es 409 porque la cita existe y lo que ya está ocupado es su lugar en el expediente.
 */
public class ConflictoDeNotaOriginalException extends RuntimeException {

    private ConflictoDeNotaOriginalException(String mensaje) {
        super(mensaje);
    }

    public static ConflictoDeNotaOriginalException porSegundaOriginal() {
        return new ConflictoDeNotaOriginalException(
                "Esta cita ya tiene su nota de consulta. Cada cita tiene una sola nota original, "
                        + "y lo que se enmienda se agrega como una corrección de esa nota");
    }
}
