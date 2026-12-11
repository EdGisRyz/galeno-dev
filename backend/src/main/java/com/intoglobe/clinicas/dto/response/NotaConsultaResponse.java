package com.intoglobe.clinicas.dto.response;

import java.time.OffsetDateTime;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Salida de una nota de consulta, plana: las asociaciones viajan como identificadores y ninguna entidad se
 * serializa. La cita y el paciente se resuelven atravesando la original cuando la fila es una corrección,
 * porque esa fila no lleva {@code cita_id}; el cliente no tiene que resolver nada por su cuenta.
 */
public record NotaConsultaResponse(

        @Schema(description = "Identificador único de la nota.",
                example = "2b4d6f80-1a3c-4e59-9f21-7c8b5a4d3e2f")
        UUID id,

        @Schema(description = "Identificador de la cita donde se atendió. En una corrección es la cita de "
                + "su original.",
                example = "4a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d")
        UUID citaId,

        @Schema(description = "Identificador del paciente atendido, derivado de la cita.",
                example = "0c9f8a1b-2d3e-4f56-8a9b-1c2d3e4f5a6b")
        UUID pacienteId,

        @Schema(description = "Identificador de la cuenta que firmó la nota; sale del token del que la "
                + "escribió, nunca del cuerpo.",
                example = "9f0d2c4a-1b2e-4c7d-9a11-5b7f3e2d1a01")
        UUID autorId,

        @Schema(description = "Contenido de la consulta en texto libre.",
                example = "Paciente con dolor lumbar de dos semanas; se indica reposo relativo y control "
                        + "en dos semanas")
        String contenido,

        @Schema(description = "Instante de cierre; null mientras la nota sea un borrador editable.",
                example = "2026-12-15T18:05:00-06:00",
                nullable = true)
        OffsetDateTime cerradaEn,

        @Schema(description = "Identificador de la nota que esta corrige; null si es la nota original.",
                example = "2b4d6f80-1a3c-4e59-9f21-7c8b5a4d3e2f",
                nullable = true)
        UUID correccionDe,

        @Schema(description = "Fecha y hora en que se registró la nota.",
                example = "2026-12-15T11:20:00-06:00")
        OffsetDateTime createdAt) {
}
