package com.intoglobe.clinicas.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

/** Un código del catálogo CIE-10, para el autocompletado del diagnóstico. */
public record Cie10Response(

        @Schema(description = "Código CIE-10.", example = "J00")
        String codigo,

        @Schema(description = "Descripción del código.",
                example = "Rinofaringitis aguda (resfriado común)")
        String descripcion) {
}
