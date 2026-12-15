package com.intoglobe.clinicas.controller;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.intoglobe.clinicas.dto.request.CorreccionNotaRequest;
import com.intoglobe.clinicas.dto.request.NotaConsultaRequest;
import com.intoglobe.clinicas.dto.response.ErrorResponse;
import com.intoglobe.clinicas.dto.response.NotaConsultaResponse;
import com.intoglobe.clinicas.security.TenantAccessGuard;
import com.intoglobe.clinicas.service.NotaConsultaService;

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
 * Punto de entrada HTTP del expediente: valida la forma y delega en {@link NotaConsultaService}. Ningún error
 * se construye aquí —los traduce {@code GlobalExceptionHandler}— y ninguna entidad se nombra.
 *
 * <p>La colección cuelga de la cita, que es el ancla clínica, y el ítem es plano. El paciente aparece solo
 * como punto de lectura de su expediente, y el cierre y la corrección son verbos propios porque el primero
 * sella el registro y el segundo crea una fila nueva enlazada al original.</p>
 *
 * <p><strong>Aquí no se decide autorización</strong>: los roles los concede {@code SecurityConfig} y el
 * service acota cada recurso a la organización del token y comprueba la propiedad de la cita —o de la cita
 * de la original, cuando el id es el de una corrección—.</p>
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "v1 · expediente", description = "Nota de consulta por cita: alta, consulta, lectura del expediente de un paciente, edición del borrador, cierre y correcciones.")
public class NotaConsultaController {

    private static final String RUTA_PLANA_DE_LA_NOTA = "/api/v1/notas/";

    private final NotaConsultaService notaConsultaService;
    private final TenantAccessGuard tenantAccessGuard;

    public NotaConsultaController(NotaConsultaService notaConsultaService,
            TenantAccessGuard tenantAccessGuard) {
        this.notaConsultaService = notaConsultaService;
        this.tenantAccessGuard = tenantAccessGuard;
    }

    /**
     * La nota nace en borrador y ocupa el único hueco de su cita: el autor sale del token y la cita del
     * path. La {@code Location} es relativa para seguir siendo correcta detrás de un proxy.
     */
    @PostMapping("/citas/{citaId}/notas")
    @Operation(summary = "Escribir la nota de una cita",
            description = "Crea la nota de consulta de una cita ya atendida. La nota nace en borrador, sin fecha de cierre, y su autor es la cuenta del token. Cada cita admite una sola nota original: la segunda responde 409 y lo que se enmienda se agrega como corrección de esa nota.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Nota creada",
                    content = @Content(schema = @Schema(implementation = NotaConsultaResponse.class))),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido, JSON mal formado, contenido/diagnóstico/tratamiento en blanco, o código CIE-10 inexistente en el catálogo",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Rol distinto de MEDICO, cuenta de médico sin médico asociado, o cita de otro médico de la misma organización",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Cita inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "La cita no está atendida, o ya tiene su nota original",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<NotaConsultaResponse> crear(
            @Parameter(description = "Identificador UUID de la cita atendida.", example = "4a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d")
            @PathVariable UUID citaId,
            @Valid @RequestBody NotaConsultaRequest request) {
        var creada = notaConsultaService.crear(citaId, tenantAccessGuard.usuarioActual(), request);
        return ResponseEntity.created(URI.create(RUTA_PLANA_DE_LA_NOTA + creada.id())).body(creada);
    }

    /** Se lee anidada en la cita, como los bloques de {@code /medicos/{id}/horarios}. */
    @GetMapping("/citas/{citaId}/notas")
    @Operation(summary = "Listar las notas de una cita",
            description = "Devuelve la nota de la cita y sus correcciones, ordenadas por fecha de creación. La corrección no repite la cita: entra por su original y conserva el vínculo en el campo correccionDe.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Notas de la cita, con sus correcciones",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = NotaConsultaResponse.class)))),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Rol sin acceso al expediente",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Cita inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<List<NotaConsultaResponse>> listarPorCita(
            @Parameter(description = "Identificador UUID de la cita.", example = "4a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d")
            @PathVariable UUID citaId) {
        return ResponseEntity.ok(
                notaConsultaService.listarPorCita(citaId, tenantAccessGuard.usuarioActual()));
    }

    /** Un id de otra organización responde 404 igual que uno inexistente. */
    @GetMapping("/notas/{id}")
    @Operation(summary = "Buscar nota por id",
            description = "Devuelve una nota existente a partir de su identificador UUID, sea original o corrección.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Nota encontrada",
                    content = @Content(schema = @Schema(implementation = NotaConsultaResponse.class))),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Rol sin acceso al expediente",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Nota inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<NotaConsultaResponse> buscarPorId(
            @Parameter(description = "Identificador UUID de la nota.", example = "2b4d6f80-1a3c-4e59-9f21-7c8b5a4d3e2f")
            @PathVariable UUID id) {
        return ResponseEntity.ok(notaConsultaService.buscarPorId(id, tenantAccessGuard.usuarioActual()));
    }

    /** El paciente es punto de lectura: su expediente se arma con el join a la cita y, en una corrección, con un salto más. */
    @GetMapping("/pacientes/{pacienteId}/notas")
    @Operation(summary = "Leer el expediente de un paciente",
            description = "Devuelve las notas de todas las citas atendidas de un paciente, incluidas sus correcciones, cuya fecha de creación cae en el rango semiabierto [desde, hasta). El rango es obligatorio y desde debe ser estrictamente anterior a hasta.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Notas del paciente en el rango pedido",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = NotaConsultaResponse.class)))),
            @ApiResponse(responseCode = "400", description = "Identificador o fecha con formato inválido, parámetro ausente, o rango invertido o vacío",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Rol sin acceso al expediente",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Paciente inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<List<NotaConsultaResponse>> listarPorPaciente(
            @Parameter(description = "Identificador UUID del paciente dueño del expediente.", example = "0c9f8a1b-2d3e-4f56-8a9b-1c2d3e4f5a6b")
            @PathVariable UUID pacienteId,
            @Parameter(description = "Inicio del rango, incluido, en ISO-8601 con desplazamiento explícito.", example = "2026-12-01T00:00:00-06:00", required = true)
            @RequestParam(required = false) OffsetDateTime desde,
            @Parameter(description = "Fin del rango, excluido, en ISO-8601 con desplazamiento explícito.", example = "2027-01-01T00:00:00-06:00", required = true)
            @RequestParam(required = false) OffsetDateTime hasta) {
        return ResponseEntity.ok(notaConsultaService.listarPorPaciente(pacienteId,
                tenantAccessGuard.usuarioActual(), desde, hasta));
    }

    /** Esta vía no cierra: cerrar sella el registro y tiene su propio verbo, y una cerrada responde 409 aquí. */
    @PutMapping("/notas/{id}")
    @Operation(summary = "Editar el borrador de una nota",
            description = "Reescribe el contenido de una nota mientras es un borrador. No toca la cita, ni el autor, ni la fecha de cierre. Una nota cerrada ya es registro clínico y la edición responde 409: su enmienda se agrega como corrección.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Borrador actualizado",
                    content = @Content(schema = @Schema(implementation = NotaConsultaResponse.class))),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido, JSON mal formado, contenido/diagnóstico/tratamiento en blanco, o código CIE-10 inexistente en el catálogo",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Rol distinto de MEDICO, cuenta de médico sin médico asociado, o nota de la cita de otro médico de la misma organización",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Nota inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "La nota está cerrada y su contenido no se reescribe",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<NotaConsultaResponse> actualizar(
            @Parameter(description = "Identificador UUID de la nota a editar.", example = "2b4d6f80-1a3c-4e59-9f21-7c8b5a4d3e2f")
            @PathVariable UUID id,
            @Valid @RequestBody NotaConsultaRequest request) {
        return ResponseEntity.ok(
                notaConsultaService.actualizar(id, tenantAccessGuard.usuarioActual(), request));
    }

    /** Cerrar dos veces responde 200 con el mismo estado: la marca de la primera vez no se mueve. */
    @PostMapping("/notas/{id}/cerrar")
    @Operation(summary = "Cerrar una nota de consulta",
            description = "Sella la nota con la fecha del servidor y la vuelve inmutable. Cerrar una nota ya cerrada es idempotente: devuelve 200 con la fecha de cierre que ya tenía, sin moverla.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Nota cerrada, o ya cerrada con la misma marca",
                    content = @Content(schema = @Schema(implementation = NotaConsultaResponse.class))),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Rol distinto de MEDICO, cuenta de médico sin médico asociado, o nota de la cita de otro médico de la misma organización",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Nota inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<NotaConsultaResponse> cerrar(
            @Parameter(description = "Identificador UUID de la nota a cerrar.", example = "2b4d6f80-1a3c-4e59-9f21-7c8b5a4d3e2f")
            @PathVariable UUID id) {
        return ResponseEntity.ok(notaConsultaService.cerrar(id, tenantAccessGuard.usuarioActual()));
    }

    /**
     * No mueve el original: crea otro enlazado y deja el primero como registro de lo que se escribió. La
     * firma cualquier médico de la cita, aunque no sea el autor del original.
     */
    @PostMapping("/notas/{id}/correcciones")
    @Operation(summary = "Corregir una nota cerrada",
            description = "Agrega una corrección a una nota cerrada como registro nuevo enlazado a ella, sin reescribir el original. La corrección nace en borrador, con su propio cierre, y la firma la cuenta del token aunque no sea la autora del original. Corregir un borrador responde 409: el borrador se edita.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Corrección creada; se devuelve la nota nueva",
                    content = @Content(schema = @Schema(implementation = NotaConsultaResponse.class))),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido, JSON mal formado o contenido en blanco",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Rol distinto de MEDICO, cuenta de médico sin médico asociado, o nota de la cita de otro médico de la misma organización",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Nota original inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "La nota original es un borrador o ya es una corrección",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<NotaConsultaResponse> corregir(
            @Parameter(description = "Identificador UUID de la nota original que se corrige.", example = "2b4d6f80-1a3c-4e59-9f21-7c8b5a4d3e2f")
            @PathVariable UUID id,
            @Valid @RequestBody CorreccionNotaRequest request) {
        var correccion = notaConsultaService.corregir(id, tenantAccessGuard.usuarioActual(), request);
        return ResponseEntity.created(URI.create(RUTA_PLANA_DE_LA_NOTA + correccion.id()))
                .body(correccion);
    }
}
