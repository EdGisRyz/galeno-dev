package com.intoglobe.clinicas.exception;

/**
 * Lo que se corrige es la nota original y cerrada: el borrador se edita directamente y la corrección se
 * agrega siempre a su original. Los dos rechazos son la misma premisa incumplida —no hay original cerrado
 * que corregir— y por eso comparten tipo y status.
 */
public class NotaNoCerradaException extends RuntimeException {

    private NotaNoCerradaException(String mensaje) {
        super(mensaje);
    }

    public static NotaNoCerradaException porBorrador() {
        return new NotaNoCerradaException("La nota todavía es un borrador y no se corrige: se edita "
                + "directamente y solo se corrige cuando está cerrada");
    }

    public static NotaNoCerradaException porSerCorreccion() {
        return new NotaNoCerradaException("Esa nota es una corrección: las correcciones se agregan "
                + "siempre a la nota original, nunca a otra corrección");
    }
}
