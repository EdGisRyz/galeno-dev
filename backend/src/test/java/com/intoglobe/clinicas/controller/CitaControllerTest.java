package com.intoglobe.clinicas.controller;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.intoglobe.clinicas.dto.response.CitaResponse;
import com.intoglobe.clinicas.exception.AgendaDeOtroMedicoException;
import com.intoglobe.clinicas.exception.OperacionDeCitaNoPermitidaParaElRolException;
import com.intoglobe.clinicas.exception.CancelacionPorCambioDeEstadoException;
import com.intoglobe.clinicas.exception.CitaAtendidaEnElFuturoException;
import com.intoglobe.clinicas.exception.CitaEnElPasadoException;
import com.intoglobe.clinicas.exception.RangoDeAgendaInvalidoException;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.exception.TransicionDeEstadoNoPermitidaException;
import com.intoglobe.clinicas.model.CanceladaPor;
import com.intoglobe.clinicas.model.EstadoCita;
import com.intoglobe.clinicas.security.AuthenticatedUser;
import com.intoglobe.clinicas.security.ClaveRsaDePrueba;
import com.intoglobe.clinicas.security.SecurityConfig;
import com.intoglobe.clinicas.security.SecurityErrorResponder;
import com.intoglobe.clinicas.service.CitaService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pruebas MVC del contrato HTTP de {@link CitaController}.
 *
 * <p>Rebanada web pura: no hay base de datos y el service se simula con {@code @MockitoBean}. Se importa
 * {@link SecurityConfig} para ejercer la cadena de filtros real, como los tests MVC de los módulos
 * anteriores: cada petición se autentica con un token Bearer RS256 firmado con el par que
 * {@link ClaveRsaDePrueba} genera en memoria. No hay post-procesadores de seguridad, ni
 * {@code addFilters=false}, ni usuarios simulados, así que el filtro JWT, las seis celdas de citas, el
 * entry point y el traductor de errores siguen siendo los de producción.</p>
 *
 * <p>Los códigos de negocio —{@code 404} de aislamiento, {@code 400} del rango de la agenda, {@code 409}
 * de una transición— los produce {@code CitaService} y aquí se fija que el controller los propaga y que
 * {@code GlobalExceptionHandler} los publica con el cuerpo {@code ErrorResponse}. El rango invertido y la
 * matriz de transiciones se prueban con la base y el service en sus propias capas; aquí se fija la mitad
 * que le toca al controller. Los {@code 400} de validación, de formato de fecha, de UUID y de JSON mal
 * formado ocurren antes de llegar al service, así que ahí se verifica que no fue invocado.</p>
 *
 * <p>El actor se captura y se afirma por valor —usuario del claim {@code sub}, tenant y rol— en lugar de
 * usar un comodín de la clase: un comodín aceptaría cualquier usuario o cualquier rol y dejaría pasar el
 * error que estas pruebas existen para atajar, porque de ese rol sale la categoría con la que se firma la
 * cancelación.</p>
 */
@WebMvcTest(CitaController.class)
@ActiveProfiles("test")
@Import(SecurityConfig.class)
class CitaControllerTest {

    private static final UUID TENANT_ID = UUID.fromString("3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90");
    private static final UUID OTRA_ORGANIZACION_ID = UUID.fromString("7d2b1a9c-3e4f-4b6a-8c0d-1f2e3a4b5c6d");
    private static final UUID CITA_ID = UUID.fromString("4a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d");
    private static final UUID CITA_NUEVA_ID = UUID.fromString("5b2c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e");
    private static final UUID PACIENTE_ID = UUID.fromString("0c9f8a1b-2d3e-4f56-8a9b-1c2d3e4f5a6b");
    private static final UUID MEDICO_ID = UUID.fromString("b1a2c3d4-5e6f-4a7b-8c9d-0e1f2a3b4c5d");
    private static final UUID CONSULTORIO_ID = UUID.fromString("e1a2b3d4-5e6f-4a7b-8c9d-0e1f2a3b4c5d");

    private static final String DESDE = "2026-12-15T00:00:00-06:00";
    private static final String HASTA = "2026-12-16T00:00:00-06:00";

    /** Instante del alta: futuro respecto del reloj, con desplazamiento explícito. */
    private static final String FECHA_HORA = "2030-12-15T10:30:00-06:00";

    private static final String MOTIVO = "Revisión de control";
    private static final String MOTIVO_CANCELACION = "La paciente reprogramó por viaje";

    private static final String MENSAJE_CUERPO_MAL_FORMADO =
            "El cuerpo de la petición no es válido o está mal formado";
    private static final String MENSAJE_MOTIVO_VACIO = "El campo motivo no puede estar vacío";
    private static final String MENSAJE_ID_INVALIDO = "El parámetro 'id' tiene un formato inválido";
    private static final String MENSAJE_MEDICO_ID_INVALIDO =
            "El parámetro 'medicoId' tiene un formato inválido";
    private static final String MENSAJE_DESDE_INVALIDO =
            "El parámetro 'desde' tiene un formato inválido";
    private static final String MENSAJE_DESDE_AUSENTE = "El parámetro 'desde' es obligatorio";
    private static final String MENSAJE_HASTA_AUSENTE = "El parámetro 'hasta' es obligatorio";
    private static final String MENSAJE_AGENDA_AJENA =
            "Un médico solo puede operar sobre las citas de su propia agenda";

    private static final String CUERPO_ALTA = """
            {"pacienteId":"%s","medicoId":"%s","consultorioId":"%s","fechaHora":"%s","motivo":"%s"}
            """.formatted(PACIENTE_ID, MEDICO_ID, CONSULTORIO_ID, FECHA_HORA, MOTIVO);

    private static final String CUERPO_CANCELACION = """
            {"motivo":"%s"}
            """.formatted(MOTIVO_CANCELACION);

    private static final String CUERPO_REPROGRAMACION = """
            {"fechaHora":"2030-12-20T11:00:00-06:00","consultorioId":"%s"}
            """.formatted(CONSULTORIO_ID);

    private static final String TOKEN = ClaveRsaDePrueba.tokenPara("ADMIN", TENANT_ID);
    private static final String TOKEN_MEDICO = ClaveRsaDePrueba.tokenPara("MEDICO", TENANT_ID);
    private static final String TOKEN_RECEPCIONISTA =
            ClaveRsaDePrueba.tokenPara("RECEPCIONISTA", TENANT_ID);
    private static final String TOKEN_PACIENTE = ClaveRsaDePrueba.tokenPara("PACIENTE", TENANT_ID);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CitaService citaService;

    // ------------------------------------------------------------------
    // Contrato de éxito
    // ------------------------------------------------------------------

    @Test
    @DisplayName("POST del alta devuelve 201, Location a la ruta plana y el cuerpo de la cita creada")
    void agendar_shouldReturn201WithLocationAndBody() throws Exception {
        when(citaService.crear(eq(TENANT_ID), any(AuthenticatedUser.class), eq(PACIENTE_ID),
                eq(MEDICO_ID), eq(CONSULTORIO_ID), any(OffsetDateTime.class), eq(MOTIVO)))
                .thenReturn(respuesta(CITA_ID, EstadoCita.SIN_CONFIRMAR));

        perform(post("/api/v1/organizaciones/{organizacionId}/citas", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ALTA))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/citas/" + CITA_ID))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(CITA_ID.toString()))
                .andExpect(jsonPath("$.organizacionId").value(TENANT_ID.toString()))
                .andExpect(jsonPath("$.pacienteId").value(PACIENTE_ID.toString()))
                .andExpect(jsonPath("$.medicoId").value(MEDICO_ID.toString()))
                .andExpect(jsonPath("$.consultorioId").value(CONSULTORIO_ID.toString()))
                .andExpect(jsonPath("$.duracionMin").value(30))
                .andExpect(jsonPath("$.estado").value("SIN_CONFIRMAR"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty());

        var actor = ArgumentCaptor.forClass(AuthenticatedUser.class);
        verify(citaService).crear(eq(TENANT_ID), actor.capture(), eq(PACIENTE_ID), eq(MEDICO_ID),
                eq(CONSULTORIO_ID), any(OffsetDateTime.class), eq(MOTIVO));
        afirmarActor(actor.getValue(), "ADMIN", TENANT_ID);
    }

    @Test
    @DisplayName("GET de la agenda devuelve 200 con el arreglo y entrega el rango al service")
    void listarAgenda_shouldReturn200WithTheArrayAndPassTheRange() throws Exception {
        var desde = OffsetDateTime.parse(DESDE);
        var hasta = OffsetDateTime.parse(HASTA);
        when(citaService.listarPorMedicoYRango(eq(MEDICO_ID), any(AuthenticatedUser.class), eq(desde),
                eq(hasta))).thenReturn(List.of(respuesta(CITA_ID, EstadoCita.CONFIRMADA),
                        respuesta(CITA_NUEVA_ID, EstadoCita.NO_ASISTIO)));

        perform(get("/api/v1/medicos/{medicoId}/citas", MEDICO_ID)
                        .param("desde", DESDE)
                        .param("hasta", HASTA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(CITA_ID.toString()))
                .andExpect(jsonPath("$[1].estado").value("NO_ASISTIO"));

        var actor = ArgumentCaptor.forClass(AuthenticatedUser.class);
        verify(citaService).listarPorMedicoYRango(eq(MEDICO_ID), actor.capture(), eq(desde), eq(hasta));
        afirmarActor(actor.getValue(), "ADMIN", TENANT_ID);
    }

    @Test
    @DisplayName("GET por id devuelve 200 con la cita encontrada")
    void buscarPorId_shouldReturn200WithBody() throws Exception {
        when(citaService.buscarPorId(eq(CITA_ID), any(AuthenticatedUser.class)))
                .thenReturn(respuesta(CITA_ID, EstadoCita.CONFIRMADA));

        perform(get("/api/v1/citas/{id}", CITA_ID))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(CITA_ID.toString()))
                .andExpect(jsonPath("$.fechaHora").value(FECHA_HORA))
                .andExpect(jsonPath("$.motivo").value(MOTIVO))
                .andExpect(jsonPath("$.estado").value("CONFIRMADA"))
                .andExpect(jsonPath("$.createdAt").exists());
    }

    @Test
    @DisplayName("PATCH del estado devuelve 200 con la cita en su estado nuevo")
    void cambiarEstado_shouldReturn200() throws Exception {
        when(citaService.cambiarEstado(eq(CITA_ID), any(AuthenticatedUser.class),
                eq(EstadoCita.ATENDIDA))).thenReturn(respuesta(CITA_ID, EstadoCita.ATENDIDA));

        perform(patch("/api/v1/citas/{id}/estado", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estado\":\"ATENDIDA\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(CITA_ID.toString()))
                .andExpect(jsonPath("$.estado").value("ATENDIDA"));
    }

    @Test
    @DisplayName("POST de la cancelación devuelve 200 con el motivo, la fecha y la categoría del papel que canceló")
    void cancelar_shouldReturn200WithTheCancelationColumns() throws Exception {
        when(citaService.cancelar(eq(CITA_ID), any(AuthenticatedUser.class), eq(MOTIVO_CANCELACION)))
                .thenReturn(cancelada(CITA_ID));

        perform(post("/api/v1/citas/{id}/cancelar", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_CANCELACION))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CANCELADA"))
                .andExpect(jsonPath("$.motivoCancelacion").value(MOTIVO_CANCELACION))
                .andExpect(jsonPath("$.canceladaPor").value("ADMIN"))
                .andExpect(jsonPath("$.canceladaEn").exists())
                .andExpect(jsonPath("$.motivo").value(MOTIVO));
    }

    @Test
    @DisplayName("POST de la reprogramación devuelve 201 con la Location de la cita nueva")
    void reprogramar_shouldReturn201WithTheNewLocation() throws Exception {
        when(citaService.reprogramar(eq(CITA_ID), any(AuthenticatedUser.class),
                any(OffsetDateTime.class), eq(CONSULTORIO_ID))).thenReturn(reprogramada(CITA_NUEVA_ID));

        perform(post("/api/v1/citas/{id}/reprogramar", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_REPROGRAMACION))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/citas/" + CITA_NUEVA_ID))
                .andExpect(jsonPath("$.id").value(CITA_NUEVA_ID.toString()))
                .andExpect(jsonPath("$.citaOrigenId").value(CITA_ID.toString()))
                .andExpect(jsonPath("$.createdAt").isNotEmpty());
    }

    // ------------------------------------------------------------------
    // Errores de negocio traducidos al ErrorResponse de la casa
    // ------------------------------------------------------------------

    @Test
    @DisplayName("GET de la agenda responde 400 cuando desde no es anterior a hasta")
    void listarAgenda_shouldReturn400_whenTheRangeDoesNotAdvance() throws Exception {
        var desde = OffsetDateTime.parse(HASTA);
        var hasta = OffsetDateTime.parse(DESDE);
        when(citaService.listarPorMedicoYRango(eq(MEDICO_ID), any(AuthenticatedUser.class), eq(desde),
                eq(hasta))).thenThrow(RangoDeAgendaInvalidoException.porRangoInvertido(desde, hasta));

        perform(get("/api/v1/medicos/{medicoId}/citas", MEDICO_ID)
                        .param("desde", HASTA)
                        .param("hasta", DESDE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.mensaje").value(
                        org.hamcrest.Matchers.containsString("'desde' (" + desde + ")")))
                .andExpect(jsonPath("$.ruta").value("/api/v1/medicos/" + MEDICO_ID + "/citas"));
    }

    @Test
    @DisplayName("GET de la agenda responde 404 cuando el médico no existe en el tenant")
    void listarAgenda_shouldReturn404_whenTheMedicoDoesNotExist() throws Exception {
        when(citaService.listarPorMedicoYRango(eq(MEDICO_ID), any(AuthenticatedUser.class),
                any(OffsetDateTime.class), any(OffsetDateTime.class)))
                .thenThrow(new ResourceNotFoundException("Medico", MEDICO_ID));

        perform(get("/api/v1/medicos/{medicoId}/citas", MEDICO_ID)
                        .param("desde", DESDE)
                        .param("hasta", HASTA))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value(404))
                .andExpect(jsonPath("$.mensaje").value(
                        "No se encontró el recurso Medico con id: " + MEDICO_ID))
                .andExpect(jsonPath("$.ruta").value("/api/v1/medicos/" + MEDICO_ID + "/citas"));
    }

    @Test
    @DisplayName("GET por id responde 404 cuando la cita es de otra organización")
    void buscarPorId_shouldReturn404_whenTheCitaIsFromAnotherOrganization() throws Exception {
        when(citaService.buscarPorId(eq(CITA_ID), any(AuthenticatedUser.class)))
                .thenThrow(new ResourceNotFoundException("Cita", CITA_ID));

        perform(get("/api/v1/citas/{id}", CITA_ID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value(404))
                .andExpect(jsonPath("$.mensaje").value(
                        "No se encontró el recurso Cita con id: " + CITA_ID))
                .andExpect(jsonPath("$.ruta").value("/api/v1/citas/" + CITA_ID));
    }

    @Test
    @DisplayName("POST del alta responde 404 cuando el paciente no existe en el tenant")
    void agendar_shouldReturn404_whenThePacienteDoesNotExist() throws Exception {
        when(citaService.crear(eq(TENANT_ID), any(AuthenticatedUser.class), eq(PACIENTE_ID),
                eq(MEDICO_ID), eq(CONSULTORIO_ID), any(OffsetDateTime.class), eq(MOTIVO)))
                .thenThrow(new ResourceNotFoundException("Paciente", PACIENTE_ID));

        perform(post("/api/v1/organizaciones/{organizacionId}/citas", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ALTA))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.mensaje").value(
                        "No se encontró el recurso Paciente con id: " + PACIENTE_ID));
    }

    @Test
    @DisplayName("PATCH con estado CANCELADA responde 400 y remite a la operación de cancelación")
    void cambiarEstado_shouldReturn400_whenTheStateIsCancelada() throws Exception {
        when(citaService.cambiarEstado(eq(CITA_ID), any(AuthenticatedUser.class),
                eq(EstadoCita.CANCELADA)))
                .thenThrow(CancelacionPorCambioDeEstadoException.noPermitida());

        perform(patch("/api/v1/citas/{id}/estado", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estado\":\"CANCELADA\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value(
                        org.hamcrest.Matchers.containsString("operación de cancelación")))
                .andExpect(jsonPath("$.ruta").value("/api/v1/citas/" + CITA_ID + "/estado"));
    }

    @Test
    @DisplayName("PATCH con una arista fuera de la matriz responde 409")
    void cambiarEstado_shouldReturn409_whenTheTransitionIsNotPermitted() throws Exception {
        when(citaService.cambiarEstado(eq(CITA_ID), any(AuthenticatedUser.class),
                eq(EstadoCita.ATENDIDA)))
                .thenThrow(TransicionDeEstadoNoPermitidaException.entreEstados(EstadoCita.SIN_CONFIRMAR,
                        EstadoCita.ATENDIDA));

        perform(patch("/api/v1/citas/{id}/estado", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estado\":\"ATENDIDA\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.mensaje").value(
                        org.hamcrest.Matchers.containsString("SIN_CONFIRMAR")))
                .andExpect(jsonPath("$.ruta").value("/api/v1/citas/" + CITA_ID + "/estado"));
    }

    @Test
    @DisplayName("PATCH a ATENDIDA de una cita que no ha empezado responde 409 con el cuerpo de error de la casa")
    void cambiarEstado_shouldReturn409_whenTheCitaHasNotStartedYet() throws Exception {
        var futura = OffsetDateTime.parse("2030-05-20T09:00:00-06:00");
        when(citaService.cambiarEstado(eq(CITA_ID), any(AuthenticatedUser.class),
                eq(EstadoCita.ATENDIDA)))
                .thenThrow(CitaAtendidaEnElFuturoException.porNoHaberEmpezado(futura));

        perform(patch("/api/v1/citas/{id}/estado", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estado\":\"ATENDIDA\"}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.mensaje").value(
                        org.hamcrest.Matchers.containsString("todavía no ha empezado")))
                .andExpect(jsonPath("$.mensaje").value(
                        org.hamcrest.Matchers.containsString("2030-05-20T09:00-06:00")))
                .andExpect(jsonPath("$.ruta").value("/api/v1/citas/" + CITA_ID + "/estado"));
    }

    @Test
    @DisplayName("POST de la cancelación sobre una cita atendida responde 409")
    void cancelar_shouldReturn409_whenTheCitaIsTerminal() throws Exception {
        when(citaService.cancelar(eq(CITA_ID), any(AuthenticatedUser.class), eq(MOTIVO_CANCELACION)))
                .thenThrow(TransicionDeEstadoNoPermitidaException.alCancelar(EstadoCita.ATENDIDA));

        perform(post("/api/v1/citas/{id}/cancelar", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_CANCELACION))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value(409))
                .andExpect(jsonPath("$.mensaje").value(
                        org.hamcrest.Matchers.containsString("ATENDIDA")));
    }

    @Test
    @DisplayName("POST de la reprogramación con fecha pasada responde 400")
    void reprogramar_shouldReturn400_whenTheDateIsInThePast() throws Exception {
        var pasada = OffsetDateTime.parse("2019-01-01T09:00:00-06:00");
        when(citaService.reprogramar(eq(CITA_ID), any(AuthenticatedUser.class),
                any(OffsetDateTime.class), eq(CONSULTORIO_ID)))
                .thenThrow(CitaEnElPasadoException.porNoSerFutura(pasada));

        perform(post("/api/v1/citas/{id}/reprogramar", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_REPROGRAMACION))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value(
                        org.hamcrest.Matchers.containsString("deben ser futuras")));
    }

    @Test
    @DisplayName("POST de la reprogramación de una cita ya reemplazada responde 409")
    void reprogramar_shouldReturn409_whenTheOriginalWasAlreadyRescheduled() throws Exception {
        when(citaService.reprogramar(eq(CITA_ID), any(AuthenticatedUser.class),
                any(OffsetDateTime.class), eq(CONSULTORIO_ID)))
                .thenThrow(TransicionDeEstadoNoPermitidaException.alReprogramar(EstadoCita.REAGENDADA));

        perform(post("/api/v1/citas/{id}/reprogramar", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_REPROGRAMACION))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value(409))
                .andExpect(jsonPath("$.mensaje").value(
                        org.hamcrest.Matchers.containsString("REAGENDADA")));
    }

    // ------------------------------------------------------------------
    // 400 que no llegan al service
    // ------------------------------------------------------------------

    @Test
    @DisplayName("POST de la cancelación con motivo vacío responde 400 sin llamar al service")
    void cancelar_shouldReturn400_whenTheMotivoIsBlank() throws Exception {
        for (String cuerpo : List.of("{\"motivo\":\"\"}", "{\"motivo\":\"   \"}", "{}")) {
            perform(post("/api/v1/citas/{id}/cancelar", CITA_ID)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(cuerpo))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.codigo").value(400))
                    .andExpect(jsonPath("$.mensaje").value(MENSAJE_MOTIVO_VACIO))
                    .andExpect(jsonPath("$.ruta").value("/api/v1/citas/" + CITA_ID + "/cancelar"));
        }
        verifyNoInteractions(citaService);
    }

    @Test
    @DisplayName("POST del alta con identificadores nulos responde 400 sin llamar al service")
    void agendar_shouldReturn400_whenTheIdentifiersAreMissing() throws Exception {
        for (String cuerpo : List.of("{}",
                "{\"medicoId\":\"" + MEDICO_ID + "\",\"consultorioId\":\"" + CONSULTORIO_ID
                        + "\",\"fechaHora\":\"" + FECHA_HORA + "\"}",
                "{\"pacienteId\":\"" + PACIENTE_ID + "\",\"consultorioId\":\"" + CONSULTORIO_ID
                        + "\",\"fechaHora\":\"" + FECHA_HORA + "\"}",
                "{\"pacienteId\":\"" + PACIENTE_ID + "\",\"medicoId\":\"" + MEDICO_ID
                        + "\",\"fechaHora\":\"" + FECHA_HORA + "\"}",
                "{\"pacienteId\":\"" + PACIENTE_ID + "\",\"medicoId\":\"" + MEDICO_ID
                        + "\",\"consultorioId\":\"" + CONSULTORIO_ID + "\"}")) {
            perform(post("/api/v1/organizaciones/{organizacionId}/citas", TENANT_ID)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(cuerpo))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.codigo").value(400));
        }
        verifyNoInteractions(citaService);
    }

    @Test
    @DisplayName("POST del alta con fecha de formato inválido responde 400 sin llamar al service")
    void agendar_shouldReturn400_whenTheDateFormatIsInvalid() throws Exception {
        perform(post("/api/v1/organizaciones/{organizacionId}/citas", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pacienteId":"%s","medicoId":"%s","consultorioId":"%s","fechaHora":"15/12/2030 10:30"}
                                """.formatted(PACIENTE_ID, MEDICO_ID, CONSULTORIO_ID)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_CUERPO_MAL_FORMADO));
        verifyNoInteractions(citaService);
    }

    @Test
    @DisplayName("PATCH con un estado desconocido responde 400 sin llamar al service")
    void cambiarEstado_shouldReturn400_whenTheStateIsUnknown() throws Exception {
        perform(patch("/api/v1/citas/{id}/estado", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estado\":\"EN_SALA\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_CUERPO_MAL_FORMADO));
        verifyNoInteractions(citaService);
    }

    @Test
    @DisplayName("POST con JSON mal formado responde 400 sin detalles internos del parser")
    void agendar_shouldReturn400_whenJsonIsMalformed() throws Exception {
        perform(post("/api/v1/organizaciones/{organizacionId}/citas", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pacienteId\":\"" + PACIENTE_ID))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_CUERPO_MAL_FORMADO));
        verifyNoInteractions(citaService);
    }

    @Test
    @DisplayName("GET con UUID de path inválido responde 400 con ErrorResponse")
    void buscarPorId_shouldReturn400_whenTheUuidIsInvalid() throws Exception {
        perform(get("/api/v1/citas/{id}", "no-es-un-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_ID_INVALIDO))
                .andExpect(jsonPath("$.ruta").value("/api/v1/citas/no-es-un-uuid"));
        verifyNoInteractions(citaService);
    }

    @Test
    @DisplayName("GET de la agenda con medicoId inválido responde 400 con ErrorResponse")
    void listarAgenda_shouldReturn400_whenTheMedicoIdIsInvalid() throws Exception {
        perform(get("/api/v1/medicos/{medicoId}/citas", "no-es-un-uuid")
                        .param("desde", DESDE)
                        .param("hasta", HASTA))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_MEDICO_ID_INVALIDO))
                .andExpect(jsonPath("$.ruta").value("/api/v1/medicos/no-es-un-uuid/citas"));
        verifyNoInteractions(citaService);
    }

    @Test
    @DisplayName("GET de la agenda con una fecha de formato inválido responde 400")
    void listarAgenda_shouldReturn400_whenTheDateHasInvalidFormat() throws Exception {
        perform(get("/api/v1/medicos/{medicoId}/citas", MEDICO_ID)
                        .param("desde", "ayer")
                        .param("hasta", HASTA))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_DESDE_INVALIDO));
        verifyNoInteractions(citaService);
    }

    // ------------------------------------------------------------------
    // Tenant y celdas de rol
    // ------------------------------------------------------------------

    @Test
    @DisplayName("el alta responde 403 cuando la organización del path no es la del token")
    void agendar_shouldReturn403_whenThePathOrganizationIsNotTheTenant() throws Exception {
        afirmar403(perform(post("/api/v1/organizaciones/{organizacionId}/citas", OTRA_ORGANIZACION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ALTA)),
                "/api/v1/organizaciones/" + OTRA_ORGANIZACION_ID + "/citas");
        verifyNoInteractions(citaService);
    }

    @Test
    @DisplayName("PACIENTE recibe 403 en las seis rutas sin llegar al service")
    void todasLasRutas_shouldReturn403_whenActorIsPaciente() throws Exception {
        afirmar403(perform(post("/api/v1/organizaciones/{organizacionId}/citas", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ALTA), TOKEN_PACIENTE),
                "/api/v1/organizaciones/" + TENANT_ID + "/citas");
        afirmar403(perform(get("/api/v1/medicos/{medicoId}/citas", MEDICO_ID)
                        .param("desde", DESDE)
                        .param("hasta", HASTA), TOKEN_PACIENTE),
                "/api/v1/medicos/" + MEDICO_ID + "/citas");
        afirmar403(perform(get("/api/v1/citas/{id}", CITA_ID), TOKEN_PACIENTE),
                "/api/v1/citas/" + CITA_ID);
        afirmar403(perform(patch("/api/v1/citas/{id}/estado", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estado\":\"CONFIRMADA\"}"), TOKEN_PACIENTE),
                "/api/v1/citas/" + CITA_ID + "/estado");
        afirmar403(perform(post("/api/v1/citas/{id}/cancelar", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_CANCELACION), TOKEN_PACIENTE),
                "/api/v1/citas/" + CITA_ID + "/cancelar");
        afirmar403(perform(post("/api/v1/citas/{id}/reprogramar", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_REPROGRAMACION), TOKEN_PACIENTE),
                "/api/v1/citas/" + CITA_ID + "/reprogramar");
        verifyNoInteractions(citaService);
    }

    @Test
    @DisplayName("MEDICO agenda su propia cita, entra en la agenda, la consulta por id y cambia el estado")
    void todasLasRutas_shouldAllowMedicoEnLasCeldasDeSuAgenda() throws Exception {
        when(citaService.crear(eq(TENANT_ID), any(AuthenticatedUser.class), eq(PACIENTE_ID),
                eq(MEDICO_ID), eq(CONSULTORIO_ID), any(OffsetDateTime.class), eq(MOTIVO)))
                .thenReturn(respuesta(CITA_ID, EstadoCita.SIN_CONFIRMAR));
        when(citaService.listarPorMedicoYRango(eq(MEDICO_ID), any(AuthenticatedUser.class),
                any(OffsetDateTime.class), any(OffsetDateTime.class)))
                .thenReturn(List.of());
        when(citaService.buscarPorId(eq(CITA_ID), any(AuthenticatedUser.class)))
                .thenReturn(respuesta(CITA_ID, EstadoCita.CONFIRMADA));
        when(citaService.cambiarEstado(eq(CITA_ID), any(AuthenticatedUser.class),
                eq(EstadoCita.ATENDIDA))).thenReturn(respuesta(CITA_ID, EstadoCita.ATENDIDA));
        when(citaService.cambiarEstado(eq(CITA_ID), any(AuthenticatedUser.class),
                eq(EstadoCita.NO_ASISTIO))).thenReturn(respuesta(CITA_ID, EstadoCita.NO_ASISTIO));

        // La ruta ya autoriza a MEDICO; la restricción de "solo su propia agenda" la aplica
        // `CitaService.exigirAgendaPropia`, que aquí está simulado, no la cadena de seguridad —se
        // ejerce de extremo a extremo en `AislamientoYMatrizRbacTest`.
        perform(post("/api/v1/organizaciones/{organizacionId}/citas", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ALTA), TOKEN_MEDICO)
                .andExpect(status().isCreated());
        perform(get("/api/v1/medicos/{medicoId}/citas", MEDICO_ID)
                        .param("desde", DESDE)
                        .param("hasta", HASTA), TOKEN_MEDICO)
                .andExpect(status().isOk());
        perform(get("/api/v1/citas/{id}", CITA_ID), TOKEN_MEDICO)
                .andExpect(status().isOk());
        perform(patch("/api/v1/citas/{id}/estado", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estado\":\"ATENDIDA\"}"), TOKEN_MEDICO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ATENDIDA"));
        perform(patch("/api/v1/citas/{id}/estado", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estado\":\"NO_ASISTIO\"}"), TOKEN_MEDICO)
                .andExpect(status().isOk());

        var actor = ArgumentCaptor.forClass(AuthenticatedUser.class);
        verify(citaService).cambiarEstado(eq(CITA_ID), actor.capture(), eq(EstadoCita.NO_ASISTIO));
        afirmarActor(actor.getValue(), "MEDICO", TENANT_ID);
    }

    @Test
    @DisplayName("MEDICO recibe 403 al cancelar y reprogramar, también en su propia agenda")
    void lasRutasDelCiclo_shouldReturn403_whenActorIsMedico() throws Exception {
        afirmar403(perform(post("/api/v1/citas/{id}/cancelar", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_CANCELACION), TOKEN_MEDICO),
                "/api/v1/citas/" + CITA_ID + "/cancelar");
        afirmar403(perform(post("/api/v1/citas/{id}/reprogramar", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_REPROGRAMACION), TOKEN_MEDICO),
                "/api/v1/citas/" + CITA_ID + "/reprogramar");
        verifyNoInteractions(citaService);
    }

    @Test
    @DisplayName("MEDICO recibe 403 con el motivo del rol al pedir CONFIRMADA o CANCELADA en su propia cita")
    void cambiarEstado_shouldReturn403WithTheRoleReason_whenTheMedicoAsksForAnotherState()
            throws Exception {
        when(citaService.cambiarEstado(eq(CITA_ID), any(AuthenticatedUser.class),
                eq(EstadoCita.CONFIRMADA)))
                .thenThrow(OperacionDeCitaNoPermitidaParaElRolException
                        .paraElRolMedico(EstadoCita.CONFIRMADA));
        when(citaService.cambiarEstado(eq(CITA_ID), any(AuthenticatedUser.class),
                eq(EstadoCita.CANCELADA)))
                .thenThrow(OperacionDeCitaNoPermitidaParaElRolException
                        .paraElRolMedico(EstadoCita.CANCELADA));

        afirmar403DeRol(perform(patch("/api/v1/citas/{id}/estado", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estado\":\"CONFIRMADA\"}"), TOKEN_MEDICO),
                "/api/v1/citas/" + CITA_ID + "/estado", "CONFIRMADA");
        afirmar403DeRol(perform(patch("/api/v1/citas/{id}/estado", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estado\":\"CANCELADA\"}"), TOKEN_MEDICO),
                "/api/v1/citas/" + CITA_ID + "/estado", "CANCELADA");
    }

    @Test
    @DisplayName("RECEPCIONISTA opera la agenda completa y su rol llega al service")
    void todasLasRutas_shouldAllowRecepcionista() throws Exception {
        when(citaService.cancelar(eq(CITA_ID), any(AuthenticatedUser.class), eq(MOTIVO_CANCELACION)))
                .thenReturn(cancelada(CITA_ID));

        perform(post("/api/v1/citas/{id}/cancelar", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_CANCELACION), TOKEN_RECEPCIONISTA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CANCELADA"));

        var actor = ArgumentCaptor.forClass(AuthenticatedUser.class);
        verify(citaService).cancelar(eq(CITA_ID), actor.capture(), eq(MOTIVO_CANCELACION));
        afirmarActor(actor.getValue(), "RECEPCIONISTA", TENANT_ID);
    }

    /**
     * Con el tenant de otro, el token no puede leer ni operar: la cadena exige el rol y el service acota
     * por organización, así que la respuesta es la misma que la de un identificador inexistente.
     *
     * @throws Exception si MockMvc no puede ejecutar la petición
     */
    @Test
    @DisplayName("un token de otra organización responde 403 al contrastar el path del alta")
    void agendar_shouldReturn403_whenTheTokenBelongsToAnotherTenant() throws Exception {
        var tokenAjeno = ClaveRsaDePrueba.tokenPara("ADMIN", OTRA_ORGANIZACION_ID);

        afirmar403(perform(post("/api/v1/organizaciones/{organizacionId}/citas", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ALTA), tokenAjeno),
                "/api/v1/organizaciones/" + TENANT_ID + "/citas");
        verifyNoInteractions(citaService);
    }

    // ------------------------------------------------------------------
    // Propiedad de la agenda y parámetros ausentes
    // ------------------------------------------------------------------

    /**
     * El 403 de propiedad no es el del rol ni el del tenant: lo levanta el service con un mensaje propio y
     * aquí se fija que llega al cliente con el contrato de error, no como el texto genérico de seguridad.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("MEDICO sobre la agenda de un colega recibe 403 con el motivo en las tres rutas que su rol tiene")
    void lasRutasDeCitas_shouldReturn403WithThePropertyReason_whenTheMedicoOperatesAFellowAgenda()
            throws Exception {
        cuandoElMedicoOperaUnaAgendaAjena();

        afirmar403DePropiedad(perform(get("/api/v1/medicos/{medicoId}/citas", MEDICO_ID)
                        .param("desde", DESDE)
                        .param("hasta", HASTA), TOKEN_MEDICO),
                "/api/v1/medicos/" + MEDICO_ID + "/citas");
        afirmar403DePropiedad(perform(get("/api/v1/citas/{id}", CITA_ID), TOKEN_MEDICO),
                "/api/v1/citas/" + CITA_ID);
        afirmar403DePropiedad(perform(patch("/api/v1/citas/{id}/estado", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estado\":\"CONFIRMADA\"}"), TOKEN_MEDICO),
                "/api/v1/citas/" + CITA_ID + "/estado");
    }

    /**
     * El service levanta el 403 de propiedad en las tres rutas que el rol {@code MEDICO} conserva: la
     * agenda, la consulta por id y el cambio de estado. Las otras tres las corta la cadena antes de
     * llegar, así que no se pueden ejercer con este token.
     */
    private void cuandoElMedicoOperaUnaAgendaAjena() {
        when(citaService.buscarPorId(eq(CITA_ID), any(AuthenticatedUser.class)))
                .thenThrow(AgendaDeOtroMedicoException.porAgendaAjena());
        when(citaService.cambiarEstado(eq(CITA_ID), any(AuthenticatedUser.class),
                eq(EstadoCita.CONFIRMADA))).thenThrow(AgendaDeOtroMedicoException.porAgendaAjena());
        when(citaService.listarPorMedicoYRango(eq(MEDICO_ID), any(AuthenticatedUser.class),
                any(OffsetDateTime.class), any(OffsetDateTime.class)))
                .thenThrow(AgendaDeOtroMedicoException.porAgendaAjena());
    }

    /**
     * Una cuenta {@code MEDICO} sin médico asociado falla cerrado con su propio mensaje: el cliente tiene
     * que poder distinguir «no es tuya» de «no tienes agenda asignada».
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("MEDICO sin vínculo recibe 403 con el motivo del vínculo")
    void lasRutasDeCitas_shouldReturn403WithTheLinkReason_whenTheMedicoHasNoLink() throws Exception {
        when(citaService.buscarPorId(eq(CITA_ID), any(AuthenticatedUser.class)))
                .thenThrow(AgendaDeOtroMedicoException.porFaltaDeVinculo());
        when(citaService.cambiarEstado(eq(CITA_ID), any(AuthenticatedUser.class),
                eq(EstadoCita.NO_ASISTIO)))
                .thenThrow(AgendaDeOtroMedicoException.porFaltaDeVinculo());

        afirmar403DePropiedad(perform(get("/api/v1/citas/{id}", CITA_ID), TOKEN_MEDICO),
                "/api/v1/citas/" + CITA_ID);
        afirmar403DePropiedad(perform(patch("/api/v1/citas/{id}/estado", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estado\":\"NO_ASISTIO\"}"), TOKEN_MEDICO),
                "/api/v1/citas/" + CITA_ID + "/estado");
    }

    @Test
    @DisplayName("GET de la agenda sin desde responde 400 con el ErrorResponse de la casa")
    void listarAgenda_shouldReturn400_whenTheDesdeIsMissing() throws Exception {
        perform(get("/api/v1/medicos/{medicoId}/citas", MEDICO_ID).param("hasta", HASTA))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_DESDE_AUSENTE))
                .andExpect(jsonPath("$.ruta").value("/api/v1/medicos/" + MEDICO_ID + "/citas"));
        verifyNoInteractions(citaService);
    }

    @Test
    @DisplayName("GET de la agenda sin hasta responde 400 con el ErrorResponse de la casa")
    void listarAgenda_shouldReturn400_whenTheHastaIsMissing() throws Exception {
        perform(get("/api/v1/medicos/{medicoId}/citas", MEDICO_ID).param("desde", DESDE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_HASTA_AUSENTE));
        verifyNoInteractions(citaService);
    }

    // ------------------------------------------------------------------
    // Utilidades
    // ------------------------------------------------------------------

    /**
     * Afirma que el actor que recibió el service es exactamente el del token: el mismo usuario del claim
     * {@code sub}, el mismo tenant y el mismo rol. El rol importa tanto como el tenant porque de él sale
     * la categoría con la que se firma una cancelación.
     *
     * @param actor          actor capturado de la llamada al service
     * @param rol            rol esperado, el del token de la petición
     * @param organizacionId organización esperada, la del claim
     */
    private static void afirmarActor(AuthenticatedUser actor, String rol, UUID organizacionId) {
        assertThat(actor.id()).isEqualTo(UUID.fromString(ClaveRsaDePrueba.ID_USUARIO));
        assertThat(actor.tenantId()).isEqualTo(organizacionId);
        assertThat(actor.role()).isEqualTo(rol);
    }

    /**
     * Construye la representación de salida que devolvería el service.
     *
     * @param id     identificador de la cita
     * @param estado estado de la cita
     * @return la respuesta con los catorce campos del contrato
     */
    private static CitaResponse respuesta(UUID id, EstadoCita estado) {
        return new CitaResponse(id, TENANT_ID, PACIENTE_ID, MEDICO_ID, CONSULTORIO_ID,
                OffsetDateTime.parse(FECHA_HORA), (short) 30, estado, MOTIVO, null, null, null, null,
                OffsetDateTime.parse("2026-12-10T19:20:00-06:00"));
    }

    /**
     * Construye la cita cancelada: estado terminal, motivo propio, fecha del servidor y categoría del rol.
     *
     * @param id identificador de la cita
     * @return la respuesta de una cita cancelada
     */
    private static CitaResponse cancelada(UUID id) {
        return new CitaResponse(id, TENANT_ID, PACIENTE_ID, MEDICO_ID, CONSULTORIO_ID,
                OffsetDateTime.parse(FECHA_HORA), (short) 30, EstadoCita.CANCELADA, MOTIVO,
                MOTIVO_CANCELACION, OffsetDateTime.parse("2026-12-12T18:05:00-06:00"),
                CanceladaPor.ADMIN, null, OffsetDateTime.parse("2026-12-10T19:20:00-06:00"));
    }

    /**
     * Construye la cita nueva de una reprogramación, enlazada a la original.
     *
     * @param id identificador de la cita nueva
     * @return la respuesta de la cita hija
     */
    private static CitaResponse reprogramada(UUID id) {
        return new CitaResponse(id, TENANT_ID, PACIENTE_ID, MEDICO_ID, CONSULTORIO_ID,
                OffsetDateTime.parse("2030-12-20T11:00:00-06:00"), (short) 30,
                EstadoCita.SIN_CONFIRMAR, MOTIVO, null, null, null, CITA_ID,
                OffsetDateTime.parse("2026-12-10T19:20:00-06:00"));
    }

    /**
     * Publica la clave pública de prueba y los claims esperados para que el filtro JWT acepte los tokens
     * de esta clase.
     *
     * @param registro registro de propiedades dinámicas del contexto de prueba
     */
    @DynamicPropertySource
    static void inyectarClavePublicaDePrueba(DynamicPropertyRegistry registro) {
        registro.add("auth.public.key", () -> ClaveRsaDePrueba.CLAVE_PUBLICA_BASE64);
        registro.add("auth.issuer", () -> ClaveRsaDePrueba.EMISOR);
        registro.add("auth.audience", () -> ClaveRsaDePrueba.AUDIENCIA);
    }

    /**
     * Ejecuta la petición con la cabecera {@code Authorization} del token {@code ADMIN}.
     *
     * @param peticion petición a ejecutar
     * @return resultado de la petición para encadenar aserciones
     * @throws Exception si MockMvc no puede ejecutarla
     */
    private ResultActions perform(MockHttpServletRequestBuilder peticion) throws Exception {
        return perform(peticion, TOKEN);
    }

    /**
     * Ejecuta la petición con la cabecera {@code Authorization} del token indicado.
     *
     * @param peticion petición a ejecutar
     * @param token    token Bearer del rol que se quiere ejercer
     * @return resultado de la petición para encadenar aserciones
     * @throws Exception si MockMvc no puede ejecutarla
     */
    private ResultActions perform(MockHttpServletRequestBuilder peticion, String token)
            throws Exception {
        return mockMvc.perform(peticion.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    /**
     * Afirma el contrato del {@code 403} de propiedad: mismo cuerpo que el resto de errores, pero con el
     * motivo de negocio en el mensaje en lugar del texto genérico de seguridad.
     *
     * @param resultado resultado de la petición
     * @param ruta      ruta esperada en el campo {@code ruta} del cuerpo
     * @throws Exception si una aserción de MockMvc falla
     */
    private static void afirmar403DePropiedad(ResultActions resultado, String ruta) throws Exception {
        resultado
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.anyOf(
                        org.hamcrest.Matchers.is(MENSAJE_AGENDA_AJENA),
                        org.hamcrest.Matchers.containsString("vinculada"))))
                .andExpect(jsonPath("$.ruta").value(ruta));
    }

    /**
     * Afirma el contrato del {@code 403} del rol: mismo cuerpo que el resto de errores, con el motivo que
     * nombra la operación denegada y los dos estados que el rol sí registra.
     *
     * @param resultado resultado de la petición
     * @param ruta      ruta esperada en el campo {@code ruta} del cuerpo
     * @param estado    estado que el cuerpo pidió
     * @throws Exception si una aserción de MockMvc falla
     */
    private static void afirmar403DeRol(ResultActions resultado, String ruta, String estado)
            throws Exception {
        resultado
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("solo registra la atención"),
                        org.hamcrest.Matchers.containsString("ATENDIDA"),
                        org.hamcrest.Matchers.containsString(estado))))
                .andExpect(jsonPath("$.ruta").value(ruta));
    }

    /**
     * Afirma el contrato completo del {@code 403} de la API.
     *
     * @param resultado resultado de la petición
     * @param ruta      ruta esperada en el campo {@code ruta} del cuerpo
     * @throws Exception si una aserción de MockMvc falla
     */
    private static void afirmar403(ResultActions resultado, String ruta) throws Exception {
        resultado
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.mensaje").value(SecurityErrorResponder.MENSAJE_ACCESO_DENEGADO))
                .andExpect(jsonPath("$.ruta").value(ruta));
    }
}
