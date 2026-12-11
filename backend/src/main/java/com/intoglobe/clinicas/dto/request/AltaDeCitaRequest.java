package com.intoglobe.clinicas.dto.request;

import java.time.OffsetDateTime;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/**
 * Cuerpo del alta de una cita.
 *
 * <p>No recibe la organización —sale del token, y el path solo la contrasta—, ni la duración, que la
 * dicta el bloque de horario del médico que contiene el inicio pedido, ni el estado, que nace en la
 * columna: un cliente que los enviara elegiría el dueño de la cita, cuánto dura y si ya ocurrió.</p>
 */
public record AltaDeCitaRequest(

        @Schema(description = "Identificador UUID del paciente citado.", example = "0c9f8a1b-2d3e-4f56-8a9b-1c2d3e4f5a6b")
        @NotNull
        UUID pacienteId,

        @Schema(description = "Identificador UUID del médico que atiende.", example = "b1a2c3d4-5e6f-4a7b-8c9d-0e1f2a3b4c5d")
        @NotNull
        UUID medicoId,

        @Schema(description = "Identificador UUID del consultorio donde se atiende.", example = "e1a2b3d4-5e6f-4a7b-8c9d-0e1f2a3b4c5d")
        @NotNull
        UUID consultorioId,

        @Schema(description = "Inicio de la cita en ISO-8601 con desplazamiento explícito (por ejemplo -06:00). Debe caer dentro de un bloque de horario del médico.",
                example = "2026-12-15T10:30:00-06:00")
        @NotNull
        OffsetDateTime fechaHora,

        @Schema(description = "Motivo de la consulta; null si no se registró. La columna es TEXT, sin límite.",
                example = "Revisión de control",
                nullable = true)
        String motivo) {
}
