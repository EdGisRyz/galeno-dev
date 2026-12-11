package com.intoglobe.clinicas.dto.request;

import java.time.OffsetDateTime;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/**
 * Cuerpo de la reprogramación de una cita.
 *
 * <p>Solo trae lo que cambia. Paciente, médico y motivo se copian de la cita original —el cliente no los
 * elige— y la duración sale del bloque de horario de la fecha nueva, como en el alta.</p>
 */
public record ReprogramacionDeCitaRequest(

        @Schema(description = "Inicio de la cita nueva en ISO-8601 con desplazamiento explícito. Debe ser futuro y caer dentro de un bloque de horario del médico.",
                example = "2026-12-20T11:00:00-06:00")
        @NotNull
        OffsetDateTime fechaHora,

        @Schema(description = "Identificador UUID del consultorio donde se atenderá la cita nueva.",
                example = "e1a2b3d4-5e6f-4a7b-8c9d-0e1f2a3b4c5d")
        @NotNull
        UUID consultorioId) {
}
