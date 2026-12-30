package com.intoglobe.clinicas.dto.response;

import java.time.OffsetDateTime;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Salida de los antecedentes de un paciente. Antes de la primera edición la fila no existe —alta
 * perezosa, igual que el borrador de {@code nota_consulta}—, y esta respuesta lo representa con los tres
 * antecedentes, {@code autorId} y {@code actualizadaEn} en {@code null}: el paciente existe, sus
 * antecedentes simplemente no se han registrado todavía.
 */
public record HistoriaClinicaResponse(

        @Schema(description = "Identificador del paciente dueño de los antecedentes.",
                example = "0c9f8a1b-2d3e-4f56-8a9b-1c2d3e4f5a6b")
        UUID pacienteId,

        @Schema(description = "Antecedentes heredofamiliares; null si todavía no se han registrado.",
                example = "Madre con diabetes mellitus tipo 2; padre con hipertensión arterial",
                nullable = true)
        String antecedentesHeredofamiliares,

        @Schema(description = "Antecedentes personales patológicos; null si todavía no se han "
                + "registrado.",
                example = "Apendicectomía en 2018; sin otros antecedentes quirúrgicos", nullable = true)
        String antecedentesPersonalesPatologicos,

        @Schema(description = "Antecedentes personales no patológicos, incluidas alergias; null si "
                + "todavía no se han registrado.",
                example = "Alérgico a la penicilina; niega tabaquismo, alcoholismo o toxicomanías",
                nullable = true)
        String antecedentesPersonalesNoPatologicos,

        @Schema(description = "Identificador de la cuenta que firmó la última edición; null si "
                + "todavía no se ha editado.",
                example = "9f0d2c4a-1b2e-4c7d-9a11-5b7f3e2d1a01", nullable = true)
        UUID autorId,

        @Schema(description = "Fecha y hora de la última edición; null si todavía no se ha editado.",
                example = "2026-12-15T11:20:00-06:00", nullable = true)
        OffsetDateTime actualizadaEn) {
}
