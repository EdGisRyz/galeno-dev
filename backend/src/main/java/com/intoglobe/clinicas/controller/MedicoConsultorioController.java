package com.intoglobe.clinicas.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.intoglobe.clinicas.dto.request.AsignacionConsultorioRequest;
import com.intoglobe.clinicas.dto.response.ConsultorioResponse;
import com.intoglobe.clinicas.dto.response.ErrorResponse;
import com.intoglobe.clinicas.security.TenantAccessGuard;
import com.intoglobe.clinicas.service.MedicoConsultorioService;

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
 * Punto de entrada HTTP de la asignación de consultorios a un médico.
 *
 * <p>Solo valida la forma del request y delega en {@link MedicoConsultorioService}: los {@code 404} del
 * médico y del consultorio, el {@code 403} de propiedad y los dos {@code 409} de las reglas de conflicto
 * dependen del estado de la base y se comprueban allí. La ruta es una colección anidada al médico, porque
 * el dueño inmediato del conjunto es el médico y no la organización: por eso no hay
 * {@code organizacionId} que validar contra el claim y el cruce de tenant responde {@code 404}.</p>
 *
 * <p>Las dos escrituras responden {@code 204} sin cuerpo y son <strong>idempotentes</strong>. No se
 * devuelve la representación de la asignación porque el recurso que el cliente ve es la propia lista de
 * consultorios del médico.</p>
 *
 * <p><strong>Tenant y rol (ADR-013).</strong> Las dos escrituras son de {@code ADMIN}, la lectura la
 * comparten los tres roles de personal y {@code PACIENTE} queda cerrado por el fallback
 * deny-by-default. Aquí solo se toma el principal ya autenticado con
 * {@link TenantAccessGuard#usuarioActual()}, para que el {@code tenantId}, el {@code role} y el
 * {@code medicoId} salgan del token y nunca del path.</p>
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "v1 · medicos · consultorios",
        description = "Asignación de consultorios a un médico: listado, alta idempotente y baja idempotente.")
public class MedicoConsultorioController {

    private final MedicoConsultorioService medicoConsultorioService;
    private final TenantAccessGuard tenantAccessGuard;

    public MedicoConsultorioController(MedicoConsultorioService medicoConsultorioService,
            TenantAccessGuard tenantAccessGuard) {
        this.medicoConsultorioService = medicoConsultorioService;
        this.tenantAccessGuard = tenantAccessGuard;
    }

    /**
     * Lista los consultorios asignados al médico indicado, ordenados por nombre del consultorio.
     *
     * <p>La existencia del padre es parte del contrato de la ruta anidada: un médico inexistente responde
     * {@code 404} en vez de un {@code 200 []} que ocultaría el error del cliente. Esa comprobación y la
     * regla de propiedad viven en el service.</p>
     *
     * @param medicoId médico cuyos consultorios se listan
     * @return 200 con el arreglo de consultorios asignados a ese médico
     */
    @GetMapping("/medicos/{medicoId}/consultorios")
    @Operation(summary = "Listar los consultorios asignados a un médico",
            description = "Devuelve los consultorios asignados al médico indicado, ordenados alfabéticamente por nombre del consultorio.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Listado de consultorios asignados al médico",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = ConsultorioResponse.class)))),
            @ApiResponse(responseCode = "400", description = "Identificador del médico con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "El token es de un médico y los consultorios consultados no son los suyos",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Médico inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<List<ConsultorioResponse>> listar(
            @Parameter(description = "Identificador UUID del médico cuyos consultorios se listan.", example = "b1a2c3d4-5e6f-4a7b-8c9d-0e1f2a3b4c5d")
            @PathVariable UUID medicoId) {
        return ResponseEntity.ok(
                medicoConsultorioService.listar(tenantAccessGuard.usuarioActual(), medicoId));
    }

    /**
     * Asigna un consultorio al médico indicado. Es idempotente y no devuelve cuerpo.
     *
     * <p>El médico viaja en el path y el consultorio en el cuerpo: el primero es el dueño del conjunto y
     * no puede cambiar; el segundo es el elemento que se agrega. Un consultorio inexistente o de otra
     * organización responde {@code 404} —nunca {@code 403}, que confirmaría que existe en otra clínica—
     * antes de escribir nada.</p>
     *
     * @param medicoId médico al que se le asigna el consultorio
     * @param request  cuerpo validado con el consultorio a asignar
     * @return 204 sin cuerpo, también cuando el consultorio ya estaba asignado
     */
    @PostMapping("/medicos/{medicoId}/consultorios")
    @Operation(summary = "Asignar un consultorio a un médico",
            description = "Asigna el consultorio indicado en el cuerpo al médico de la ruta. La operación es idempotente y no devuelve cuerpo.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Consultorio asignado al médico, sin cuerpo",
                    content = @Content),
            @ApiResponse(responseCode = "400", description = "Datos inválidos, JSON mal formado o identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "El rol del token no administra la asignación de consultorios",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Médico o consultorio inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<Void> asignar(
            @Parameter(description = "Identificador UUID del médico al que se le asigna el consultorio.", example = "b1a2c3d4-5e6f-4a7b-8c9d-0e1f2a3b4c5d")
            @PathVariable UUID medicoId,
            @Valid @RequestBody AsignacionConsultorioRequest request) {
        medicoConsultorioService.asignar(tenantAccessGuard.usuarioActual(), medicoId,
                request.consultorioId());
        return ResponseEntity.noContent().build();
    }

    /**
     * Retira un consultorio de un médico. Es idempotente y no devuelve cuerpo.
     *
     * <p>Dos reglas pueden impedir la baja y el service las comprueba antes de borrar: el consultorio
     * principal del médico y uno que todavía tiene bloques de horario suyos. Las dos responden
     * {@code 409} con el motivo, no un error de integridad.</p>
     *
     * @param medicoId      médico al que se le retira el consultorio
     * @param consultorioId consultorio que se retira
     * @return 204 sin cuerpo, también cuando el consultorio no estaba asignado
     */
    @DeleteMapping("/medicos/{medicoId}/consultorios/{consultorioId}")
    @Operation(summary = "Retirar un consultorio de un médico",
            description = "Retira el consultorio indicado de la lista del médico. La operación es idempotente, no devuelve cuerpo y no permite retirar el consultorio principal ni uno con bloques de horario del médico.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Consultorio retirado del médico, sin cuerpo",
                    content = @Content),
            @ApiResponse(responseCode = "400", description = "Identificador con formato inválido",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "El rol del token no administra la asignación de consultorios",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Médico o consultorio inexistente en la organización del token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "El consultorio es el principal del médico o tiene bloques de horario del médico",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<Void> quitar(
            @Parameter(description = "Identificador UUID del médico al que se le retira el consultorio.", example = "b1a2c3d4-5e6f-4a7b-8c9d-0e1f2a3b4c5d")
            @PathVariable UUID medicoId,
            @Parameter(description = "Identificador UUID del consultorio a retirar.", example = "7d2e4c18-5b6a-4f3d-8e01-9a2b3c4d5e6f")
            @PathVariable UUID consultorioId) {
        medicoConsultorioService.quitar(tenantAccessGuard.usuarioActual(), medicoId, consultorioId);
        return ResponseEntity.noContent().build();
    }
}
