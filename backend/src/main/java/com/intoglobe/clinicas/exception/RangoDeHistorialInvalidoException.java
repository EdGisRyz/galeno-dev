package com.intoglobe.clinicas.exception;

import java.time.OffsetDateTime;

/**
 * El expediente se lee por rango obligatorio y semiabierto: sin las dos fechas no hay consulta, y uno
 * invertido o vacío no puede devolver nada, así que el cliente no sabría si el expediente está vacío o si
 * pidió mal. Es dato, no estado: 400.
 */
public class RangoDeHistorialInvalidoException extends RuntimeException {

    private RangoDeHistorialInvalidoException(String mensaje) {
        super(mensaje);
    }

    public static RangoDeHistorialInvalidoException porRangoInvertido(OffsetDateTime desde,
            OffsetDateTime hasta) {
        return new RangoDeHistorialInvalidoException("El rango del expediente no es válido: 'desde' ("
                + desde + ") debe ser estrictamente anterior a 'hasta' (" + hasta + ")");
    }

    public static RangoDeHistorialInvalidoException porParametroAusente(String parametro) {
        return new RangoDeHistorialInvalidoException(
                "El parámetro '" + parametro + "' es obligatorio");
    }
}
