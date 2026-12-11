package com.intoglobe.clinicas.dto.response;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.intoglobe.clinicas.model.CanceladaPor;
import com.intoglobe.clinicas.model.EstadoCita;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Salida de una cita, plana: las asociaciones viajan como identificadores, así que la serialización no
 * depende del {@code LAZY} ni filtra la ficha de nadie. Los dos motivos van separados porque uno es clínico.
 */
public record CitaResponse(

        @Schema(description = "Identificador único de la cita.", example = "4a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d")
        UUID id,

        @Schema(description = "Identificador de la organización dueña de la cita.", example = "3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90")
        UUID organizacionId,

        @Schema(description = "Identificador del paciente citado.", example = "0c9f8a1b-2d3e-4f56-8a9b-1c2d3e4f5a6b")
        UUID pacienteId,

        @Schema(description = "Identificador del médico que atiende.", example = "b1a2c3d4-5e6f-4a7b-8c9d-0e1f2a3b4c5d")
        UUID medicoId,

        @Schema(description = "Identificador del consultorio donde se atiende.", example = "e1a2b3d4-5e6f-4a7b-8c9d-0e1f2a3b4c5d")
        UUID consultorioId,

        @Schema(description = "Inicio de la cita, con el desplazamiento con que se agendó.", example = "2026-12-15T10:30:00-06:00")
        OffsetDateTime fechaHora,

        @Schema(description = "Duración en minutos, heredada del bloque de horario del médico.", example = "30")
        short duracionMin,

        @Schema(description = "Estado actual de la cita.", example = "CONFIRMADA",
                allowableValues = {"SIN_CONFIRMAR", "CONFIRMADA", "CANCELADA", "REAGENDADA",
                        "NO_ASISTIO", "ATENDIDA"})
        EstadoCita estado,

        @Schema(description = "Motivo de la consulta; null si no se registró.",
                example = "Revisión de control",
                nullable = true)
        String motivo,

        @Schema(description = "Razón de la cancelación; null mientras la cita no esté cancelada.",
                example = "La paciente reprogramó por viaje",
                nullable = true)
        String motivoCancelacion,

        @Schema(description = "Instante de la cancelación; null mientras la cita no esté cancelada.",
                example = "2026-12-12T18:05:00-06:00",
                nullable = true)
        OffsetDateTime canceladaEn,

        @Schema(description = "Categoría del rol que canceló la cita; null mientras no esté cancelada.",
                example = "RECEPCIONISTA",
                allowableValues = {"PACIENTE", "ADMIN", "MEDICO", "RECEPCIONISTA"},
                nullable = true)
        CanceladaPor canceladaPor,

        @Schema(description = "Identificador de la cita que esta reemplazó al reprogramarse; null si es la primera agendación.",
                example = "9b8c7d6e-5f4a-4b3c-8d2e-1f0a9b8c7d6e",
                nullable = true)
        UUID citaOrigenId,

        @Schema(description = "Fecha y hora en que se registró la cita.", example = "2026-12-10T19:20:00-06:00")
        OffsetDateTime createdAt) {
}
