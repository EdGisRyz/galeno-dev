package com.intoglobe.clinicas.exception;

/**
 * Una nota cerrada ya es registro clínico: su contenido no se reescribe. El mensaje dice cuál es la vía en
 * lugar de solo negar la edición.
 */
public class NotaCerradaException extends RuntimeException {

    private NotaCerradaException(String mensaje) {
        super(mensaje);
    }

    public static NotaCerradaException alEditar() {
        return new NotaCerradaException("La nota de consulta está cerrada y su contenido ya no se "
                + "reescribe: lo que se enmienda se agrega como una corrección de esa nota");
    }
}
