package com.intoglobe.clinicas.controller;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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

import com.intoglobe.clinicas.dto.response.CandidatoAPurgaResponse;
import com.intoglobe.clinicas.security.AuthenticatedUser;
import com.intoglobe.clinicas.security.ClaveRsaDePrueba;
import com.intoglobe.clinicas.security.SecurityConfig;
import com.intoglobe.clinicas.security.SecurityErrorResponder;
import com.intoglobe.clinicas.service.RetencionService;

import org.springframework.beans.factory.annotation.Autowired;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pruebas MVC del contrato HTTP de {@link RetencionController}.
 *
 * <p>Rebanada web pura, con {@link SecurityConfig} importada para ejercer la cadena de filtros real,
 * igual que {@code PrescripcionControllerTest}. La ruta es exclusiva de {@code ADMIN} —a diferencia
 * del resto del expediente, que es exclusivo de {@code MEDICO}—, porque decidir qué hacer con un
 * expediente vencido es una operación administrativa, no clínica.</p>
 */
@WebMvcTest(RetencionController.class)
@ActiveProfiles("test")
@Import(SecurityConfig.class)
class RetencionControllerTest {

    private static final UUID TENANT_ID = UUID.fromString("3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90");
    private static final UUID PACIENTE_ID = UUID.fromString("2b4d6f80-1a3c-4e59-9f21-7c8b5a4d3e2f");
    private static final String NOMBRE_PACIENTE = "Paciente con expediente vencido";
    private static final String ULTIMA_ACTIVIDAD = "2019-12-15T11:20:00-06:00";

    private static final String TOKEN_ADMIN = ClaveRsaDePrueba.tokenPara("ADMIN", TENANT_ID);
    private static final String TOKEN_MEDICO = ClaveRsaDePrueba.tokenPara("MEDICO", TENANT_ID);
    private static final String TOKEN_RECEPCIONISTA =
            ClaveRsaDePrueba.tokenPara("RECEPCIONISTA", TENANT_ID);
    private static final String TOKEN_PACIENTE = ClaveRsaDePrueba.tokenPara("PACIENTE", TENANT_ID);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RetencionService retencionService;

    @Test
    @DisplayName("GET devuelve 200 con los candidatos a purga")
    void candidatosAPurga_shouldReturn200WithTheList() throws Exception {
        when(retencionService.candidatosAPurga(any(AuthenticatedUser.class)))
                .thenReturn(List.of(respuesta()));

        perform(get("/api/v1/retencion/candidatos-a-purga"), TOKEN_ADMIN)
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$[0].pacienteId").value(PACIENTE_ID.toString()))
                .andExpect(jsonPath("$[0].nombrePaciente").value(NOMBRE_PACIENTE));
    }

    @Test
    @DisplayName("MEDICO recibe 403: la retención es administrativa, no clínica")
    void candidatosAPurga_shouldReturn403_whenTheRoleIsMedico() throws Exception {
        afirmar403(TOKEN_MEDICO);
    }

    @Test
    @DisplayName("RECEPCIONISTA recibe 403")
    void candidatosAPurga_shouldReturn403_whenTheRoleIsRecepcionista() throws Exception {
        afirmar403(TOKEN_RECEPCIONISTA);
    }

    @Test
    @DisplayName("PACIENTE recibe 403")
    void candidatosAPurga_shouldReturn403_whenTheRoleIsPaciente() throws Exception {
        afirmar403(TOKEN_PACIENTE);
    }

    private void afirmar403(String token) throws Exception {
        perform(get("/api/v1/retencion/candidatos-a-purga"), token)
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value(403))
                .andExpect(jsonPath("$.mensaje").value(SecurityErrorResponder.MENSAJE_ACCESO_DENEGADO));
    }

    private static CandidatoAPurgaResponse respuesta() {
        return new CandidatoAPurgaResponse(PACIENTE_ID, NOMBRE_PACIENTE,
                OffsetDateTime.parse(ULTIMA_ACTIVIDAD));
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
}
