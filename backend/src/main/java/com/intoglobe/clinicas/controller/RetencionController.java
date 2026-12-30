package com.intoglobe.clinicas.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.intoglobe.clinicas.dto.response.CandidatoAPurgaResponse;
import com.intoglobe.clinicas.dto.response.ErrorResponse;
import com.intoglobe.clinicas.security.TenantAccessGuard;
import com.intoglobe.clinicas.service.RetencionService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Punto de entrada HTTP de la retención del expediente: valida la forma y delega en
 * {@link RetencionService}. Solo reporta qué expedientes ya pasaron el piso de cinco años; no hay
 * ninguna ruta de borrado.
 */
@RestController
@RequestMapping("/api/v1/retencion")
@Tag(name = "v1 · expediente", description = "Qué expedientes ya pasaron el piso de retención de cinco años (R18), sin ninguna ruta de borrado.")
public class RetencionController {

    private final RetencionService retencionService;
    private final TenantAccessGuard tenantAccessGuard;

    public RetencionController(RetencionService retencionService, TenantAccessGuard tenantAccessGuard) {
        this.retencionService = retencionService;
        this.tenantAccessGuard = tenantAccessGuard;
    }

    @GetMapping("/candidatos-a-purga")
    @Operation(summary = "Listar los expedientes que ya pasaron el piso de retención",
            description = "Devuelve los pacientes de la organización cuyo expediente no tiene actividad (alta ni cierre de ninguna nota) en los últimos cinco años. No borra nada: es un reporte para que una persona decida.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Candidatos a purga, posiblemente vacío",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = CandidatoAPurgaResponse.class)))),
            @ApiResponse(responseCode = "403", description = "Rol distinto de ADMIN",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<List<CandidatoAPurgaResponse>> candidatosAPurga() {
        return ResponseEntity.ok(retencionService.candidatosAPurga(tenantAccessGuard.usuarioActual()));
    }
}
