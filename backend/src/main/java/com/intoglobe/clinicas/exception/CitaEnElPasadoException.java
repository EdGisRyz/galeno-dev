package com.intoglobe.clinicas.exception;

import java.time.OffsetDateTime;

/**
 * El instante pedido no sirve aunque los recursos existan: 400. No aplica al cambio de estado, porque una
 * cita de ayer se marca atendida hoy.
 */
public class CitaEnElPasadoException extends RuntimeException {

    private CitaEnElPasadoException(String mensaje) {
        super(mensaje);
    }

    public static CitaEnElPasadoException porNoSerFutura(OffsetDateTime fechaHora) {
        return new CitaEnElPasadoException("La cita no puede agendarse en " + fechaHora
                + ": la fecha y hora deben ser futuras. Elige un horario posterior al actual");
    }
}
