package com.intoglobe.clinicas.controller;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.intoglobe.clinicas.dto.request.HistoriaClinicaRequest;
import com.intoglobe.clinicas.dto.response.ErrorResponse;
import com.intoglobe.clinicas.dto.response.HistoriaClinicaResponse;
import com.intoglobe.clinicas.security.TenantAccessGuard;
import com.intoglobe.clinicas.service.HistoriaClinicaService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Punto de entrada HTTP de los antecedentes del paciente: valida la forma y delega en
 * {@link HistoriaClinicaService}. Ningún error se construye aquí —los traduce
 * {@code GlobalExceptionHandler}— y ninguna entidad se nombra.
 *
 * <p><strong>Aquí no se decide autorización</strong>: el rol lo concede {@code SecurityConfig} y el
 * service acota el recurso a la organización del token a través del paciente.</p>
 */
@RestController
@RequestMapping("/api/v1/pacientes/{pacienteId}/historia-clinica")
@Tag(name = "v1 · expediente", description = "Antecedentes del paciente: heredofamiliares, personales patológicos y personales no patológicos.")
public class HistoriaClinicaController {

    private final HistoriaClinicaService historiaClinicaService;
    private final TenantAccessGuard tenantAccessGuard;

    public HistoriaClinicaController(HistoriaClinicaService historiaClinicaService,
            TenantAccessGuard tenantAccessGuard) {
        this.historiaClinicaService = historiaClinicaService;
        this.tenantAccessGuard = tenantAccessGuard;
    }

    /** Antes de la primera edición responde 200 con los antecedentes en null, no 404: el paciente existe. */
    @GetMapping
    @Operation(summary = "Leer los antecedentes de un paciente",
            description = "Devuelve los antecedentes heredofamiliares, personales patológicos y personales no patológicos del paciente. Si todavía no se han registrado, los tres campos, el autor y la fecha viajan en null.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Antecedentes del paciente, o la respuesta vacía si aún no se han registrado",
                    content = @Content(schema = @Schema(implementation = HistoriaClinicaResponse.class))),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Rol sin acceso al expediente",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Paciente inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<HistoriaClinicaResponse> buscarPorPaciente(
            @Parameter(description = "Identificador UUID del paciente.", example = "0c9f8a1b-2d3e-4f56-8a9b-1c2d3e4f5a6b")
            @PathVariable UUID pacienteId) {
        return ResponseEntity.ok(
                historiaClinicaService.buscarPorPaciente(pacienteId, tenantAccessGuard.usuarioActual()));
    }

    /** La primera edición crea la fila; las siguientes la reescriben: es la misma operación. */
    @PutMapping
    @Operation(summary = "Editar los antecedentes de un paciente",
            description = "Crea o reescribe los antecedentes heredofamiliares, personales patológicos y personales no patológicos del paciente. La primera edición crea la fila; las siguientes la reescriben.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Antecedentes actualizados",
                    content = @Content(schema = @Schema(implementation = HistoriaClinicaResponse.class))),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido o JSON mal formado",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Rol distinto de MEDICO",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Paciente inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<HistoriaClinicaResponse> actualizar(
            @Parameter(description = "Identificador UUID del paciente.", example = "0c9f8a1b-2d3e-4f56-8a9b-1c2d3e4f5a6b")
            @PathVariable UUID pacienteId,
            @Valid @RequestBody HistoriaClinicaRequest request) {
        return ResponseEntity.ok(historiaClinicaService.actualizar(
                pacienteId, tenantAccessGuard.usuarioActual(), request));
    }
}
