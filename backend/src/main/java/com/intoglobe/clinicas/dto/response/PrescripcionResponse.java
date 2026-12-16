package com.intoglobe.clinicas.dto.response;

import java.time.OffsetDateTime;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Salida de un medicamento de la receta, plana: la nota viaja como identificador y ninguna entidad se
 * serializa.
 */
public record PrescripcionResponse(

        @Schema(description = "Identificador único del medicamento.",
                example = "7c1d2e3f-4a5b-4c6d-8e9f-0a1b2c3d4e5f")
        UUID id,

        @Schema(description = "Identificador de la nota de consulta que originó esta receta.",
                example = "2b4d6f80-1a3c-4e59-9f21-7c8b5a4d3e2f")
        UUID notaConsultaId,

        @Schema(description = "Nombre genérico del medicamento.", example = "Naproxeno")
        String medicamento,

        @Schema(description = "Nombre comercial o de marca; null si no se indicó.", example = "Flanax",
                nullable = true)
        String nombreComercial,

        @Schema(description = "Dosis de cada toma.", example = "250 mg")
        String dosis,

        @Schema(description = "Vía de administración; null si no se indicó.", example = "Oral",
                nullable = true)
        String viaAdministracion,

        @Schema(description = "Frecuencia de administración.", example = "Cada 12 horas")
        String frecuencia,

        @Schema(description = "Duración del tratamiento con este medicamento.", example = "5 días")
        String duracion,

        @Schema(description = "Indicaciones adicionales; null si no se indicaron.",
                example = "Tomar con alimentos", nullable = true)
        String instrucciones,

        @Schema(description = "Si el medicamento sigue vigente. false cuando se suspendió.",
                example = "true")
        boolean activo,

        @Schema(description = "Fecha y hora en que se registró el medicamento.",
                example = "2026-12-15T11:20:00-06:00")
        OffsetDateTime createdAt) {
}
