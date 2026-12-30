package com.intoglobe.clinicas.exception;

/**
 * Lo que se corrige es una nota cerrada: el borrador se edita directamente y solo se corrige cuando ya
 * es historia, sea la original o una corrección previa.
 */
public class NotaNoCerradaException extends RuntimeException {

    private NotaNoCerradaException(String mensaje) {
        super(mensaje);
    }

    public static NotaNoCerradaException porBorrador() {
        return new NotaNoCerradaException("La nota todavía es un borrador y no se corrige: se edita "
                + "directamente y solo se corrige cuando está cerrada");
    }
}
