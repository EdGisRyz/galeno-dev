package com.intoglobe.clinicas.repository;

import java.time.OffsetDateTime;

/**
 * Proyección de {@link NotaConsultaRepository#listarPacientesConExpedienteVencido}: no hace falta
 * cargar la entidad completa para un reporte de solo lectura.
 *
 * <p>{@code pacienteId} viaja como texto, no como {@link java.util.UUID}: la consulta nativa lo
 * castea a {@code VARCHAR} porque la proyección de Spring Data no convierte el {@code byte[]} que
 * devuelve una columna UUID nativa. Quien lo use lo reconstruye con {@code UUID.fromString}.</p>
 */
public interface PacienteConUltimaActividad {

    String getPacienteId();

    String getNombrePaciente();

    OffsetDateTime getUltimaActividad();
}
