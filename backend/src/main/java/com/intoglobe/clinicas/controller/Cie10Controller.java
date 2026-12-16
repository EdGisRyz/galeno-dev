package com.intoglobe.clinicas.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.intoglobe.clinicas.dto.response.Cie10Response;
import com.intoglobe.clinicas.dto.response.ErrorResponse;
import com.intoglobe.clinicas.service.Cie10Service;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Punto de entrada HTTP del catálogo CIE-10. No hay servicio de escritura: lo siembra la migración y
 * ninguna ruta lo modifica. Sin organización en el path, porque el catálogo es el mismo para todas.
 */
@RestController
@RequestMapping("/api/v1/cie10")
@Tag(name = "v1 · expediente", description = "Catálogo CIE-10 para el autocompletado del diagnóstico.")
public class Cie10Controller {

    private final Cie10Service cie10Service;

    public Cie10Controller(Cie10Service cie10Service) {
        this.cie10Service = cie10Service;
    }

    @GetMapping("/buscar")
    @Operation(summary = "Buscar en el catálogo CIE-10",
            description = "Devuelve los códigos cuyo código o descripción contienen el término, ordenados por código.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Códigos que coinciden con el término, posiblemente vacío",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = Cie10Response.class)))),
            @ApiResponse(responseCode = "400", description = "Parámetro 'q' ausente",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Rol distinto de MEDICO",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<List<Cie10Response>> buscar(
            @Parameter(description = "Término a buscar en el código o la descripción.", example = "resfriado")
            @RequestParam String q) {
        return ResponseEntity.ok(cie10Service.buscar(q));
    }
}
