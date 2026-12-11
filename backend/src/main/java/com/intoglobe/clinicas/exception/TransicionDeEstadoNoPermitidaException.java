package com.intoglobe.clinicas.exception;

import com.intoglobe.clinicas.model.EstadoCita;

/**
 * Un solo tipo porque el hecho es uno: la petición está bien y lo que impide la operación es el estado en
 * que quedó la cita —409, no 400—. Cubre las aristas fuera de la matriz, los terminales y la
 * reprogramación de una cita muerta.
 */
public class TransicionDeEstadoNoPermitidaException extends RuntimeException {

    private TransicionDeEstadoNoPermitidaException(String mensaje) {
        super(mensaje);
    }

    public static TransicionDeEstadoNoPermitidaException entreEstados(EstadoCita actual,
            EstadoCita solicitado) {
        return new TransicionDeEstadoNoPermitidaException("Una cita en estado " + actual
                + " no puede pasar a " + solicitado + ". Consulta las transiciones admitidas");
    }

    public static TransicionDeEstadoNoPermitidaException alCancelar(EstadoCita actual) {
        return new TransicionDeEstadoNoPermitidaException("Una cita en estado " + actual
                + " no se puede cancelar: su ciclo ya terminó y no se reescribe");
    }

    public static TransicionDeEstadoNoPermitidaException alReprogramar(EstadoCita actual) {
        return new TransicionDeEstadoNoPermitidaException("Una cita en estado " + actual
                + " no se puede reprogramar: la cita viva es otra, o ninguna");
    }
}
