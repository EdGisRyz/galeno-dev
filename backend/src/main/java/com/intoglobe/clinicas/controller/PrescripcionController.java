package com.intoglobe.clinicas.controller;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.intoglobe.clinicas.dto.request.PrescripcionRequest;
import com.intoglobe.clinicas.dto.response.ErrorResponse;
import com.intoglobe.clinicas.dto.response.PrescripcionResponse;
import com.intoglobe.clinicas.security.TenantAccessGuard;
import com.intoglobe.clinicas.service.PrescripcionService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Punto de entrada HTTP de la receta estructurada: valida la forma y delega en
 * {@link PrescripcionService}. Ningún error se construye aquí —los traduce
 * {@code GlobalExceptionHandler}— y ninguna entidad se nombra.
 *
 * <p>La colección cuelga de la nota, que es el ancla clínica; el ítem es plano y suspender/reactivar
 * son verbos propios, como {@code /medicos/{id}/activar}.</p>
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "v1 · expediente", description = "Receta estructurada de la nota de consulta: alta de un medicamento, lectura de los de una nota, suspensión y reactivación.")
public class PrescripcionController {

    private static final String RUTA_PLANA_DE_LA_PRESCRIPCION = "/api/v1/prescripciones/";

    private final PrescripcionService prescripcionService;
    private final TenantAccessGuard tenantAccessGuard;

    public PrescripcionController(PrescripcionService prescripcionService,
            TenantAccessGuard tenantAccessGuard) {
        this.prescripcionService = prescripcionService;
        this.tenantAccessGuard = tenantAccessGuard;
    }

    @PostMapping("/notas/{notaId}/prescripciones")
    @Operation(summary = "Agregar un medicamento a la receta",
            description = "Agrega un medicamento a la receta de una nota de consulta. Solo se admite sobre una nota original y todavía en borrador: una cerrada ya es registro clínico y una corrección no tiene receta propia.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Medicamento agregado",
                    content = @Content(schema = @Schema(implementation = PrescripcionResponse.class))),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido, JSON mal formado o algún campo obligatorio en blanco",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Rol distinto de MEDICO, cuenta de médico sin médico asociado, o nota de la cita de otro médico de la misma organización",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Nota inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "La nota está cerrada o es una corrección",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<PrescripcionResponse> crear(
            @Parameter(description = "Identificador UUID de la nota en borrador.", example = "2b4d6f80-1a3c-4e59-9f21-7c8b5a4d3e2f")
            @PathVariable UUID notaId,
            @Valid @RequestBody PrescripcionRequest request) {
        var creada = prescripcionService.crear(notaId, tenantAccessGuard.usuarioActual(), request);
        return ResponseEntity.created(URI.create(RUTA_PLANA_DE_LA_PRESCRIPCION + creada.id()))
                .body(creada);
    }

    @GetMapping("/notas/{notaId}/prescripciones")
    @Operation(summary = "Listar los medicamentos de una nota",
            description = "Devuelve los medicamentos de la receta de una nota, activos y suspendidos, ordenados por fecha de alta.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Medicamentos de la nota",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = PrescripcionResponse.class)))),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Rol sin acceso al expediente",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Nota inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<List<PrescripcionResponse>> listarPorNota(
            @Parameter(description = "Identificador UUID de la nota.", example = "2b4d6f80-1a3c-4e59-9f21-7c8b5a4d3e2f")
            @PathVariable UUID notaId) {
        return ResponseEntity.ok(
                prescripcionService.listarPorNota(notaId, tenantAccessGuard.usuarioActual()));
    }

    @PostMapping("/prescripciones/{id}/suspender")
    @Operation(summary = "Suspender un medicamento",
            description = "Marca un medicamento de la receta como suspendido. La operación es idempotente y no devuelve cuerpo.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Medicamento suspendido, o ya estaba suspendido, sin cuerpo",
                    content = @Content),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Rol distinto de MEDICO",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Medicamento inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<Void> suspender(
            @Parameter(description = "Identificador UUID del medicamento a suspender.", example = "7c1d2e3f-4a5b-4c6d-8e9f-0a1b2c3d4e5f")
            @PathVariable UUID id) {
        prescripcionService.suspender(id, tenantAccessGuard.usuarioActual());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/prescripciones/{id}/reactivar")
    @Operation(summary = "Reactivar un medicamento",
            description = "Revierte la suspensión de un medicamento de la receta. La operación es idempotente y no devuelve cuerpo.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Medicamento reactivado, o ya estaba activo, sin cuerpo",
                    content = @Content),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Rol distinto de MEDICO",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Medicamento inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<Void> reactivar(
            @Parameter(description = "Identificador UUID del medicamento a reactivar.", example = "7c1d2e3f-4a5b-4c6d-8e9f-0a1b2c3d4e5f")
            @PathVariable UUID id) {
        prescripcionService.reactivar(id, tenantAccessGuard.usuarioActual());
        return ResponseEntity.noContent().build();
    }
}
