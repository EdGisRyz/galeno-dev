package com.intoglobe.clinicas.exception;

import java.time.OffsetDateTime;

/**
 * El rango es semiabierto, así que uno invertido o vacío no puede devolver nada y el cliente no sabría si
 * la agenda está libre o si pidió mal las fechas. Es dato, no estado: 400.
 */
public class RangoDeAgendaInvalidoException extends RuntimeException {

    private RangoDeAgendaInvalidoException(String mensaje) {
        super(mensaje);
    }

    public static RangoDeAgendaInvalidoException porRangoInvertido(OffsetDateTime desde,
            OffsetDateTime hasta) {
        return new RangoDeAgendaInvalidoException("El rango de la agenda no es válido: 'desde' ("
                + desde + ") debe ser estrictamente anterior a 'hasta' (" + hasta + ")");
    }
}
