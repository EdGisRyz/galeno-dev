package com.intoglobe.clinicas.controller;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.intoglobe.clinicas.dto.request.ConsultorioRequest;
import com.intoglobe.clinicas.dto.response.ConsultorioResponse;
import com.intoglobe.clinicas.dto.response.ErrorResponse;
import com.intoglobe.clinicas.security.TenantAccessGuard;
import com.intoglobe.clinicas.service.ConsultorioService;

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
 * Punto de entrada HTTP de consultorios.
 *
 * <p>No contiene reglas de negocio: valida la forma del request con Bean Validation y delega en
 * {@link ConsultorioService}. Los errores viajan siempre por {@code GlobalExceptionHandler}, para que
 * el contrato de error sea único. Las operaciones de colección cuelgan de la organización y las de
 * ítem son planas; el {@code Location} del alta apunta a la ruta plana y es relativo, para seguir siendo
 * correcto detrás de cualquier proxy reverso.</p>
 *
 * <p><strong>Tenant y rol (ADR-013):</strong> {@code ADMIN} escribe —crear, actualizar, desactivar y
 * reactivar— y las lecturas son de los tres roles de personal. El {@code organizacionId} del path solo
 * se acepta si coincide con el {@code tenantId} del token —{@link TenantAccessGuard} responde
 * {@code 403} en caso contrario, sin exención de {@code ADMIN}—; en las rutas planas el tenant también
 * sale del claim y un consultorio de otra organización responde {@code 404} para no revelar que
 * existe.</p>
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "v1 · consultorios", description = "Alta, consulta, actualización, baja lógica y reactivación de consultorios.")
public class ConsultorioController {

    private final ConsultorioService consultorioService;
    private final TenantAccessGuard tenantAccessGuard;

    public ConsultorioController(ConsultorioService consultorioService,
            TenantAccessGuard tenantAccessGuard) {
        this.consultorioService = consultorioService;
        this.tenantAccessGuard = tenantAccessGuard;
    }

    /**
     * Registra un consultorio dentro de la organización indicada en el path.
     *
     * <p>La organización no viaja en el cuerpo porque un consultorio no puede cambiar de dueño. El path
     * se valida contra el claim y, si coincide, el service resuelve el tenant contra la base.</p>
     *
     * @param organizacionId organización dueña tomada del path, validada contra el token
     * @param request        datos de entrada validados
     * @return 201 con el consultorio creado y la cabecera {@code Location} hacia su recurso
     */
    @PostMapping("/organizaciones/{organizacionId}/consultorios")
    @Operation(summary = "Crear consultorio",
            description = "Registra un consultorio dentro de la organización indicada en la ruta y devuelve su representación junto con la cabecera Location apuntando a la ruta plana del recurso creado.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Consultorio creado",
                    content = @Content(schema = @Schema(implementation = ConsultorioResponse.class))),
            @ApiResponse(responseCode = "400", description = "Datos inválidos, JSON mal formado o identificador de la organización con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Organización inexistente",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ConsultorioResponse> crear(
            @Parameter(description = "Identificador UUID de la organización dueña del consultorio.", example = "3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90")
            @PathVariable UUID organizacionId,
            @Valid @RequestBody ConsultorioRequest request) {
        var creado = consultorioService.crear(tenantAccessGuard.exigirTenantDeLaRuta(organizacionId), request);
        return ResponseEntity.created(URI.create("/api/v1/consultorios/" + creado.id())).body(creado);
    }

    /**
     * Lista los consultorios de una organización, ordenados por nombre.
     *
     * <p>La existencia del padre es parte del contrato de la ruta anidada: un id inexistente responde
     * 404 en vez de un {@code 200 []} que ocultaría el error del cliente, y esa comprobación vive en el
     * service. Por omisión lista solo los activos; {@code incluirInactivos} agrega los dados de baja
     * para que la pantalla ofrezca la reactivación en la misma fila.</p>
     *
     * @param organizacionId organización dueña de los consultorios, validada contra el token
     * @param incluirInactivos si se incluyen también los consultorios dados de baja
     * @return 200 con el arreglo de consultorios
     */
    @GetMapping("/organizaciones/{organizacionId}/consultorios")
    @Operation(summary = "Listar consultorios de una organización",
            description = "Devuelve los consultorios activos de la organización indicada, ordenados alfabéticamente por nombre. Con incluirInactivos=true devuelve también los dados de baja.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Listado de consultorios",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = ConsultorioResponse.class)))),
            @ApiResponse(responseCode = "400", description = "Identificador de la organización con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Organización inexistente",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<List<ConsultorioResponse>> listarPorOrganizacion(
            @Parameter(description = "Identificador UUID de la organización cuyos consultorios se listan.", example = "3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90")
            @PathVariable UUID organizacionId,
            @Parameter(description = "Incluye también los consultorios dados de baja, para poder reactivarlos.")
            @RequestParam(name = "incluirInactivos", defaultValue = "false") boolean incluirInactivos) {
        return ResponseEntity.ok(
                consultorioService.listarPorOrganizacion(
                        tenantAccessGuard.exigirTenantDeLaRuta(organizacionId), incluirInactivos));
    }

    /**
     * Consulta un consultorio existente de la propia organización del token.
     *
     * <p>Un consultorio de otra organización responde {@code 404}, igual que un identificador
     * inexistente: el mensaje de error no confirma que el recurso exista.</p>
     *
     * @param id identificador del consultorio
     * @return 200 con el consultorio encontrado
     */
    @GetMapping("/consultorios/{id}")
    @Operation(summary = "Buscar consultorio por id",
            description = "Devuelve un consultorio existente a partir de su identificador UUID.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Consultorio encontrado",
                    content = @Content(schema = @Schema(implementation = ConsultorioResponse.class))),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Consultorio inexistente",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ConsultorioResponse> buscarPorId(
            @Parameter(description = "Identificador UUID del consultorio.", example = "7d2e4c18-5b6a-4f3d-8e01-9a2b3c4d5e6f")
            @PathVariable UUID id) {
        return ResponseEntity.ok(consultorioService.buscarPorId(id, tenantAccessGuard.tenantActual()));
    }

    /**
     * Reemplaza los tres campos editables de un consultorio existente.
     *
     * <p>La organización no se toca: el request no la contiene y el mapper no la reasigna, porque mover
     * un consultorio dejaría huérfanos a sus médicos y citas.</p>
     *
     * @param id      identificador del consultorio
     * @param request datos de entrada validados
     * @return 200 con el consultorio actualizado
     */
    @PutMapping("/consultorios/{id}")
    @Operation(summary = "Actualizar consultorio",
            description = "Reemplaza nombre, dirección y teléfono de un consultorio existente. La organización dueña no puede modificarse.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Consultorio actualizado",
                    content = @Content(schema = @Schema(implementation = ConsultorioResponse.class))),
            @ApiResponse(responseCode = "400", description = "Datos inválidos, JSON mal formado o identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Consultorio inexistente",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ConsultorioResponse> actualizar(
            @Parameter(description = "Identificador UUID del consultorio a actualizar.", example = "7d2e4c18-5b6a-4f3d-8e01-9a2b3c4d5e6f")
            @PathVariable UUID id,
            @Valid @RequestBody ConsultorioRequest request) {
        return ResponseEntity.ok(
                consultorioService.actualizar(id, tenantAccessGuard.tenantActual(), request));
    }

    /**
     * Aplica la baja lógica de un consultorio. Es idempotente y no hay borrado físico, porque las
     * claves foráneas de médicos y citas lo impedirían.
     *
     * @param id identificador del consultorio
     * @return 204 sin cuerpo
     */
    @DeleteMapping("/consultorios/{id}")
    @Operation(summary = "Desactivar consultorio",
            description = "Aplica la baja lógica de un consultorio existente. La operación es idempotente y no devuelve cuerpo.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Consultorio dado de baja lógica, sin cuerpo",
                    content = @Content),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Consultorio inexistente",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<Void> desactivar(
            @Parameter(description = "Identificador UUID del consultorio a desactivar.", example = "7d2e4c18-5b6a-4f3d-8e01-9a2b3c4d5e6f")
            @PathVariable UUID id) {
        consultorioService.desactivar(id, tenantAccessGuard.tenantActual());
        return ResponseEntity.noContent().build();
    }

    /**
     * Reactiva un consultorio dado de baja lógica. Es idempotente: activar uno que ya está activo sigue
     * devolviendo 204 y no duplica la fila.
     *
     * <p>El caso típico es el consultorio dado de baja por una refacción: vuelve el mismo registro, con
     * sus médicos y su historial, en lugar de un alta nueva.</p>
     *
     * @param id identificador del consultorio
     * @return 204 sin cuerpo
     */
    @PostMapping("/consultorios/{id}/activar")
    @Operation(summary = "Reactivar consultorio",
            description = "Revierte la baja lógica de un consultorio existente. La operación es idempotente y no devuelve cuerpo.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Consultorio reactivado, sin cuerpo",
                    content = @Content),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Consultorio inexistente",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<Void> activar(
            @Parameter(description = "Identificador UUID del consultorio a reactivar.", example = "7d2e4c18-5b6a-4f3d-8e01-9a2b3c4d5e6f")
            @PathVariable UUID id) {
        consultorioService.activar(id, tenantAccessGuard.tenantActual());
        return ResponseEntity.noContent().build();
    }
}
