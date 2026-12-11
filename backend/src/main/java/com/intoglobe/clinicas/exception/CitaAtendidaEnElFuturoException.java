package com.intoglobe.clinicas.exception;

import java.time.OffsetDateTime;

/**
 * Declarar atendida una cita que todavía no empezó documentaría una atención que no ocurrió, y el expediente
 * acepta la nota precisamente porque el estado ya lo afirma. Es 409 y no 400 porque la petición es válida y lo
 * que choca es el momento; el mensaje solo repite el inicio que el cliente ya conoce, sin datos clínicos.
 */
public class CitaAtendidaEnElFuturoException extends RuntimeException {

    private CitaAtendidaEnElFuturoException(String mensaje) {
        super(mensaje);
    }

    public static CitaAtendidaEnElFuturoException porNoHaberEmpezado(OffsetDateTime fechaHora) {
        return new CitaAtendidaEnElFuturoException("La cita no puede marcarse ATENDIDA en " + fechaHora
                + ": todavía no ha empezado. Marca la atención cuando haya pasado su hora de inicio");
    }
}
