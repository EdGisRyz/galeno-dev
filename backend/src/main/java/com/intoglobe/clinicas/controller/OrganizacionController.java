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
import org.springframework.web.bind.annotation.RestController;

import com.intoglobe.clinicas.dto.request.OrganizacionRequest;
import com.intoglobe.clinicas.dto.response.ErrorResponse;
import com.intoglobe.clinicas.dto.response.OrganizacionResponse;
import com.intoglobe.clinicas.security.TenantAccessGuard;
import com.intoglobe.clinicas.service.OrganizacionService;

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
 * Punto de entrada HTTP de organizaciones.
 *
 * <p>No contiene reglas de negocio: valida la forma del request y delega en {@link OrganizacionService}.
 * Los errores viajan siempre por {@code GlobalExceptionHandler}, y el {@code Location} del alta es
 * relativo para seguir siendo correcto detrás de un proxy reverso.</p>
 *
 * <p><strong>Tenant y rol (ADR-013):</strong> el rol lo exige la cadena de filtros —la colección y las
 * escrituras son de {@code ADMIN}; la lectura por id es compartida por los tres roles de personal— y el
 * tenant sale del claim. El {@code {id}} del path solo se acepta si coincide con el {@code tenantId} del
 * token: lo comprueba {@link TenantAccessGuard} en esta capa y lo vuelve a comprobar
 * {@link OrganizacionService} antes de tocar el repositorio, sin excepción de rol, porque no existe un rol
 * de plataforma (ADR-021). Al service viajan dos identificadores separados: el del path, que es una
 * afirmación del cliente, y el del claim, que es la referencia con la que se compara. El listado devuelve
 * únicamente la organización del token.</p>
 */
@RestController
@RequestMapping("/api/v1/organizaciones")
@Tag(name = "v1 · organizaciones", description = "Alta, consulta, actualización y baja lógica de organizaciones.")
public class OrganizacionController {

    private final OrganizacionService organizacionService;
    private final TenantAccessGuard tenantAccessGuard;

    public OrganizacionController(OrganizacionService organizacionService,
            TenantAccessGuard tenantAccessGuard) {
        this.organizacionService = organizacionService;
        this.tenantAccessGuard = tenantAccessGuard;
    }

    /**
     * Registra una organización nueva. Método conservado para una futura administración de plataforma:
     * hoy <strong>no es alcanzable por HTTP</strong>.
     *
     * <p><strong>El alta está bloqueada a propósito.</strong> Con el aislamiento por tenant aplicado, la
     * organización recién creada quedaría inalcanzable para quien la crea —el {@code Location} del
     * {@code 201} respondería {@code 403} a la lectura, al alta de hijos y a la baja— y dejaría una fila
     * activa huérfana. La regla vive en {@code SecurityConfig}, que documenta el bloqueo (ADR-013).</p>
     *
     * <p><strong>El onboarding no reabre esta celda:</strong> el alta de una clínica desde la landing se
     * resolvió con una ruta pública propia que crea la organización <em>y</em> su primer administrador en
     * una transacción. Reabrirla —aunque sea «solo para ADMIN»— vuelve a crear filas que nadie puede usar.</p>
     *
     * <p><strong>El {@code 400} ya no se documenta porque no es alcanzable:</strong> la cadena deniega
     * antes de deserializar y validar, y las reglas del DTO siguen cubiertas a través del {@code PUT}, que
     * lo recibe y sigue permitido.</p>
     *
     * @param request datos de entrada validados
     * @return 201 con la organización creada y la cabecera {@code Location} hacia su recurso
     */
    @PostMapping
    @Operation(summary = "Crear organización (bloqueada)",
            description = "El alta de organizaciones sueltas está bloqueada a propósito: responde 403 para todos los roles. El onboarding de una clínica usa POST /api/v1/onboarding/registro-clinica, que crea la organización y su administrador en una transacción. La regla y su justificación están en SecurityConfig.")
    @ApiResponses({
            @ApiResponse(responseCode = "403", description = "El alta de organizaciones sueltas está bloqueada para todos los roles; el onboarding usa /api/v1/onboarding/registro-clinica",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<OrganizacionResponse> crear(@Valid @RequestBody OrganizacionRequest request) {
        var creada = organizacionService.crear(request);
        return ResponseEntity.created(URI.create("/api/v1/organizaciones/" + creada.id())).body(creada);
    }

    /**
     * Consulta una organización existente de la propia organización del token.
     *
     * @param id identificador de la organización; debe ser el {@code tenantId} del token
     * @return 200 con la organización encontrada
     */
    @GetMapping("/{id}")
    @Operation(summary = "Buscar organización por id",
            description = "Devuelve la organización del propio tenant a partir de su identificador UUID. ADMIN, MEDICO y RECEPCIONISTA pueden leer la suya; un id de otro tenant responde 403.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Organización encontrada",
                    content = @Content(schema = @Schema(implementation = OrganizacionResponse.class))),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Organización inexistente",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<OrganizacionResponse> buscarPorId(
            @Parameter(description = "Identificador UUID de la organización.", example = "3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90")
            @PathVariable UUID id) {
        // El controller valida el path contra el claim y el service vuelve a comprobarlo antes
        // de tocar el repositorio: la garantía no depende de que un llamador use el controller.
        UUID tenantId = tenantAccessGuard.exigirTenantDeLaRuta(id);
        return ResponseEntity.ok(organizacionService.buscarPorId(id, tenantId));
    }

    /**
     * Lista las organizaciones activas visibles para el token.
     *
     * <p>No enumera la plataforma: devuelve exclusivamente la organización del token, en un arreglo de
     * cero o un elemento, para no romper el contrato de respuesta ni obligar al cliente a distinguir dos
     * formas.</p>
     *
     * @return 200 con el arreglo de organizaciones activas del token
     */
    @GetMapping
    @Operation(summary = "Listar organizaciones activas",
            description = "Devuelve la organización activa del token. El endpoint ya no enumera organizaciones de otros tenants.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Organización activa del token, en un arreglo de cero o un elemento",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = OrganizacionResponse.class))))
    })
    public ResponseEntity<List<OrganizacionResponse>> listarActivas() {
        return ResponseEntity.ok(organizacionService.listarActivas(tenantAccessGuard.tenantActual()));
    }

    /**
     * Reemplaza los campos editables de una organización.
     *
     * @param id      identificador de la organización; debe ser el {@code tenantId} del token
     * @param request datos de entrada validados
     * @return 200 con la organización actualizada
     */
    @PutMapping("/{id}")
    @Operation(summary = "Actualizar organización",
            description = "Reemplaza nombre, plan, suscripción y fin de prueba de una organización existente.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Organización actualizada",
                    content = @Content(schema = @Schema(implementation = OrganizacionResponse.class))),
            @ApiResponse(responseCode = "400", description = "Datos inválidos, JSON mal formado, enum, fecha o identificador inválidos",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Organización inexistente",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<OrganizacionResponse> actualizar(
            @Parameter(description = "Identificador UUID de la organización a actualizar.", example = "3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90")
            @PathVariable UUID id,
            @Valid @RequestBody OrganizacionRequest request) {
        return ResponseEntity.ok(
                organizacionService.actualizar(id, tenantAccessGuard.exigirTenantDeLaRuta(id), request));
    }

    /**
     * Aplica la baja lógica de una organización. Es idempotente: repetir la operación sobre una
     * organización ya inactiva sigue devolviendo 204.
     *
     * @param id identificador de la organización; debe ser el {@code tenantId} del token
     * @return 204 sin cuerpo
     */
    @DeleteMapping("/{id}")
    @Operation(summary = "Desactivar organización",
            description = "Aplica la baja lógica de una organización existente. La operación es idempotente y no devuelve cuerpo.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Organización dada de baja lógica, sin cuerpo",
                    content = @Content),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Organización inexistente",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<Void> desactivar(
            @Parameter(description = "Identificador UUID de la organización a desactivar.", example = "3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90")
            @PathVariable UUID id) {
        organizacionService.desactivar(id, tenantAccessGuard.exigirTenantDeLaRuta(id));
        return ResponseEntity.noContent().build();
    }
}
