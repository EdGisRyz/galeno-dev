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

import com.intoglobe.clinicas.dto.request.PrescripcionRequest;
import com.intoglobe.clinicas.dto.response.PrescripcionResponse;
import com.intoglobe.clinicas.exception.NotaDeOtroMedicoException;
import com.intoglobe.clinicas.exception.PrescripcionSobreNotaNoEditableException;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.security.AuthenticatedUser;
import com.intoglobe.clinicas.security.ClaveRsaDePrueba;
import com.intoglobe.clinicas.security.SecurityConfig;
import com.intoglobe.clinicas.security.SecurityErrorResponder;
import com.intoglobe.clinicas.service.PrescripcionService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pruebas MVC del contrato HTTP de {@link PrescripcionController}.
 *
 * <p>Rebanada web pura, con {@link SecurityConfig} importada para ejercer la cadena de filtros real,
 * igual que {@code HistoriaClinicaControllerTest}. Las cuatro rutas son exclusivas de {@code MEDICO}.</p>
 */
@WebMvcTest(PrescripcionController.class)
@ActiveProfiles("test")
@Import(SecurityConfig.class)
class PrescripcionControllerTest {

    private static final UUID TENANT_ID = UUID.fromString("3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90");
    private static final UUID NOTA_ID = UUID.fromString("2b4d6f80-1a3c-4e59-9f21-7c8b5a4d3e2f");
    private static final UUID PRESCRIPCION_ID =
            UUID.fromString("7c1d2e3f-4a5b-4c6d-8e9f-0a1b2c3d4e5f");

    private static final String MEDICAMENTO = "Naproxeno";
    private static final String DOSIS = "250 mg";
    private static final String FRECUENCIA = "Cada 12 horas";
    private static final String DURACION = "5 días";
    private static final String CREADA_EN = "2026-12-15T11:20:00-06:00";

    private static final String CUERPO_ALTA = """
            {"medicamento":"%s","dosis":"%s","frecuencia":"%s","duracion":"%s"}
            """.formatted(MEDICAMENTO, DOSIS, FRECUENCIA, DURACION);

    private static final String TOKEN_MEDICO = ClaveRsaDePrueba.tokenPara("MEDICO", TENANT_ID);
    private static final String TOKEN_ADMIN = ClaveRsaDePrueba.tokenPara("ADMIN", TENANT_ID);
    private static final String TOKEN_RECEPCIONISTA =
            ClaveRsaDePrueba.tokenPara("RECEPCIONISTA", TENANT_ID);
    private static final String TOKEN_PACIENTE = ClaveRsaDePrueba.tokenPara("PACIENTE", TENANT_ID);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PrescripcionService prescripcionService;

    @Test
    @DisplayName("POST devuelve 201 con el medicamento creado y su Location")
    void crear_shouldReturn201WithTheLocation() throws Exception {
        when(prescripcionService.crear(eq(NOTA_ID), any(AuthenticatedUser.class),
                any(PrescripcionRequest.class))).thenReturn(respuesta());

        perform(post("/api/v1/notas/{notaId}/prescripciones", NOTA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ALTA), TOKEN_MEDICO)
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        "/api/v1/prescripciones/" + PRESCRIPCION_ID))
                .andExpect(jsonPath("$.medicamento").value(MEDICAMENTO))
                .andExpect(jsonPath("$.activo").value(true));

        var peticion = ArgumentCaptor.forClass(PrescripcionRequest.class);
        verify(prescripcionService).crear(eq(NOTA_ID), any(AuthenticatedUser.class),
                peticion.capture());
        assertThat(peticion.getValue().medicamento()).isEqualTo(MEDICAMENTO);
    }

    @Test
    @DisplayName("POST sobre la nota de otro médico responde 403")
    void crear_shouldReturn403_whenTheNotaIsFromAnotherDoctor() throws Exception {
        when(prescripcionService.crear(eq(NOTA_ID), any(AuthenticatedUser.class),
                any(PrescripcionRequest.class)))
                .thenThrow(NotaDeOtroMedicoException.porCitaDeOtroMedico());

        perform(post("/api/v1/notas/{notaId}/prescripciones", NOTA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ALTA), TOKEN_MEDICO)
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST sobre una nota cerrada responde 409")
    void crear_shouldReturn409_whenTheNotaIsClosed() throws Exception {
        when(prescripcionService.crear(eq(NOTA_ID), any(AuthenticatedUser.class),
                any(PrescripcionRequest.class)))
                .thenThrow(PrescripcionSobreNotaNoEditableException.porNotaCerrada());

        perform(post("/api/v1/notas/{notaId}/prescripciones", NOTA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ALTA), TOKEN_MEDICO)
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("POST con el medicamento en blanco responde 400 sin llegar al service")
    void crear_shouldReturn400_whenMedicamentoIsBlank() throws Exception {
        perform(post("/api/v1/notas/{notaId}/prescripciones", NOTA_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"medicamento":"","dosis":"%s","frecuencia":"%s","duracion":"%s"}
                                """.formatted(DOSIS, FRECUENCIA, DURACION)), TOKEN_MEDICO)
                .andExpect(status().isBadRequest());
        verifyNoInteractions(prescripcionService);
    }

    @Test
    @DisplayName("GET devuelve 200 con los medicamentos de la nota")
    void listarPorNota_shouldReturn200WithTheList() throws Exception {
        when(prescripcionService.listarPorNota(eq(NOTA_ID), any(AuthenticatedUser.class)))
                .thenReturn(List.of(respuesta()));

        perform(get("/api/v1/notas/{notaId}/prescripciones", NOTA_ID), TOKEN_MEDICO)
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$[0].medicamento").value(MEDICAMENTO));
    }

    @Test
    @DisplayName("GET de la nota de otra organización responde 404")
    void listarPorNota_shouldReturn404_whenTheNotaIsFromAnotherOrganization() throws Exception {
        when(prescripcionService.listarPorNota(eq(NOTA_ID), any(AuthenticatedUser.class)))
                .thenThrow(new ResourceNotFoundException("NotaConsulta", NOTA_ID));

        perform(get("/api/v1/notas/{notaId}/prescripciones", NOTA_ID), TOKEN_MEDICO)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value(404));
    }

    @Test
    @DisplayName("POST suspender devuelve 204 sin cuerpo")
    void suspender_shouldReturn204WithoutBody() throws Exception {
        doNothing().when(prescripcionService).suspender(eq(PRESCRIPCION_ID),
                any(AuthenticatedUser.class));

        perform(post("/api/v1/prescripciones/{id}/suspender", PRESCRIPCION_ID), TOKEN_MEDICO)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        verify(prescripcionService).suspender(eq(PRESCRIPCION_ID), any(AuthenticatedUser.class));
    }

    @Test
    @DisplayName("POST reactivar devuelve 204 sin cuerpo")
    void reactivar_shouldReturn204WithoutBody() throws Exception {
        doNothing().when(prescripcionService).reactivar(eq(PRESCRIPCION_ID),
                any(AuthenticatedUser.class));

        perform(post("/api/v1/prescripciones/{id}/reactivar", PRESCRIPCION_ID), TOKEN_MEDICO)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        verify(prescripcionService).reactivar(eq(PRESCRIPCION_ID), any(AuthenticatedUser.class));
    }

    @Test
    @DisplayName("GET con un UUID de path malformado responde 400 sin llegar al service")
    void listarPorNota_shouldReturn400_whenTheIdIsNotAUuid() throws Exception {
        perform(get("/api/v1/notas/{notaId}/prescripciones", "no-es-un-uuid"), TOKEN_MEDICO)
                .andExpect(status().isBadRequest());
        verifyNoInteractions(prescripcionService);
    }

    @Test
    @DisplayName("ADMIN recibe 403 en las cuatro rutas de la receta")
    void lasCuatroRutas_shouldReturn403_whenTheRoleIsAdmin() throws Exception {
        afirmar403DeTodasLasRutas(TOKEN_ADMIN);
    }

    @Test
    @DisplayName("RECEPCIONISTA recibe 403 en las cuatro rutas de la receta")
    void lasCuatroRutas_shouldReturn403_whenTheRoleIsRecepcionista() throws Exception {
        afirmar403DeTodasLasRutas(TOKEN_RECEPCIONISTA);
    }

    @Test
    @DisplayName("PACIENTE recibe 403 en las cuatro rutas de la receta")
    void lasCuatroRutas_shouldReturn403_whenTheRoleIsPaciente() throws Exception {
        afirmar403DeTodasLasRutas(TOKEN_PACIENTE);
    }

    // ------------------------------------------------------------------
    // Utilidades
    // ------------------------------------------------------------------

    private void afirmar403DeTodasLasRutas(String token) throws Exception {
        afirmar403DeRol(post("/api/v1/notas/{notaId}/prescripciones", NOTA_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_ALTA), token);
        afirmar403DeRol(get("/api/v1/notas/{notaId}/prescripciones", NOTA_ID), token);
        afirmar403DeRol(post("/api/v1/prescripciones/{id}/suspender", PRESCRIPCION_ID), token);
        afirmar403DeRol(post("/api/v1/prescripciones/{id}/reactivar", PRESCRIPCION_ID), token);
        verifyNoInteractions(prescripcionService);
    }

    private static PrescripcionResponse respuesta() {
        return new PrescripcionResponse(PRESCRIPCION_ID, NOTA_ID, MEDICAMENTO, null, DOSIS, null,
                FRECUENCIA, DURACION, null, true, OffsetDateTime.parse(CREADA_EN));
    }

    @DynamicPropertySource
    static void inyectarClavePublicaDePrueba(DynamicPropertyRegistry registro) {
        registro.add("auth.public.key", () -> ClaveRsaDePrueba.CLAVE_PUBLICA_BASE64);
        registro.add("auth.issuer", () -> ClaveRsaDePrueba.EMISOR);
        registro.add("auth.audience", () -> ClaveRsaDePrueba.AUDIENCIA);
    }

    private ResultActions perform(MockHttpServletRequestBuilder peticion, String token)
            throws Exception {
        return mockMvc.perform(peticion.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private void afirmar403DeRol(MockHttpServletRequestBuilder peticion, String token) throws Exception {
        perform(peticion, token)
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value(403))
                .andExpect(jsonPath("$.mensaje").value(SecurityErrorResponder.MENSAJE_ACCESO_DENEGADO));
    }
}
