package com.intoglobe.clinicas.controller;

import java.time.OffsetDateTime;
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

import com.intoglobe.clinicas.dto.request.HistoriaClinicaRequest;
import com.intoglobe.clinicas.dto.response.HistoriaClinicaResponse;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.security.AuthenticatedUser;
import com.intoglobe.clinicas.security.ClaveRsaDePrueba;
import com.intoglobe.clinicas.security.SecurityConfig;
import com.intoglobe.clinicas.security.SecurityErrorResponder;
import com.intoglobe.clinicas.service.HistoriaClinicaService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pruebas MVC del contrato HTTP de {@link HistoriaClinicaController}.
 *
 * <p>Rebanada web pura, con {@link SecurityConfig} importada para ejercer la cadena de filtros real:
 * cada petición se autentica con un token Bearer RS256 firmado con el par que {@link ClaveRsaDePrueba}
 * genera en memoria, igual que {@code NotaConsultaControllerTest}. Las dos celdas —lectura y
 * escritura— son exclusivas de {@code MEDICO}, el mismo criterio que el expediente.</p>
 */
@WebMvcTest(HistoriaClinicaController.class)
@ActiveProfiles("test")
@Import(SecurityConfig.class)
class HistoriaClinicaControllerTest {

    private static final UUID TENANT_ID = UUID.fromString("3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90");
    private static final UUID PACIENTE_ID = UUID.fromString("0c9f8a1b-2d3e-4f56-8a9b-1c2d3e4f5a6b");
    private static final UUID USUARIO_ID = UUID.fromString(ClaveRsaDePrueba.ID_USUARIO);

    private static final String HEREDOFAMILIARES = "Madre con diabetes mellitus tipo 2";
    private static final String PATOLOGICOS = "Apendicectomía en 2018";
    private static final String NO_PATOLOGICOS = "Alérgico a la penicilina";
    private static final String ACTUALIZADA_EN = "2026-12-15T11:20:00-06:00";

    private static final String CUERPO_EDICION = """
            {"antecedentesHeredofamiliares":"%s","antecedentesPersonalesPatologicos":"%s","antecedentesPersonalesNoPatologicos":"%s"}
            """.formatted(HEREDOFAMILIARES, PATOLOGICOS, NO_PATOLOGICOS);

    private static final String TOKEN_MEDICO = ClaveRsaDePrueba.tokenPara("MEDICO", TENANT_ID);
    private static final String TOKEN_ADMIN = ClaveRsaDePrueba.tokenPara("ADMIN", TENANT_ID);
    private static final String TOKEN_RECEPCIONISTA =
            ClaveRsaDePrueba.tokenPara("RECEPCIONISTA", TENANT_ID);
    private static final String TOKEN_PACIENTE = ClaveRsaDePrueba.tokenPara("PACIENTE", TENANT_ID);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private HistoriaClinicaService historiaClinicaService;

    @Test
    @DisplayName("GET devuelve 200 con los antecedentes del paciente")
    void buscarPorPaciente_shouldReturn200WithTheBody() throws Exception {
        when(historiaClinicaService.buscarPorPaciente(eq(PACIENTE_ID), any(AuthenticatedUser.class)))
                .thenReturn(respuesta());

        perform(get("/api/v1/pacientes/{pacienteId}/historia-clinica", PACIENTE_ID), TOKEN_MEDICO)
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.pacienteId").value(PACIENTE_ID.toString()))
                .andExpect(jsonPath("$.antecedentesHeredofamiliares").value(HEREDOFAMILIARES))
                .andExpect(jsonPath("$.antecedentesPersonalesPatologicos").value(PATOLOGICOS))
                .andExpect(jsonPath("$.antecedentesPersonalesNoPatologicos").value(NO_PATOLOGICOS))
                .andExpect(jsonPath("$.autorId").value(USUARIO_ID.toString()))
                .andExpect(jsonPath("$.actualizadaEn").value(ACTUALIZADA_EN));

        var actor = ArgumentCaptor.forClass(AuthenticatedUser.class);
        verify(historiaClinicaService).buscarPorPaciente(eq(PACIENTE_ID), actor.capture());
        afirmarActor(actor.getValue(), "MEDICO");
    }

    @Test
    @DisplayName("GET antes de la primera edición devuelve 200 con los tres campos en null")
    void buscarPorPaciente_shouldReturn200WithNullFieldsBeforeTheFirstEdit() throws Exception {
        when(historiaClinicaService.buscarPorPaciente(eq(PACIENTE_ID), any(AuthenticatedUser.class)))
                .thenReturn(new HistoriaClinicaResponse(PACIENTE_ID, null, null, null, null, null));

        perform(get("/api/v1/pacientes/{pacienteId}/historia-clinica", PACIENTE_ID), TOKEN_MEDICO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pacienteId").value(PACIENTE_ID.toString()))
                .andExpect(jsonPath("$.antecedentesHeredofamiliares").isEmpty())
                .andExpect(jsonPath("$.antecedentesPersonalesPatologicos").isEmpty())
                .andExpect(jsonPath("$.antecedentesPersonalesNoPatologicos").isEmpty())
                .andExpect(jsonPath("$.autorId").isEmpty())
                .andExpect(jsonPath("$.actualizadaEn").isEmpty());
    }

    @Test
    @DisplayName("PUT devuelve 200 con los antecedentes reescritos")
    void actualizar_shouldReturn200WithTheUpdatedBody() throws Exception {
        when(historiaClinicaService.actualizar(eq(PACIENTE_ID), any(AuthenticatedUser.class),
                any(HistoriaClinicaRequest.class))).thenReturn(respuesta());

        perform(put("/api/v1/pacientes/{pacienteId}/historia-clinica", PACIENTE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_EDICION), TOKEN_MEDICO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.antecedentesHeredofamiliares").value(HEREDOFAMILIARES));

        var peticion = ArgumentCaptor.forClass(HistoriaClinicaRequest.class);
        verify(historiaClinicaService).actualizar(eq(PACIENTE_ID), any(AuthenticatedUser.class),
                peticion.capture());
        assertThat(peticion.getValue().antecedentesHeredofamiliares()).isEqualTo(HEREDOFAMILIARES);
    }

    @Test
    @DisplayName("GET de un paciente de otra organización responde 404")
    void buscarPorPaciente_shouldReturn404_whenThePacienteIsFromAnotherOrganization() throws Exception {
        when(historiaClinicaService.buscarPorPaciente(eq(PACIENTE_ID), any(AuthenticatedUser.class)))
                .thenThrow(new ResourceNotFoundException("Paciente", PACIENTE_ID));

        perform(get("/api/v1/pacientes/{pacienteId}/historia-clinica", PACIENTE_ID), TOKEN_MEDICO)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value(404))
                .andExpect(jsonPath("$.ruta")
                        .value("/api/v1/pacientes/" + PACIENTE_ID + "/historia-clinica"));
    }

    @Test
    @DisplayName("GET con un UUID de path malformado responde 400 sin llegar al service")
    void buscarPorPaciente_shouldReturn400_whenTheIdIsNotAUuid() throws Exception {
        perform(get("/api/v1/pacientes/{pacienteId}/historia-clinica", "no-es-un-uuid"), TOKEN_MEDICO)
                .andExpect(status().isBadRequest());
        verifyNoInteractions(historiaClinicaService);
    }

    @Test
    @DisplayName("ADMIN recibe 403 en las dos rutas de los antecedentes")
    void lasDosRutas_shouldReturn403_whenTheRoleIsAdmin() throws Exception {
        afirmar403DeRol(get("/api/v1/pacientes/{pacienteId}/historia-clinica", PACIENTE_ID),
                TOKEN_ADMIN);
        afirmar403DeRol(put("/api/v1/pacientes/{pacienteId}/historia-clinica", PACIENTE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_EDICION), TOKEN_ADMIN);
        verifyNoInteractions(historiaClinicaService);
    }

    @Test
    @DisplayName("RECEPCIONISTA recibe 403 en las dos rutas de los antecedentes")
    void lasDosRutas_shouldReturn403_whenTheRoleIsRecepcionista() throws Exception {
        afirmar403DeRol(get("/api/v1/pacientes/{pacienteId}/historia-clinica", PACIENTE_ID),
                TOKEN_RECEPCIONISTA);
        afirmar403DeRol(put("/api/v1/pacientes/{pacienteId}/historia-clinica", PACIENTE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_EDICION), TOKEN_RECEPCIONISTA);
        verifyNoInteractions(historiaClinicaService);
    }

    @Test
    @DisplayName("PACIENTE recibe 403 en las dos rutas de los antecedentes")
    void lasDosRutas_shouldReturn403_whenTheRoleIsPaciente() throws Exception {
        afirmar403DeRol(get("/api/v1/pacientes/{pacienteId}/historia-clinica", PACIENTE_ID),
                TOKEN_PACIENTE);
        afirmar403DeRol(put("/api/v1/pacientes/{pacienteId}/historia-clinica", PACIENTE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_EDICION), TOKEN_PACIENTE);
        verifyNoInteractions(historiaClinicaService);
    }

    // ------------------------------------------------------------------
    // Utilidades
    // ------------------------------------------------------------------

    private static void afirmarActor(AuthenticatedUser actor, String rol) {
        assertThat(actor.id()).isEqualTo(USUARIO_ID);
        assertThat(actor.tenantId()).isEqualTo(TENANT_ID);
        assertThat(actor.role()).isEqualTo(rol);
    }

    private static HistoriaClinicaResponse respuesta() {
        return new HistoriaClinicaResponse(PACIENTE_ID, HEREDOFAMILIARES, PATOLOGICOS, NO_PATOLOGICOS,
                USUARIO_ID, OffsetDateTime.parse(ACTUALIZADA_EN));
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
