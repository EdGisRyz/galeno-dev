package com.intoglobe.clinicas.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Cuerpo de la edición de los antecedentes del paciente. Los tres campos son opcionales: un antecedente
 * sin nada que registrar también es información —"sin antecedentes heredofamiliares de importancia"—, y
 * no todos se llenan en la misma visita.
 */
public record HistoriaClinicaRequest(

        @Schema(description = "Antecedentes heredofamiliares, en texto libre.",
                example = "Madre con diabetes mellitus tipo 2; padre con hipertensión arterial",
                nullable = true)
        String antecedentesHeredofamiliares,

        @Schema(description = "Antecedentes personales patológicos, en texto libre.",
                example = "Apendicectomía en 2018; sin otros antecedentes quirúrgicos",
                nullable = true)
        String antecedentesPersonalesPatologicos,

        @Schema(description = "Antecedentes personales no patológicos, en texto libre. Incluye alergias.",
                example = "Alérgico a la penicilina; niega tabaquismo, alcoholismo o toxicomanías",
                nullable = true)
        String antecedentesPersonalesNoPatologicos) {
}
