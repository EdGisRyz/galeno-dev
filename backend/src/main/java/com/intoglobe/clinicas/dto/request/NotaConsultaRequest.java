package com.intoglobe.clinicas.dto.request;

import java.math.BigDecimal;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * Cuerpo del alta y de la edición del borrador: el mismo contrato para los dos verbos, porque la validación
 * no diverge entre crear y actualizar. Sin cita —viene del path—, sin autor —sale del token—, sin cierre ni
 * creación —los pone el servidor— y sin corrección —una corrección no se declara a sí misma—.
 *
 * <p>Los signos vitales son opcionales —NOM-004 los pide "según se requiera"—; el diagnóstico y el
 * tratamiento son obligatorios, igual que {@code contenido}, porque son el contenido mínimo de toda nota
 * de evolución. {@code diagnosticoCie10} es el código del catálogo y puede venir nulo: no toda consulta
 * cierra en un diagnóstico codificable, pero si viene debe existir en {@code cie10_codigo}.</p>
 */
public record NotaConsultaRequest(

        @Schema(description = "Contenido de la consulta en texto libre. Obligatorio y sin límite de "
                + "longitud: la columna no lo declara.",
                example = "Paciente con dolor lumbar de dos semanas; se indica reposo relativo y "
                        + "control en dos semanas")
        @NotBlank
        String contenido,

        @Schema(description = "Talla en centímetros. Opcional: los signos vitales se registran según se "
                + "requiera.", example = "170.5", nullable = true)
        BigDecimal tallaCm,

        @Schema(description = "Peso en kilogramos. Opcional.", example = "68.2", nullable = true)
        BigDecimal pesoKg,

        @Schema(description = "Temperatura corporal en grados Celsius. Opcional.", example = "36.7",
                nullable = true)
        BigDecimal temperaturaC,

        @Schema(description = "Tensión arterial sistólica en mmHg. Opcional.", example = "120",
                nullable = true)
        Short taSistolica,

        @Schema(description = "Tensión arterial diastólica en mmHg. Opcional.", example = "80",
                nullable = true)
        Short taDiastolica,

        @Schema(description = "Frecuencia cardiaca en latidos por minuto. Opcional.", example = "72",
                nullable = true)
        Short frecuenciaCardiaca,

        @Schema(description = "Frecuencia respiratoria en respiraciones por minuto. Opcional.",
                example = "16", nullable = true)
        Short frecuenciaRespiratoria,

        @Schema(description = "Código CIE-10 del diagnóstico, si aplica. Debe existir en el catálogo.",
                example = "J00", nullable = true)
        String diagnosticoCie10,

        @Schema(description = "Diagnóstico o problema clínico en texto libre. Obligatorio: es contenido "
                + "mínimo de toda nota de evolución.",
                example = "Lumbalgia mecánica")
        @NotBlank
        String diagnosticoTexto,

        @Schema(description = "Tratamiento e indicaciones; al menos el medicamento con dosis, vía y "
                + "periodicidad cuando aplique. Obligatorio.",
                example = "Naproxeno 250 mg vía oral cada 12 horas por 5 días")
        @NotBlank
        String tratamiento) {
}
