package com.intoglobe.clinicas.model;

/**
 * Categoría del rol que canceló una cita: las cuatro constantes del CHECK {@code
 * cita_cancelada_por_check}, en el orden en que la migración las declara. La cuenta concreta no
 * está aquí —la fila dice qué papel canceló y la auditoría, quién— y el tipo cierra el conjunto.
 */
public enum CanceladaPor {

    PACIENTE,
    ADMIN,
    MEDICO,
    RECEPCIONISTA
}
