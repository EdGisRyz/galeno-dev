package com.intoglobe.clinicas.exception;

import java.time.LocalTime;

/**
 * Excepción de negocio para un bloque de disponibilidad con el rango horario invertido o vacío.
 *
 * <p>{@code horaInicio} debe ser estrictamente anterior a {@code horaFin}. La base lo declara desde la V5
 * ({@code horario_medico_rango_check}), pero el cliente recibe un 400 con mensaje en lugar de un error de
 * integridad, porque Bean Validation tampoco puede comparar dos campos del mismo cuerpo. Un bloque de duración cero
 * ({@code horaInicio == horaFin}) cae aquí a propósito: no contiene ninguna cita posible y además no se solaparía con
 * nada, desactivando la comprobación de solapamientos.</p>
 */
public class RangoHorarioInvalidoException extends RuntimeException {

    /**
     * Construye la excepción indicando el rango rechazado.
     *
     * @param horaInicio hora de inicio enviada en el cuerpo
     * @param horaFin    hora de fin enviada en el cuerpo
     */
    public RangoHorarioInvalidoException(LocalTime horaInicio, LocalTime horaFin) {
        super("El rango horario no es válido: la hora de inicio (" + horaInicio
                + ") debe ser estrictamente anterior a la hora de fin (" + horaFin + ")");
    }
}
