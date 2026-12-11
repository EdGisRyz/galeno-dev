package com.intoglobe.clinicas.exception;

/**
 * Cancelar exige un motivo y una fecha que el cambio de estado no transporta; aceptarlo por ahí dejaría la
 * fila cancelada sin poder decir por qué. La petición está mal dirigida: 400.
 */
public class CancelacionPorCambioDeEstadoException extends RuntimeException {

    private CancelacionPorCambioDeEstadoException(String mensaje) {
        super(mensaje);
    }

    public static CancelacionPorCambioDeEstadoException noPermitida() {
        return new CancelacionPorCambioDeEstadoException("Cancelar una cita no se hace cambiándole el "
                + "estado: usa la operación de cancelación, que exige el motivo");
    }
}
