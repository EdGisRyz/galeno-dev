package com.intoglobe.clinicas.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * Cuerpo del alta de un medicamento de la receta. Sin nota —viene del path—, sin organización ni
 * médico —se resuelven atravesando la nota— y sin estado ni fecha —los pone el servidor—.
 *
 * <p>{@code nombreComercial}, {@code viaAdministracion} e {@code instrucciones} son opcionales; el
 * resto es el contenido mínimo de una indicación: qué medicamento, en qué dosis y con qué frecuencia y
 * duración.</p>
 */
public record PrescripcionRequest(

        @Schema(description = "Nombre genérico del medicamento. Obligatorio.", example = "Naproxeno")
        @NotBlank
        String medicamento,

        @Schema(description = "Nombre comercial o de marca, si aplica.", example = "Flanax",
                nullable = true)
        String nombreComercial,

        @Schema(description = "Dosis de cada toma. Obligatoria.", example = "250 mg")
        @NotBlank
        String dosis,

        @Schema(description = "Vía de administración, si aplica.", example = "Oral", nullable = true)
        String viaAdministracion,

        @Schema(description = "Frecuencia de administración. Obligatoria.", example = "Cada 12 horas")
        @NotBlank
        String frecuencia,

        @Schema(description = "Duración del tratamiento con este medicamento. Obligatoria.",
                example = "5 días")
        @NotBlank
        String duracion,

        @Schema(description = "Indicaciones adicionales de este medicamento, si aplica.",
                example = "Tomar con alimentos", nullable = true)
        String instrucciones) {
}
