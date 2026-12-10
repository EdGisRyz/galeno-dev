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

import com.intoglobe.clinicas.dto.request.PacienteRequest;
import com.intoglobe.clinicas.dto.response.ErrorResponse;
import com.intoglobe.clinicas.dto.response.PacienteResponse;
import com.intoglobe.clinicas.integracion.audit.ActorDeLaPeticion;
import com.intoglobe.clinicas.paginacion.Pagina;
import com.intoglobe.clinicas.paginacion.PeticionDePagina;
import com.intoglobe.clinicas.security.TenantAccessGuard;
import com.intoglobe.clinicas.service.PacienteService;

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
 * Punto de entrada HTTP de pacientes: valida la forma con Bean Validation y delega en
 * {@link PacienteService}. Ningún error se construye aquí —los traduce
 * {@code GlobalExceptionHandler}—, así que los {@code 404} que decide el service se propagan. La
 * colección cuelga del dueño y el ítem es plano (ADR-005); el dueño no viaja en el cuerpo para que el
 * alta y la actualización compartan {@link PacienteRequest}. La {@code Location} del alta es relativa
 * para seguir siendo correcta detrás de un proxy.
 *
 * <p><strong>Tenant y rol (ADR-013, ADR-021).</strong> Aquí no se decide ninguna capa de
 * autorización: los roles los concede {@code SecurityConfig} —{@code ADMIN} y {@code RECEPCIONISTA}
 * escriben, {@code MEDICO} solo lee, {@code PACIENTE} está cerrado—, el path lo contrasta
 * {@link TenantAccessGuard#exigirMismoTenant(UUID, UUID)} y el paciente viaja en el {@code WHERE}.
 * Solo se construye el actor de la petición para la auditoría (ADR-014): el usuario sale del claim
 * {@code sub}, nunca del cuerpo ni del path, que el cliente controla.</p>
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "v1 · pacientes", description = "Alta, consulta, actualización, baja lógica y reactivación de pacientes.")
public class PacienteController {

    private final PacienteService pacienteService;
    private final TenantAccessGuard tenantAccessGuard;

    public PacienteController(PacienteService pacienteService, TenantAccessGuard tenantAccessGuard) {
        this.pacienteService = pacienteService;
        this.tenantAccessGuard = tenantAccessGuard;
    }

    /**
     * El orden de las comprobaciones es contractual y lo fija el service: {@code 403} si la organización
     * del path no es la del token, {@code 404} si no existe, {@code 409} si la CURP ya está ocupada.
     *
     * @param organizacionId organización dueña tomada del path
     * @param request        datos de entrada validados
     * @return 201 con el paciente creado y la cabecera {@code Location} hacia su recurso
     */
    @PostMapping("/organizaciones/{organizacionId}/pacientes")
    @Operation(summary = "Crear paciente",
            description = "Registra un paciente dentro de la organización indicada en la ruta y devuelve su representación junto con la cabecera Location apuntando a la ruta plana del recurso creado.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Paciente creado",
                    content = @Content(schema = @Schema(implementation = PacienteResponse.class))),
            @ApiResponse(responseCode = "400", description = "Datos inválidos, JSON mal formado o identificador de la organización con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Organización del path distinta de la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Organización inexistente",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<PacienteResponse> crear(
            @Parameter(description = "Identificador UUID de la organización dueña del paciente.", example = "3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90")
            @PathVariable UUID organizacionId,
            @Valid @RequestBody PacienteRequest request) {
        var creado = pacienteService.crear(organizacionId, actorDeLaPeticion(), request);
        return ResponseEntity.created(URI.create("/api/v1/pacientes/" + creado.id())).body(creado);
    }

    /**
     * El orden por omisión —nombre ascendente— es parte del contrato y evita que cada cliente reordene
     * por su cuenta; un id inexistente responde 404 en vez de un {@code 200 []}.
     *
     * <p><strong>Paginación aditiva (ADR-019).</strong> Sin {@code page}, {@code size} ni {@code sort}
     * el cuerpo es el arreglo de siempre. Con ellos el cuerpo <em>sigue siendo un arreglo</em> y cambia
     * solo la ventana; las cabeceras {@code X-Total-Count}, {@code X-Page}, {@code X-Page-Size} y
     * {@code X-Page-Count} viajan siempre. Un {@code sort} fuera de la lista blanca responde {@code 400}
     * antes de llegar aquí: el {@link PeticionDePagina} ya viene validado.</p>
     *
     * @param organizacionId   organización dueña de los pacientes
     * @param incluirInactivos {@code true} para incluir a los pacientes dados de baja
     * @param paginacion       ventana y orden validados; sin parámetros, la colección completa
     * @return 200 con el arreglo de pacientes y las cabeceras de paginación
     */
    @GetMapping("/organizaciones/{organizacionId}/pacientes")
    @Operation(summary = "Listar pacientes de una organización",
            description = "Devuelve los pacientes activos de la organización indicada, ordenados alfabéticamente "
                    + "por nombre. Acepta los parámetros opcionales page (desde 0), size (1..máximo configurado) y "
                    + "sort (repetible, con la forma campo o campo,asc|desc). El cuerpo es siempre un arreglo; el "
                    + "total de registros del filtro y la posición de la ventana viajan en las cabeceras X-Total-Count, "
                    + "X-Page, X-Page-Size y X-Page-Count.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Listado de pacientes activos",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = PacienteResponse.class)))),
            @ApiResponse(responseCode = "400", description = "Identificador de la organización, de la página, del tamaño o del orden con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Organización del path distinta de la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Organización inexistente",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<List<PacienteResponse>> listarPorOrganizacion(
            @Parameter(description = "Identificador UUID de la organización cuyos pacientes se listan.", example = "3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90")
            @PathVariable UUID organizacionId,
            @Parameter(description = "Incluye también los pacientes dados de baja, para poder reactivarlos.")
            @RequestParam(name = "incluirInactivos", defaultValue = "false") boolean incluirInactivos,
            @Parameter(hidden = true) PeticionDePagina paginacion) {
        Pagina<PacienteResponse> pagina = pacienteService.listarPorOrganizacion(organizacionId,
                actorDeLaPeticion(), incluirInactivos, paginacion);
        return ResponseEntity.ok()
                .headers(pagina.cabeceras())
                .body(pagina.contenido());
    }

    /**
     * Un paciente de otra organización responde {@code 404}, igual que un identificador inexistente: el
     * mensaje de error no confirma que el recurso exista. La organización viaja en el {@code WHERE}, así
     * que la fila ajena no se carga (ADR-021).
     *
     * @param id identificador del paciente
     * @return 200 con el paciente encontrado
     */
    @GetMapping("/pacientes/{id}")
    @Operation(summary = "Buscar paciente por id",
            description = "Devuelve un paciente existente a partir de su identificador UUID.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Paciente encontrado",
                    content = @Content(schema = @Schema(implementation = PacienteResponse.class))),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Paciente inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<PacienteResponse> buscarPorId(
            @Parameter(description = "Identificador UUID del paciente.", example = "0c9f8a1b-2d3e-4f56-8a9b-1c2d3e4f5a6b")
            @PathVariable UUID id) {
        return ResponseEntity.ok(pacienteService.buscarPorId(id, actorDeLaPeticion()));
    }

    /**
     * La organización nunca cambia porque el request no la contiene y el mapper no toca la asociación;
     * {@code id}, {@code activo} y {@code createdAt} tampoco, así que actualizar a un inactivo no lo
     * reactiva. Un {@code null} en los opcionales borra el valor anterior.
     *
     * @param id      identificador del paciente
     * @param request datos de entrada validados
     * @return 200 con el paciente actualizado
     */
    @PutMapping("/pacientes/{id}")
    @Operation(summary = "Actualizar paciente",
            description = "Reemplaza nombre, teléfono, fecha de nacimiento, sexo, correo y notas de un paciente existente. Ni la organización dueña, ni el estado lógico, ni la fecha de alta se modifican.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Paciente actualizado",
                    content = @Content(schema = @Schema(implementation = PacienteResponse.class))),
            @ApiResponse(responseCode = "400", description = "Datos inválidos, JSON mal formado o identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Paciente inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<PacienteResponse> actualizar(
            @Parameter(description = "Identificador UUID del paciente a actualizar.", example = "0c9f8a1b-2d3e-4f56-8a9b-1c2d3e4f5a6b")
            @PathVariable UUID id,
            @Valid @RequestBody PacienteRequest request) {
        return ResponseEntity.ok(
                pacienteService.actualizar(id, actorDeLaPeticion(), request));
    }

    /**
     * La baja es idempotente: repetirla sobre un paciente ya inactivo sigue devolviendo 204. No existe
     * borrado físico porque {@code cita.paciente_id} y {@code adjunto.paciente_id} son {@code NO ACTION}
     * en V1 —la base lo bloquearía— y, si no lo hiciera, se perdería el historial clínico.
     *
     * @param id identificador del paciente
     * @return 204 sin cuerpo
     */
    @DeleteMapping("/pacientes/{id}")
    @Operation(summary = "Desactivar paciente",
            description = "Aplica la baja lógica de un paciente existente. La operación es idempotente y no devuelve cuerpo.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Paciente dado de baja lógica, sin cuerpo",
                    content = @Content),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Paciente inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<Void> desactivar(
            @Parameter(description = "Identificador UUID del paciente a desactivar.", example = "0c9f8a1b-2d3e-4f56-8a9b-1c2d3e4f5a6b")
            @PathVariable UUID id) {
        pacienteService.desactivar(id, actorDeLaPeticion());
        return ResponseEntity.noContent().build();
    }

    /**
     * Reactivar es una operación propia y no un efecto de {@code PUT}: un paciente que vuelve debe seguir
     * siendo el mismo registro, porque crearlo otra vez partiría su historial entre dos identificadores.
     * Es idempotente y no duplica la fila.
     *
     * @param id identificador del paciente
     * @return 204 sin cuerpo
     */
    @PostMapping("/pacientes/{id}/activar")
    @Operation(summary = "Reactivar paciente",
            description = "Revierte la baja lógica de un paciente existente. La operación es idempotente y no devuelve cuerpo.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Paciente reactivado, sin cuerpo",
                    content = @Content),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Paciente inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<Void> activar(
            @Parameter(description = "Identificador UUID del paciente a reactivar.", example = "0c9f8a1b-2d3e-4f56-8a9b-1c2d3e4f5a6b")
            @PathVariable UUID id) {
        pacienteService.activar(id, actorDeLaPeticion());
        return ResponseEntity.noContent().build();
    }

    /**
     * Los dos valores salen del mismo principal en una sola lectura de
     * {@link TenantAccessGuard#usuarioActual()}: dos lecturas separadas podrían devolver estados
     * distintos del contexto. El usuario es el claim {@code sub}, no un dato del cuerpo ni del path.
     *
     * @return el actor de la petición autenticada
     * @throws org.springframework.security.access.AccessDeniedException si no hay principal, el mismo
     *         fallo cerrado que ya aplica el guardia
     */
    private ActorDeLaPeticion actorDeLaPeticion() {
        var usuario = tenantAccessGuard.usuarioActual();
        return new ActorDeLaPeticion(usuario.id(), usuario.tenantId());
    }
}
