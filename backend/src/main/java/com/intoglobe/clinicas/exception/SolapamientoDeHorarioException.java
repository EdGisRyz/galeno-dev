package com.intoglobe.clinicas.exception;

import java.time.LocalTime;

import com.intoglobe.clinicas.model.DiasDeLaSemana;

/**
 * Excepción de negocio para un bloque de disponibilidad que se solapa con otro del mismo médico y día.
 *
 * <p>La regla depende del estado de la base —compara el bloque enviado con los ya agendados—, así que no es
 * expresable con anotaciones del DTO. El esquema no declara ninguna restricción de exclusión sobre
 * {@code horario_medico} —la V5 la deja pendiente porque H2 no soporta {@code EXCLUDE USING gist}—, de modo que la
 * comprobación la hace el service antes de guardar, con intervalo semiabierto: dos bloques contiguos (09:00-10:00 y
 * 10:00-11:00) <em>no</em> se solapan y son válidos. El mensaje nunca expone qué bloque existente produjo el
 * conflicto.</p>
 */
public class SolapamientoDeHorarioException extends RuntimeException {

    /**
     * Construye la excepción indicando el bloque rechazado.
     *
     * @param diaSemana  día de la semana del bloque, {@code 0=Domingo .. 6=Sábado}
     * @param horaInicio hora de inicio del bloque
     * @param horaFin    hora de fin del bloque
     */
    public SolapamientoDeHorarioException(short diaSemana, LocalTime horaInicio, LocalTime horaFin) {
        super("El bloque de " + horaInicio + " a " + horaFin + " del "
                + DiasDeLaSemana.nombre(diaSemana)
                + " se solapa con otro bloque ya agendado de este médico");
    }
}
