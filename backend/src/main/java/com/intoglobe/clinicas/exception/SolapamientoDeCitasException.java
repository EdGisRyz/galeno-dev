package com.intoglobe.clinicas.exception;

import java.time.OffsetDateTime;

/**
 * Compara instantes absolutos con la duración de la cita, no días de la semana: por eso no reutiliza la
 * excepción de solapamiento de bloques. El mensaje no nombra la cita en conflicto, que es de otro paciente.
 */
public class SolapamientoDeCitasException extends RuntimeException {

    private SolapamientoDeCitasException(String mensaje) {
        super(mensaje);
    }

    public static SolapamientoDeCitasException enElIntervalo(OffsetDateTime desde,
            OffsetDateTime hasta) {
        return new SolapamientoDeCitasException("La cita de " + desde + " a " + hasta
                + " se solapa con otra cita ya agendada de este médico. Elige un horario libre");
    }
}
