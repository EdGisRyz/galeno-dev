package com.intoglobe.clinicas.exception;

import com.intoglobe.clinicas.model.EstadoCita;

/**
 * Una nota documenta una atención que ocurrió, así que la cita tiene que estar atendida. El identificador y el
 * estado son válidos: lo que impide la operación es el valor del estado.
 */
public class CitaNoAtendidaException extends RuntimeException {

    private CitaNoAtendidaException(String mensaje) {
        super(mensaje);
    }

    public static CitaNoAtendidaException porEstado(EstadoCita estado) {
        return new CitaNoAtendidaException("La cita está en estado " + estado
                + " y todavía no se ha atendido: marca la cita como ATENDIDA y después escribe la nota");
    }
}
