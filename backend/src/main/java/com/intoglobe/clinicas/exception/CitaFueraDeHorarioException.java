package com.intoglobe.clinicas.exception;

import java.time.OffsetDateTime;

/**
 * Una cita sin bloque de horario no tiene ni dónde existir ni cuánto durar: el bloque es el dueño de la
 * franja y de la duración, así que esto es dato inválido —400— y no un conflicto de estado.
 */
public class CitaFueraDeHorarioException extends RuntimeException {

    private CitaFueraDeHorarioException(String mensaje) {
        super(mensaje);
    }

    public static CitaFueraDeHorarioException porNoCaerEnNingunBloque(OffsetDateTime fechaHora) {
        return new CitaFueraDeHorarioException("La cita de " + fechaHora
                + " no cae en ningún bloque de horario del médico. Agenda primero su disponibilidad en "
                + "ese día y franja");
    }
}
