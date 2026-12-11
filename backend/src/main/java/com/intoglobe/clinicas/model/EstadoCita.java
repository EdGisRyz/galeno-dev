package com.intoglobe.clinicas.model;

/**
 * Estados por los que pasa una cita. Las constantes son espejo EXACTO del CHECK
 * {@code cita_estado_check} y están en el orden en que el esquema declara los valores: las cinco de
 * la tabla base y {@code ATENDIDA}, que la migración V12 agregó al mismo CHECK. No se agregan
 * valores aquí sin migrar primero el constraint.
 */
public enum EstadoCita {

    SIN_CONFIRMAR,
    CONFIRMADA,
    CANCELADA,
    REAGENDADA,
    NO_ASISTIO,
    ATENDIDA
}
