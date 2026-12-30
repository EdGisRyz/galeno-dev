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

import com.intoglobe.clinicas.dto.request.CorreccionNotaRequest;
import com.intoglobe.clinicas.dto.request.NotaConsultaRequest;
import com.intoglobe.clinicas.dto.response.NotaConsultaResponse;
import com.intoglobe.clinicas.exception.Cie10InvalidoException;
import com.intoglobe.clinicas.exception.ConflictoDeNotaOriginalException;
import com.intoglobe.clinicas.exception.NotaCerradaException;
import com.intoglobe.clinicas.exception.NotaDeOtroMedicoException;
import com.intoglobe.clinicas.exception.NotaNoCerradaException;
import com.intoglobe.clinicas.exception.RangoDeHistorialInvalidoException;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.security.AuthenticatedUser;
import com.intoglobe.clinicas.security.ClaveRsaDePrueba;
import com.intoglobe.clinicas.security.SecurityConfig;
import com.intoglobe.clinicas.security.SecurityErrorResponder;
import com.intoglobe.clinicas.service.NotaConsultaService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pruebas MVC del contrato HTTP de {@link NotaConsultaController}.
 *
 * <p>Rebanada web pura: no hay base de datos y el service se simula con {@code @MockitoBean}. Se importa
 * {@link SecurityConfig} para ejercer la cadena de filtros real, como los tests MVC de los módulos
 * anteriores: cada petición se autentica con un token Bearer RS256 firmado con el par que
 * {@link ClaveRsaDePrueba} genera en memoria. No hay {@code addFilters=false} ni usuarios simulados, así que
 * las siete celdas del expediente, el deny-by-default de {@code PACIENTE} y el traductor de errores son los
 * de producción.</p>
 *
 * <p>Los códigos de negocio —{@code 409} de la nota cerrada, del borrador corregido y de la segunda original,
 * y el {@code 404} de la nota de otra organización— los produce el service y aquí se fija que el controller
 * los propaga y que {@code GlobalExceptionHandler} los publica con el cuerpo {@code ErrorResponse}. Los
 * {@code 400} de validación, de formato de fecha, de UUID y de JSON mal formado ocurren antes de llegar al
 * service, así que ahí se verifica que no fue invocado.</p>
 *
 * <p>El actor se captura y se afirma por valor —usuario del claim {@code sub}, tenant y rol— en lugar de usar
 * un comodín de la clase: un comodín aceptaría cualquier usuario o cualquier rol y dejaría pasar justo el
 * error que estas pruebas existen para atajar, porque de ese rol y de ese médico sale la propiedad de la
 * cita.</p>
 */
@WebMvcTest(NotaConsultaController.class)
@ActiveProfiles("test")
@Import(SecurityConfig.class)
class NotaConsultaControllerTest {

    private static final UUID TENANT_ID = UUID.fromString("3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90");
    private static final UUID CITA_ID = UUID.fromString("4a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d");
    private static final UUID PACIENTE_ID = UUID.fromString("0c9f8a1b-2d3e-4f56-8a9b-1c2d3e4f5a6b");
    private static final UUID MEDICO_ID = UUID.fromString("6f7a8b9c-0d1e-4f2a-8b3c-4d5e6f7a8b9c");
    private static final UUID NOTA_ID = UUID.fromString("2b4d6f80-1a3c-4e59-9f21-7c8b5a4d3e2f");
    private static final UUID CORRECCION_ID = UUID.fromString("5c6d7e8f-9a0b-4c1d-8e2f-3a4b5c6d7e8f");
    private static final UUID USUARIO_ID = UUID.fromString(ClaveRsaDePrueba.ID_USUARIO);

    private static final String DESDE = "2026-12-01T00:00:00-06:00";
    private static final String HASTA = "2027-01-01T00:00:00-06:00";

    private static final String CONTENIDO = "Paciente con dolor lumbar de dos semanas";
    private static final String CONTENIDO_NUEVO = "Paciente con dolor lumbar de un mes";
    private static final String NOMBRE_AUTOR = "Dra. Elena Ruiz";
    private static final String DIAGNOSTICO = "Lumbalgia mecánica";
    private static final String TRATAMIENTO = "Naproxeno 250 mg vía oral cada 12 horas por 5 días";
    private static final String CIERRE = "2026-12-15T18:05:00-06:00";
    private static final String CREACION = "2026-12-15T11:20:00-06:00";

    private static final String MENSAJE_CUERPO_MAL_FORMADO =
            "El cuerpo de la petición no es válido o está mal formado";
    private static final String MENSAJE_CONTENIDO_VACIO = "El campo contenido no puede estar vacío";
    private static final String MENSAJE_DIAGNOSTICO_VACIO =
            "El campo diagnosticoTexto no puede estar vacío";
    private static final String MENSAJE_TRATAMIENTO_VACIO =
            "El campo tratamiento no puede estar vacío";
    private static final String MENSAJE_ID_INVALIDO = "El parámetro 'id' tiene un formato inválido";
    private static final String MENSAJE_DESDE_AUSENTE = "El parámetro 'desde' es obligatorio";

    private static final String CUERPO_ALTA = """
            {"contenido":"%s","diagnosticoTexto":"%s","tratamiento":"%s"}
            """.formatted(CONTENIDO, DIAGNOSTICO, TRATAMIENTO);

    private static final String CUERPO_EDICION = """
            {"contenido":"%s","diagnosticoTexto":"%s","tratamiento":"%s"}
            """.formatted(CONTENIDO_NUEVO, DIAGNOSTICO, TRATAMIENTO);

    /** Las correcciones solo declaran {@code contenido}: colarle los campos del alta sería un 400. */
    private static final String CUERPO_CORRECCION = """
            {"contenido":"%s"}
            """.formatted(CONTENIDO);

    private static final String TOKEN_MEDICO = ClaveRsaDePrueba.tokenPara("MEDICO", TENANT_ID);
    private static final String TOKEN_ADMIN = ClaveRsaDePrueba.tokenPara("ADMIN", TENANT_ID);
    private static final String TOKEN_RECEPCIONISTA =
            ClaveRsaDePrueba.tokenPara("RECEPCIONISTA", TENANT_ID);
    private static final String TOKEN_PACIENTE = ClaveRsaDePrueba.tokenPara("PACIENTE", TENANT_ID);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private NotaConsultaService notaConsultaService;

    // ------------------------------------------------------------------
    // Contrato de éxito
    // ------------------------------------------------------------------

    @Test
    @DisplayName("POST del alta devuelve 201, Location a la nota nueva y el cuerpo con el autor del token")
    void crear_shouldReturn201WithLocationAndBody() throws Exception {
        when(notaConsultaService.crear(eq(CITA_ID), any(AuthenticatedUser.class),
                any(NotaConsultaRequest.class))).thenReturn(respuesta(NOTA_ID, null));

        perform(post("/api/v1/citas/{citaId}/notas", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ALTA), TOKEN_MEDICO)
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/notas/" + NOTA_ID))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(NOTA_ID.toString()))
                .andExpect(jsonPath("$.citaId").value(CITA_ID.toString()))
                .andExpect(jsonPath("$.pacienteId").value(PACIENTE_ID.toString()))
                .andExpect(jsonPath("$.medicoId").value(MEDICO_ID.toString()))
                .andExpect(jsonPath("$.autorId").value(USUARIO_ID.toString()))
                .andExpect(jsonPath("$.autorNombre").value(NOMBRE_AUTOR))
                .andExpect(jsonPath("$.contenido").value(CONTENIDO))
                .andExpect(jsonPath("$.cerradaEn").isEmpty())
                .andExpect(jsonPath("$.correccionDe").isEmpty())
                .andExpect(jsonPath("$.createdAt").isNotEmpty());

        var actor = ArgumentCaptor.forClass(AuthenticatedUser.class);
        var peticion = ArgumentCaptor.forClass(NotaConsultaRequest.class);
        verify(notaConsultaService).crear(eq(CITA_ID), actor.capture(), peticion.capture());
        afirmarActor(actor.getValue(), "MEDICO");
        assertThat(peticion.getValue().contenido())
                .as("el contenido llega del cuerpo y el autor nunca se recibe")
                .isEqualTo(CONTENIDO);
    }

    @Test
    @DisplayName("GET de las notas de la cita devuelve 200 con el arreglo y la corrección enlazada")
    void listarPorCita_shouldReturn200WithTheArray() throws Exception {
        when(notaConsultaService.listarPorCita(eq(CITA_ID), any(AuthenticatedUser.class)))
                .thenReturn(List.of(respuesta(NOTA_ID, null), respuesta(CORRECCION_ID, NOTA_ID)));

        perform(get("/api/v1/citas/{citaId}/notas", CITA_ID), TOKEN_MEDICO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(NOTA_ID.toString()))
                .andExpect(jsonPath("$[1].correccionDe").value(NOTA_ID.toString()))
                .andExpect(jsonPath("$[1].citaId").value(CITA_ID.toString()));
    }

    @Test
    @DisplayName("GET por id devuelve 200 con la nota")
    void buscarPorId_shouldReturn200WithBody() throws Exception {
        when(notaConsultaService.buscarPorId(eq(NOTA_ID), any(AuthenticatedUser.class)))
                .thenReturn(respuesta(NOTA_ID, null));

        perform(get("/api/v1/notas/{id}", NOTA_ID), TOKEN_MEDICO)
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(NOTA_ID.toString()))
                .andExpect(jsonPath("$.contenido").value(CONTENIDO))
                .andExpect(jsonPath("$.createdAt").isNotEmpty());
    }

    @Test
    @DisplayName("GET del expediente del paciente devuelve 200 y entrega el rango al service")
    void listarPorPaciente_shouldReturn200WithTheRange() throws Exception {
        var desde = OffsetDateTime.parse(DESDE);
        var hasta = OffsetDateTime.parse(HASTA);
        when(notaConsultaService.listarPorPaciente(eq(PACIENTE_ID), any(AuthenticatedUser.class),
                eq(desde), eq(hasta))).thenReturn(List.of(respuesta(NOTA_ID, null)));

        perform(get("/api/v1/pacientes/{pacienteId}/notas", PACIENTE_ID)
                        .param("desde", DESDE)
                        .param("hasta", HASTA), TOKEN_MEDICO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].pacienteId").value(PACIENTE_ID.toString()));

        var actor = ArgumentCaptor.forClass(AuthenticatedUser.class);
        verify(notaConsultaService).listarPorPaciente(eq(PACIENTE_ID), actor.capture(), eq(desde),
                eq(hasta));
        afirmarActor(actor.getValue(), "MEDICO");
    }

    @Test
    @DisplayName("PUT del borrador devuelve 200 con el contenido nuevo")
    void actualizar_shouldReturn200() throws Exception {
        when(notaConsultaService.actualizar(eq(NOTA_ID), any(AuthenticatedUser.class),
                any(NotaConsultaRequest.class))).thenReturn(editada(NOTA_ID));

        perform(put("/api/v1/notas/{id}", NOTA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_EDICION), TOKEN_MEDICO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(NOTA_ID.toString()))
                .andExpect(jsonPath("$.contenido").value(CONTENIDO_NUEVO));
    }

    @Test
    @DisplayName("POST del cierre devuelve 200 con la nota sellada")
    void cerrar_shouldReturn200() throws Exception {
        when(notaConsultaService.cerrar(eq(NOTA_ID), any(AuthenticatedUser.class)))
                .thenReturn(cerrada(NOTA_ID));

        perform(post("/api/v1/notas/{id}/cerrar", NOTA_ID), TOKEN_MEDICO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(NOTA_ID.toString()))
                .andExpect(jsonPath("$.cerradaEn").value(CIERRE));
    }

    @Test
    @DisplayName("POST de la corrección devuelve 201 con la Location de la nota nueva")
    void corregir_shouldReturn201WithTheNewLocation() throws Exception {
        when(notaConsultaService.corregir(eq(NOTA_ID), any(AuthenticatedUser.class),
                any(CorreccionNotaRequest.class))).thenReturn(respuesta(CORRECCION_ID, NOTA_ID));

        perform(post("/api/v1/notas/{id}/correcciones", NOTA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_CORRECCION), TOKEN_MEDICO)
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/notas/" + CORRECCION_ID))
                .andExpect(jsonPath("$.id").value(CORRECCION_ID.toString()))
                .andExpect(jsonPath("$.correccionDe").value(NOTA_ID.toString()));
    }

    // ------------------------------------------------------------------
    // Conflictos: el cuerpo de error de la casa
    // ------------------------------------------------------------------

    @Test
    @DisplayName("la segunda alta sobre la misma cita responde 409 con el cuerpo de error de la casa")
    void crear_shouldReturn409_whenTheCitaAlreadyHasItsOriginal() throws Exception {
        when(notaConsultaService.crear(eq(CITA_ID), any(AuthenticatedUser.class),
                any(NotaConsultaRequest.class)))
                .thenThrow(ConflictoDeNotaOriginalException.porSegundaOriginal());

        perform(post("/api/v1/citas/{citaId}/notas", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ALTA), TOKEN_MEDICO)
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.mensaje").value(containsString("una sola nota original")))
                .andExpect(jsonPath("$.mensaje").value(containsString("corrección")))
                .andExpect(jsonPath("$.ruta").value("/api/v1/citas/" + CITA_ID + "/notas"));
    }

    @Test
    @DisplayName("la nota de la cita de otro médico responde 403 con un mensaje que no habla de agendas")
    void crear_shouldReturn403_whenTheCitaIsFromAnotherMedico() throws Exception {
        when(notaConsultaService.crear(eq(CITA_ID), any(AuthenticatedUser.class),
                any(NotaConsultaRequest.class)))
                .thenThrow(NotaDeOtroMedicoException.porCitaDeOtroMedico());

        perform(post("/api/v1/citas/{citaId}/notas", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ALTA), TOKEN_MEDICO)
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.mensaje", containsString("citas que atiende")))
                .andExpect(jsonPath("$.mensaje", not(containsString("agenda"))))
                .andExpect(jsonPath("$.ruta").value("/api/v1/citas/" + CITA_ID + "/notas"));
    }

    @Test
    @DisplayName("el rango invertido del expediente responde 400 con un mensaje que no habla de horarios")
    void listarPorPaciente_shouldReturn400_whenTheRangeIsInverted() throws Exception {
        when(notaConsultaService.listarPorPaciente(eq(PACIENTE_ID), any(AuthenticatedUser.class),
                any(), any())).thenThrow(RangoDeHistorialInvalidoException.porRangoInvertido(
                        OffsetDateTime.parse(HASTA), OffsetDateTime.parse(DESDE)));

        perform(get("/api/v1/pacientes/{pacienteId}/notas", PACIENTE_ID)
                        .param("desde", HASTA)
                        .param("hasta", DESDE), TOKEN_MEDICO)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje", containsString("expediente")))
                .andExpect(jsonPath("$.mensaje", not(containsString("agenda"))))
                .andExpect(jsonPath("$.mensaje", not(containsString("bloques horarios"))))
                .andExpect(jsonPath("$.ruta").value("/api/v1/pacientes/" + PACIENTE_ID + "/notas"));
    }

    @Test
    @DisplayName("PUT sobre una nota cerrada responde 409 y remite a la corrección")
    void actualizar_shouldReturn409_whenTheNotaIsCerrada() throws Exception {
        when(notaConsultaService.actualizar(eq(NOTA_ID), any(AuthenticatedUser.class),
                any(NotaConsultaRequest.class)))
                .thenThrow(NotaCerradaException.alEditar());

        perform(put("/api/v1/notas/{id}", NOTA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_EDICION), TOKEN_MEDICO)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value(409))
                .andExpect(jsonPath("$.mensaje").value(containsString("corrección")))
                .andExpect(jsonPath("$.ruta").value("/api/v1/notas/" + NOTA_ID));
    }

    @Test
    @DisplayName("POST de la corrección sobre un borrador responde 409")
    void corregir_shouldReturn409_whenTheOriginalIsADraft() throws Exception {
        when(notaConsultaService.corregir(eq(NOTA_ID), any(AuthenticatedUser.class),
                any(CorreccionNotaRequest.class)))
                .thenThrow(NotaNoCerradaException.porBorrador());

        perform(post("/api/v1/notas/{id}/correcciones", NOTA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_CORRECCION), TOKEN_MEDICO)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value(409))
                .andExpect(jsonPath("$.mensaje").value(containsString("borrador")))
                .andExpect(jsonPath("$.ruta").value("/api/v1/notas/" + NOTA_ID + "/correcciones"));
    }

    // ------------------------------------------------------------------
    // Aislamiento y validación
    // ------------------------------------------------------------------

    @Test
    @DisplayName("GET por id responde 404 cuando la nota es de otra organización")
    void buscarPorId_shouldReturn404_whenTheNotaIsFromAnotherOrganization() throws Exception {
        when(notaConsultaService.buscarPorId(eq(NOTA_ID), any(AuthenticatedUser.class)))
                .thenThrow(new ResourceNotFoundException("NotaConsulta", NOTA_ID));

        perform(get("/api/v1/notas/{id}", NOTA_ID), TOKEN_MEDICO)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value(404))
                .andExpect(jsonPath("$.mensaje").value(
                        "No se encontró el recurso NotaConsulta con id: " + NOTA_ID))
                .andExpect(jsonPath("$.ruta").value("/api/v1/notas/" + NOTA_ID));
    }

    @Test
    @DisplayName("el alta con contenido en blanco responde 400 sin llegar al service")
    void crear_shouldReturn400_whenTheContenidoIsBlank() throws Exception {
        perform(post("/api/v1/citas/{citaId}/notas", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contenido\":\"   \",\"diagnosticoTexto\":\"%s\",\"tratamiento\":\"%s\"}"
                                .formatted(DIAGNOSTICO, TRATAMIENTO)),
                        TOKEN_MEDICO)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_CONTENIDO_VACIO))
                .andExpect(jsonPath("$.ruta").value("/api/v1/citas/" + CITA_ID + "/notas"));
        verifyNoInteractions(notaConsultaService);
    }

    @Test
    @DisplayName("el alta sin contenido responde 400: el campo es obligatorio")
    void crear_shouldReturn400_whenTheContenidoIsMissing() throws Exception {
        perform(post("/api/v1/citas/{citaId}/notas", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"diagnosticoTexto\":\"%s\",\"tratamiento\":\"%s\"}"
                                .formatted(DIAGNOSTICO, TRATAMIENTO)),
                        TOKEN_MEDICO)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_CONTENIDO_VACIO));
        verifyNoInteractions(notaConsultaService);
    }

    @Test
    @DisplayName("el alta con diagnosticoTexto en blanco responde 400 sin llegar al service")
    void crear_shouldReturn400_whenTheDiagnosticoIsBlank() throws Exception {
        perform(post("/api/v1/citas/{citaId}/notas", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contenido\":\"%s\",\"diagnosticoTexto\":\"  \",\"tratamiento\":\"%s\"}"
                                .formatted(CONTENIDO, TRATAMIENTO)),
                        TOKEN_MEDICO)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_DIAGNOSTICO_VACIO));
        verifyNoInteractions(notaConsultaService);
    }

    @Test
    @DisplayName("el alta con tratamiento en blanco responde 400 sin llegar al service")
    void crear_shouldReturn400_whenTheTratamientoIsBlank() throws Exception {
        perform(post("/api/v1/citas/{citaId}/notas", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contenido\":\"%s\",\"diagnosticoTexto\":\"%s\",\"tratamiento\":\"  \"}"
                                .formatted(CONTENIDO, DIAGNOSTICO)),
                        TOKEN_MEDICO)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_TRATAMIENTO_VACIO));
        verifyNoInteractions(notaConsultaService);
    }

    @Test
    @DisplayName("el alta con un código CIE-10 inexistente en el catálogo responde 400")
    void crear_shouldReturn400_whenTheCie10CodeDoesNotExist() throws Exception {
        when(notaConsultaService.crear(eq(CITA_ID), any(AuthenticatedUser.class),
                any(NotaConsultaRequest.class)))
                .thenThrow(Cie10InvalidoException.porCodigoInexistente("Z99.9"));

        perform(post("/api/v1/citas/{citaId}/notas", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ALTA), TOKEN_MEDICO)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value(containsString("Z99.9")))
                .andExpect(jsonPath("$.ruta").value("/api/v1/citas/" + CITA_ID + "/notas"));
    }

    @Test
    @DisplayName("el alta con JSON mal formado responde 400 sin llegar al service")
    void crear_shouldReturn400_whenTheJsonIsMalformed() throws Exception {
        perform(post("/api/v1/citas/{citaId}/notas", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contenido\":"), TOKEN_MEDICO)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_CUERPO_MAL_FORMADO));
        verifyNoInteractions(notaConsultaService);
    }

    @Test
    @DisplayName("GET con un UUID de path malformado responde 400 sin llegar al service")
    void buscarPorId_shouldReturn400_whenTheIdIsNotAUuid() throws Exception {
        perform(get("/api/v1/notas/{id}", "no-es-un-uuid"), TOKEN_MEDICO)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_ID_INVALIDO));
        verifyNoInteractions(notaConsultaService);
    }

    @Test
    @DisplayName("GET del expediente sin desde responde 400 con el ErrorResponse de la casa")
    void listarPorPaciente_shouldReturn400_whenTheDesdeIsMissing() throws Exception {
        when(notaConsultaService.listarPorPaciente(eq(PACIENTE_ID), any(AuthenticatedUser.class),
                any(), any()))
                .thenThrow(RangoDeHistorialInvalidoException.porParametroAusente("desde"));

        perform(get("/api/v1/pacientes/{pacienteId}/notas", PACIENTE_ID).param("hasta", HASTA),
                TOKEN_MEDICO)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_DESDE_AUSENTE))
                .andExpect(jsonPath("$.ruta").value("/api/v1/pacientes/" + PACIENTE_ID + "/notas"));
    }

    @Test
    @DisplayName("GET del expediente con una fecha mal formada responde 400 sin llegar al service")
    void listarPorPaciente_shouldReturn400_whenTheDateIsMalformed() throws Exception {
        perform(get("/api/v1/pacientes/{pacienteId}/notas", PACIENTE_ID)
                        .param("desde", "no-es-una-fecha")
                        .param("hasta", HASTA), TOKEN_MEDICO)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400));
        verifyNoInteractions(notaConsultaService);
    }

    // ------------------------------------------------------------------
    // Matriz de las siete celdas
    // ------------------------------------------------------------------

    @Test
    @DisplayName("RECEPCIONISTA recibe 403 en las cuatro escrituras y en las tres lecturas del expediente")
    void lasSieteRutas_shouldReturn403_whenTheRoleIsRecepcionista() throws Exception {
        afirmar403DeRol(post("/api/v1/citas/{citaId}/notas", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ALTA), TOKEN_RECEPCIONISTA,
                "/api/v1/citas/" + CITA_ID + "/notas");
        afirmar403DeRol(get("/api/v1/citas/{citaId}/notas", CITA_ID), TOKEN_RECEPCIONISTA,
                "/api/v1/citas/" + CITA_ID + "/notas");
        afirmar403DeRol(get("/api/v1/notas/{id}", NOTA_ID), TOKEN_RECEPCIONISTA,
                "/api/v1/notas/" + NOTA_ID);
        afirmar403DeRol(get("/api/v1/pacientes/{pacienteId}/notas", PACIENTE_ID)
                        .param("desde", DESDE).param("hasta", HASTA), TOKEN_RECEPCIONISTA,
                "/api/v1/pacientes/" + PACIENTE_ID + "/notas");
        afirmar403DeRol(put("/api/v1/notas/{id}", NOTA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_EDICION), TOKEN_RECEPCIONISTA,
                "/api/v1/notas/" + NOTA_ID);
        afirmar403DeRol(post("/api/v1/notas/{id}/cerrar", NOTA_ID), TOKEN_RECEPCIONISTA,
                "/api/v1/notas/" + NOTA_ID + "/cerrar");
        afirmar403DeRol(post("/api/v1/notas/{id}/correcciones", NOTA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ALTA), TOKEN_RECEPCIONISTA,
                "/api/v1/notas/" + NOTA_ID + "/correcciones");
        verifyNoInteractions(notaConsultaService);
    }

    @Test
    @DisplayName("PACIENTE recibe 403 en las siete rutas del expediente")
    void lasSieteRutas_shouldReturn403_whenTheRoleIsPaciente() throws Exception {
        afirmar403DeRol(post("/api/v1/citas/{citaId}/notas", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ALTA), TOKEN_PACIENTE,
                "/api/v1/citas/" + CITA_ID + "/notas");
        afirmar403DeRol(get("/api/v1/citas/{citaId}/notas", CITA_ID), TOKEN_PACIENTE,
                "/api/v1/citas/" + CITA_ID + "/notas");
        afirmar403DeRol(get("/api/v1/notas/{id}", NOTA_ID), TOKEN_PACIENTE,
                "/api/v1/notas/" + NOTA_ID);
        afirmar403DeRol(get("/api/v1/pacientes/{pacienteId}/notas", PACIENTE_ID)
                        .param("desde", DESDE).param("hasta", HASTA), TOKEN_PACIENTE,
                "/api/v1/pacientes/" + PACIENTE_ID + "/notas");
        afirmar403DeRol(put("/api/v1/notas/{id}", NOTA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_EDICION), TOKEN_PACIENTE, "/api/v1/notas/" + NOTA_ID);
        afirmar403DeRol(post("/api/v1/notas/{id}/cerrar", NOTA_ID), TOKEN_PACIENTE,
                "/api/v1/notas/" + NOTA_ID + "/cerrar");
        afirmar403DeRol(post("/api/v1/notas/{id}/correcciones", NOTA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ALTA), TOKEN_PACIENTE,
                "/api/v1/notas/" + NOTA_ID + "/correcciones");
        verifyNoInteractions(notaConsultaService);
    }

    @Test
    @DisplayName("ADMIN recibe 403 en las cuatro escrituras y en las tres lecturas del expediente")
    void lasSieteRutas_shouldReturn403_whenTheRoleIsAdmin() throws Exception {
        afirmar403DeRol(post("/api/v1/citas/{citaId}/notas", CITA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ALTA), TOKEN_ADMIN,
                "/api/v1/citas/" + CITA_ID + "/notas");
        afirmar403DeRol(get("/api/v1/citas/{citaId}/notas", CITA_ID), TOKEN_ADMIN,
                "/api/v1/citas/" + CITA_ID + "/notas");
        afirmar403DeRol(get("/api/v1/notas/{id}", NOTA_ID), TOKEN_ADMIN,
                "/api/v1/notas/" + NOTA_ID);
        afirmar403DeRol(get("/api/v1/pacientes/{pacienteId}/notas", PACIENTE_ID)
                        .param("desde", DESDE).param("hasta", HASTA), TOKEN_ADMIN,
                "/api/v1/pacientes/" + PACIENTE_ID + "/notas");
        afirmar403DeRol(put("/api/v1/notas/{id}", NOTA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_EDICION), TOKEN_ADMIN, "/api/v1/notas/" + NOTA_ID);
        afirmar403DeRol(post("/api/v1/notas/{id}/cerrar", NOTA_ID), TOKEN_ADMIN,
                "/api/v1/notas/" + NOTA_ID + "/cerrar");
        afirmar403DeRol(post("/api/v1/notas/{id}/correcciones", NOTA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ALTA), TOKEN_ADMIN,
                "/api/v1/notas/" + NOTA_ID + "/correcciones");
        verifyNoInteractions(notaConsultaService);
    }

    // ------------------------------------------------------------------
    // Utilidades
    // ------------------------------------------------------------------

    /**
     * Afirma que el actor que recibió el service es exactamente el del token: el mismo usuario del claim
     * {@code sub}, el mismo tenant y el mismo rol.
     *
     * @param actor actor capturado de la llamada al service
     * @param rol   rol esperado, el del token de la petición
     */
    private static void afirmarActor(AuthenticatedUser actor, String rol) {
        assertThat(actor.id()).isEqualTo(USUARIO_ID);
        assertThat(actor.tenantId()).isEqualTo(TENANT_ID);
        assertThat(actor.role()).isEqualTo(rol);
    }

    /**
     * Construye la representación de salida que devolvería el service.
     *
     * @param id            identificador de la nota
     * @param correccionDe  identificador de la nota corregida, o {@code null} si es la original
     * @return la respuesta con los veintiún campos del contrato
     */
    private static NotaConsultaResponse respuesta(UUID id, UUID correccionDe) {
        return new NotaConsultaResponse(id, CITA_ID, PACIENTE_ID, MEDICO_ID, USUARIO_ID, NOMBRE_AUTOR,
                CONTENIDO, null, null, null, null, null, null, null, null, null, DIAGNOSTICO,
                TRATAMIENTO, null, correccionDe, OffsetDateTime.parse(CREACION));
    }

    /**
     * Construye la nota ya editada: el contenido es el nuevo y el resto de la fila no cambia.
     *
     * @param id identificador de la nota
     * @return la respuesta de un borrador editado
     */
    private static NotaConsultaResponse editada(UUID id) {
        return new NotaConsultaResponse(id, CITA_ID, PACIENTE_ID, MEDICO_ID, USUARIO_ID, NOMBRE_AUTOR,
                CONTENIDO_NUEVO, null, null, null, null, null, null, null, null, null, DIAGNOSTICO,
                TRATAMIENTO, null, null, OffsetDateTime.parse(CREACION));
    }

    /**
     * Construye la nota cerrada: el contenido queda como se escribió y la marca de cierre es la del servidor.
     *
     * @param id identificador de la nota
     * @return la respuesta de una nota cerrada
     */
    private static NotaConsultaResponse cerrada(UUID id) {
        return new NotaConsultaResponse(id, CITA_ID, PACIENTE_ID, MEDICO_ID, USUARIO_ID, NOMBRE_AUTOR,
                CONTENIDO, null, null, null, null, null, null, null, null, null, DIAGNOSTICO,
                TRATAMIENTO, OffsetDateTime.parse(CIERRE), null, OffsetDateTime.parse(CREACION));
    }

    /**
     * Publica la clave pública de prueba y los claims esperados para que el filtro JWT acepte los tokens de
     * esta clase.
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
     * Afirma el contrato completo del {@code 403} de la API para un rol sin celda en la matriz.
     *
     * @param peticion petición a ejecutar
     * @param token    token del rol que se quiere ejercer
     * @param ruta     ruta esperada en el campo {@code ruta} del cuerpo
     * @throws Exception si una aserción de MockMvc falla
     */
    private void afirmar403DeRol(MockHttpServletRequestBuilder peticion, String token, String ruta)
            throws Exception {
        perform(peticion, token)
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.mensaje").value(SecurityErrorResponder.MENSAJE_ACCESO_DENEGADO))
                .andExpect(jsonPath("$.ruta").value(ruta));
    }
}
