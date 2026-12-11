package com.intoglobe.clinicas.controller;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.intoglobe.clinicas.dto.request.AltaDeCitaRequest;
import com.intoglobe.clinicas.dto.request.CambioDeEstadoDeCitaRequest;
import com.intoglobe.clinicas.dto.request.CancelacionDeCitaRequest;
import com.intoglobe.clinicas.dto.request.ReprogramacionDeCitaRequest;
import com.intoglobe.clinicas.dto.response.CitaResponse;
import com.intoglobe.clinicas.dto.response.ErrorResponse;
import com.intoglobe.clinicas.security.TenantAccessGuard;
import com.intoglobe.clinicas.service.CitaService;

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
 * Punto de entrada HTTP de las citas: valida la forma y delega en {@link CitaService}. Ningún error se
 * construye aquí —los traduce {@code GlobalExceptionHandler}— y ninguna entidad se nombra.
 *
 * <p>La colección cuelga del dueño inmediato —la organización en el alta, el médico en su agenda— y el
 * ítem es plano. Cancelar es un verbo propio porque exige un motivo y una fecha que pone el servidor.</p>
 *
 * <p><strong>Aquí no se decide autorización</strong>: los roles los concede {@code SecurityConfig}, el
 * {@code organizacionId} del path lo contrasta {@link TenantAccessGuard#exigirTenantDeLaRuta(UUID)} y el
 * service acota cada recurso y comprueba la propiedad de la agenda.</p>
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "v1 · citas", description = "Alta, consulta, agenda por médico, cambio de estado, cancelación y reprogramación de citas.")
public class CitaController {

    private final CitaService citaService;
    private final TenantAccessGuard tenantAccessGuard;

    public CitaController(CitaService citaService, TenantAccessGuard tenantAccessGuard) {
        this.citaService = citaService;
        this.tenantAccessGuard = tenantAccessGuard;
    }

    /**
     * Cuelga de la organización porque una cita toca paciente, médico y consultorio y ninguno es su dueño
     * único. La {@code Location} es relativa para seguir siendo correcta detrás de un proxy.
     */
    @PostMapping("/organizaciones/{organizacionId}/citas")
    @Operation(summary = "Agendar cita",
            description = "Agenda una cita en la organización indicada en la ruta. La duración se hereda del bloque de horario del médico que contiene la fecha, la cita nace sin confirmar y el estado no se puede enviar. Devuelve la cita creada y la cabecera Location con la ruta plana del recurso.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Cita agendada",
                    content = @Content(schema = @Schema(implementation = CitaResponse.class))),
            @ApiResponse(responseCode = "400", description = "Datos inválidos, JSON mal formado, identificador con formato inválido, fecha no futura, fecha fuera de todo bloque de horario del médico o solapamiento con otra cita viva",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Organización del path distinta de la del token, o un médico que agenda en la agenda de otro médico",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Organización, paciente, médico o consultorio inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Paciente, médico o consultorio dado de baja",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<CitaResponse> agendar(
            @Parameter(description = "Identificador UUID de la organización dueña de la cita.", example = "3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90")
            @PathVariable UUID organizacionId,
            @Valid @RequestBody AltaDeCitaRequest request) {
        tenantAccessGuard.exigirTenantDeLaRuta(organizacionId);
        var creada = citaService.crear(organizacionId, tenantAccessGuard.usuarioActual(),
                request.pacienteId(), request.medicoId(), request.consultorioId(),
                request.fechaHora(), request.motivo());
        return ResponseEntity.created(URI.create("/api/v1/citas/" + creada.id())).body(creada);
    }

    /**
     * Se lee anidada en su dueño, como los bloques de {@code /medicos/{id}/horarios}. El rango es
     * semiabierto: el extremo superior no entra, así que una cita no se cuenta en dos días seguidos.
     */
    @GetMapping("/medicos/{medicoId}/citas")
    @Operation(summary = "Listar la agenda de un médico",
            description = "Devuelve las citas del médico indicado cuya fecha de inicio cae en el rango semiabierto [desde, hasta), ordenadas por fecha de inicio. El rango es obligatorio y desde debe ser estrictamente anterior a hasta.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Agenda del médico en el rango pedido",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = CitaResponse.class)))),
            @ApiResponse(responseCode = "400", description = "Identificador o fecha con formato inválido, o rango de la agenda invertido o vacío",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Médico que pide la agenda de otro médico, o cuenta de médico sin médico asociado",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Médico inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<List<CitaResponse>> listarAgenda(
            @Parameter(description = "Identificador UUID del médico dueño de la agenda.", example = "b1a2c3d4-5e6f-4a7b-8c9d-0e1f2a3b4c5d")
            @PathVariable UUID medicoId,
            @Parameter(description = "Inicio del rango, incluido, en ISO-8601 con desplazamiento explícito.", example = "2026-12-15T00:00:00-06:00")
            @RequestParam OffsetDateTime desde,
            @Parameter(description = "Fin del rango, excluido, en ISO-8601 con desplazamiento explícito.", example = "2026-12-16T00:00:00-06:00")
            @RequestParam OffsetDateTime hasta) {
        return ResponseEntity.ok(citaService.listarPorMedicoYRango(medicoId,
                tenantAccessGuard.usuarioActual(), desde, hasta));
    }

    /** Un id de otra organización responde 404 igual que uno inexistente: el acotamiento viaja en el {@code WHERE}. */
    @GetMapping("/citas/{id}")
    @Operation(summary = "Buscar cita por id",
            description = "Devuelve una cita existente a partir de su identificador UUID.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Cita encontrada",
                    content = @Content(schema = @Schema(implementation = CitaResponse.class))),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Médico que pide una cita que no es de su agenda, o cuenta de médico sin médico asociado",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Cita inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<CitaResponse> buscarPorId(
            @Parameter(description = "Identificador UUID de la cita.", example = "4a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d")
            @PathVariable UUID id) {
        return ResponseEntity.ok(citaService.buscarPorId(id, tenantAccessGuard.usuarioActual()));
    }

    /** Esta vía no cancela: cancelar exige un motivo que el cambio de estado no transporta, y pedirlo aquí es 400. */
    @PatchMapping("/citas/{id}/estado")
    @Operation(summary = "Cambiar el estado de una cita",
            description = "Aplica una transición de estado a la cita. Solo se admiten las transiciones que parten del estado actual; los estados terminales no cambian. Cancelar no se hace por aquí: se responde 400 y la cancelación tiene su propia operación.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Estado actualizado",
                    content = @Content(schema = @Schema(implementation = CitaResponse.class))),
            @ApiResponse(responseCode = "400", description = "Datos inválidos, JSON mal formado, identificador con formato inválido o estado CANCELADA",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Médico que cambia el estado de una cita que no es de su agenda, o cuenta de médico sin médico asociado",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Cita inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Transición no admitida desde el estado actual, incluida cualquiera sobre una cita terminal",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<CitaResponse> cambiarEstado(
            @Parameter(description = "Identificador UUID de la cita.", example = "4a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d")
            @PathVariable UUID id,
            @Valid @RequestBody CambioDeEstadoDeCitaRequest request) {
        return ResponseEntity.ok(citaService.cambiarEstado(id, tenantAccessGuard.usuarioActual(),
                request.estado()));
    }

    /** La fila no se borra: la cancelación es un estado con motivo, fecha y categoría, y esa categoría sale del rol del token. */
    @PostMapping("/citas/{id}/cancelar")
    @Operation(summary = "Cancelar una cita",
            description = "Cancela una cita viva con un motivo obligatorio. La fecha de la cancelación la pone el servidor y la categoría de quien cancela se deriva del rol del token. La cita no se borra: conserva su motivo clínico y su historial.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Cita cancelada",
                    content = @Content(schema = @Schema(implementation = CitaResponse.class))),
            @ApiResponse(responseCode = "400", description = "Datos inválidos, JSON mal formado, identificador con formato inválido o motivo vacío",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Médico que cancela una cita que no es de su agenda, o cuenta de médico sin médico asociado",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Cita inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "La cita ya terminó su ciclo y no se cancela",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<CitaResponse> cancelar(
            @Parameter(description = "Identificador UUID de la cita a cancelar.", example = "4a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d")
            @PathVariable UUID id,
            @Valid @RequestBody CancelacionDeCitaRequest request) {
        return ResponseEntity.ok(citaService.cancelar(id, tenantAccessGuard.usuarioActual(),
                request.motivo()));
    }

    /**
     * No mueve la original: crea otra enlazada y deja la primera como registro de lo que ocurrió. Paciente y
     * médico se copian del origen; el cliente solo elige fecha y consultorio.
     */
    @PostMapping("/citas/{id}/reprogramar")
    @Operation(summary = "Reprogramar una cita",
            description = "Crea una cita nueva enlazada a la indicada y deja la original en estado REAGENDADA si seguía viva; si ya estaba atendida o no asistió, conserva su estado terminal. La cita nueva copia paciente, médico y motivo de la original y hereda la duración del bloque de horario de la fecha nueva. Devuelve la cita nueva y la cabecera Location con su ruta plana.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Cita reprogramada; se devuelve la cita nueva",
                    content = @Content(schema = @Schema(implementation = CitaResponse.class))),
            @ApiResponse(responseCode = "400", description = "Datos inválidos, JSON mal formado, identificador con formato inválido, fecha no futura, fecha fuera de todo bloque de horario del médico o solapamiento con otra cita viva",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Médico que reprograma una cita que no es de su agenda, o cuenta de médico sin médico asociado",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Cita original o consultorio inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "La cita original está cancelada o ya fue reagendada, o el paciente, el médico o el consultorio están dados de baja",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<CitaResponse> reprogramar(
            @Parameter(description = "Identificador UUID de la cita que se reemplaza.", example = "4a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d")
            @PathVariable UUID id,
            @Valid @RequestBody ReprogramacionDeCitaRequest request) {
        var nueva = citaService.reprogramar(id, tenantAccessGuard.usuarioActual(),
                request.fechaHora(), request.consultorioId());
        return ResponseEntity.created(URI.create("/api/v1/citas/" + nueva.id())).body(nueva);
    }
}
