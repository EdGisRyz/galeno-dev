package com.intoglobe.clinicas.controller;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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

import com.intoglobe.clinicas.dto.response.Cie10Response;
import com.intoglobe.clinicas.security.ClaveRsaDePrueba;
import com.intoglobe.clinicas.security.SecurityConfig;
import com.intoglobe.clinicas.security.SecurityErrorResponder;
import com.intoglobe.clinicas.service.Cie10Service;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pruebas MVC del contrato HTTP de {@link Cie10Controller}: lectura de un catálogo de referencia, sin
 * organización en el path, exclusiva de {@code MEDICO} —el mismo rol que escribe el diagnóstico—.
 */
@WebMvcTest(Cie10Controller.class)
@ActiveProfiles("test")
@Import(SecurityConfig.class)
class Cie10ControllerTest {

    private static final UUID TENANT_ID = UUID.fromString("3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90");

    private static final String TERMINO = "lumbalgia";
    private static final String CODIGO = "M54.5";
    private static final String DESCRIPCION = "Lumbalgia mecánica";

    private static final String TOKEN_MEDICO = ClaveRsaDePrueba.tokenPara("MEDICO", TENANT_ID);
    private static final String TOKEN_ADMIN = ClaveRsaDePrueba.tokenPara("ADMIN", TENANT_ID);
    private static final String TOKEN_RECEPCIONISTA =
            ClaveRsaDePrueba.tokenPara("RECEPCIONISTA", TENANT_ID);
    private static final String TOKEN_PACIENTE = ClaveRsaDePrueba.tokenPara("PACIENTE", TENANT_ID);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private Cie10Service cie10Service;

    @Test
    @DisplayName("GET /buscar devuelve 200 con los códigos que coinciden")
    void buscar_shouldReturn200WithTheMatches() throws Exception {
        when(cie10Service.buscar(TERMINO)).thenReturn(List.of(new Cie10Response(CODIGO, DESCRIPCION)));

        perform(get("/api/v1/cie10/buscar").param("q", TERMINO), TOKEN_MEDICO)
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].codigo").value(CODIGO))
                .andExpect(jsonPath("$[0].descripcion").value(DESCRIPCION));
    }

    @Test
    @DisplayName("GET /buscar sin resultados devuelve 200 con un arreglo vacío")
    void buscar_shouldReturn200WithAnEmptyArray_whenNothingMatches() throws Exception {
        when(cie10Service.buscar(TERMINO)).thenReturn(List.of());

        perform(get("/api/v1/cie10/buscar").param("q", TERMINO), TOKEN_MEDICO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("GET /buscar sin el parámetro q responde 400 sin llegar al service")
    void buscar_shouldReturn400_whenTheQueryParamIsMissing() throws Exception {
        perform(get("/api/v1/cie10/buscar"), TOKEN_MEDICO)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value("El parámetro 'q' es obligatorio"))
                .andExpect(jsonPath("$.ruta").value("/api/v1/cie10/buscar"));
        verifyNoInteractions(cie10Service);
    }

    @Test
    @DisplayName("ADMIN recibe 403 en la búsqueda del catálogo")
    void buscar_shouldReturn403_whenTheRoleIsAdmin() throws Exception {
        afirmar403DeRol(TOKEN_ADMIN);
    }

    @Test
    @DisplayName("RECEPCIONISTA recibe 403 en la búsqueda del catálogo")
    void buscar_shouldReturn403_whenTheRoleIsRecepcionista() throws Exception {
        afirmar403DeRol(TOKEN_RECEPCIONISTA);
    }

    @Test
    @DisplayName("PACIENTE recibe 403 en la búsqueda del catálogo")
    void buscar_shouldReturn403_whenTheRoleIsPaciente() throws Exception {
        afirmar403DeRol(TOKEN_PACIENTE);
    }

    // ------------------------------------------------------------------
    // Utilidades
    // ------------------------------------------------------------------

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

    private void afirmar403DeRol(String token) throws Exception {
        perform(get("/api/v1/cie10/buscar").param("q", TERMINO), token)
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value(403))
                .andExpect(jsonPath("$.mensaje").value(SecurityErrorResponder.MENSAJE_ACCESO_DENEGADO));
        verifyNoInteractions(cie10Service);
    }
}
