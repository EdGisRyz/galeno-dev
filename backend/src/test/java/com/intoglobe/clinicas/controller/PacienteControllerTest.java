package com.intoglobe.clinicas.controller;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.intoglobe.clinicas.dto.request.PacienteRequest;
import com.intoglobe.clinicas.dto.response.PacienteResponse;
import com.intoglobe.clinicas.exception.CurpDuplicadaEnOrganizacionException;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.integracion.audit.ActorDeLaPeticion;
import com.intoglobe.clinicas.paginacion.ConfiguracionDePaginacion;
import com.intoglobe.clinicas.paginacion.Pagina;
import com.intoglobe.clinicas.paginacion.PeticionDePagina;
import com.intoglobe.clinicas.paginacion.PeticionDePaginaInvalidaException;
import com.intoglobe.clinicas.security.ClaveRsaDePrueba;
import com.intoglobe.clinicas.security.SecurityConfig;
import com.intoglobe.clinicas.security.SecurityErrorResponder;
import com.intoglobe.clinicas.service.PacienteService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pruebas MVC del contrato HTTP de {@link PacienteController}.
 *
 * <p>Rebanada web pura: no hay base de datos y el service se simula con
 * {@code @MockitoBean}. Se importa explícitamente {@link SecurityConfig} para ejercer el
 * contrato a través de la cadena de filtros real, igual que los tests MVC de los módulos
 * 02, 03 y 04: cada petición se autentica con un token Bearer RS256 de verdad, firmado con
 * el par que {@link ClaveRsaDePrueba} genera en memoria y publicado a la cadena con
 * {@link DynamicPropertySource}. No se usan post-procesadores de seguridad,
 * {@code addFilters=false}, {@code permitAll} de prueba ni usuarios simulados, así que el
 * filtro JWT, la matriz de autorización, el entry point, el manejador de denegación y el
 * contrato de error siguen siendo los de producción.</p>
 *
 * <p>Los {@code 404} —organización inexistente y paciente inexistente o de otra
 * organización— los produce {@code PacienteService} y los traduce el
 * {@code GlobalExceptionHandler}; el {@code 403} de la organización del path distinta del
 * tenant del token también nace en el service, como {@link AccessDeniedException}, y el
 * traductor lo publica con el mismo cuerpo que el 403 de la cadena. Estas pruebas fijan ese
 * acuerdo extremo a extremo y por eso afirman el cuerpo {@code ErrorResponse}. El
 * acotamiento por tenant se prueba con la base en {@code PacienteServiceTest}; aquí se fija
 * la mitad que le toca al controller:
 * que propaga el {@code organizacionId} del path <em>y</em> el {@code tenantId} del claim
 * tal como llegan, sin sustituir el uno por el otro. El actor que el controller entrega se
 * fija por valor con {@code eq(...)} —ver {@link #actorEsperado()}— en las seis operaciones, no
 * con un comodín de la clase: un comodín aceptaría cualquier usuario o cualquier tenant y
 * dejaría pasar justo el error que estas pruebas existen para atajar. Los {@code 400} de validación, JSON
 * mal formado y UUID de path inválido ocurren antes de llegar al service, así que ahí se
 * verifica explícitamente que el service no fue invocado.</p>
 *
 * <p>La cadena de filtros es la de producción, así que estas pruebas también fijan la
 * celda de rol de {@code SecurityConfig}: {@code ADMIN} alcanza las seis operaciones,
 * {@code MEDICO} solo las dos lecturas y {@code PACIENTE} ninguna —cae en las reglas
 * explícitas de {@code ADMIN} o en el fallback deny-by-default—. Si a la cadena le falta
 * una de esas reglas, los casos de rol fallan con {@code 403} y no con el código esperado:
 * es el síntoma exacto que dejó el módulo 04 mientras las celdas no existían.</p>
 */
@WebMvcTest(PacienteController.class)
@ActiveProfiles("test")
@Import({SecurityConfig.class, ConfiguracionDePaginacion.class})
class PacienteControllerTest {

    private static final UUID TENANT_ID = UUID.fromString("3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90");
    private static final UUID OTRA_ORGANIZACION_ID = UUID.fromString("7d2b1a9c-3e4f-4b6a-8c0d-1f2e3a4b5c6d");
    private static final UUID PACIENTE_ID = UUID.fromString("0c9f8a1b-2d3e-4f56-8a9b-1c2d3e4f5a6b");
    private static final UUID OTRO_PACIENTE_ID = UUID.fromString("1d0a9b2c-3e4f-4a5b-8c6d-7e8f9a0b1c2d");

    private static final String MENSAJE_ORGANIZACION_NO_ENCONTRADA =
            "No se encontró el recurso Organizacion con id: ";
    private static final String MENSAJE_PACIENTE_NO_ENCONTRADO =
            "No se encontró el recurso Paciente con id: " + PACIENTE_ID;
    private static final String MENSAJE_CUERPO_MAL_FORMADO =
            "El cuerpo de la petición no es válido o está mal formado";

    /** CURP canónica de ejemplo: 18 posiciones, cuatro letras, seis dígitos, sexo, estado, consonantes, homoclave y dígito. */
    private static final String CURP = "SASC850101MDFRRN01";

    /** Nombre de la restricción de unicidad de la CURP por organización (migración V8). */
    private static final String RESTRICCION_CURP = "paciente_organizacion_id_curp_key";
    private static final String MENSAJE_ID_INVALIDO =
            "El parámetro 'id' tiene un formato inválido";
    private static final String MENSAJE_ORGANIZACION_ID_INVALIDO =
            "El parámetro 'organizacionId' tiene un formato inválido";

    /**
     * Mensaje que el listado produce cuando el {@code sort} nombra un campo que no está en la lista
     * blanca de pacientes. El texto lo fija {@code PaginacionCatalogoDeOrdenTest}; aquí se usa para
     * afirmar que el {@code 400} llega al cliente con el cuerpo de la casa y no con el de Spring.
     */
    private static final String MENSAJE_SORT_NO_PERMITIDO =
            "El parámetro 'sort' no admite el campo 'password'. "
                    + "Los campos ordenables son: nombre, curp, id, createdAt";

    /** Mensaje del listado cuando la dirección de {@code sort} no es {@code asc} ni {@code desc}. */
    private static final String MENSAJE_DIRECCION_INVALIDA =
            "El parámetro 'sort' solo admite las direcciones 'asc' y 'desc' "
                    + "(por ejemplo, sort=nombre,desc)";

    private static final String CUERPO_PACIENTE_VALIDO = """
            {"nombre":"María López Ramírez","telefono":"+52 55 5555 4321","fechaNacimiento":"1985-03-14","sexo":"F","email":"maria.lopez@example.com","notas":"Alergia a la penicilina"}
            """;
    private static final String CUERPO_PACIENTE_ACTUALIZADO = """
            {"nombre":"María López R.","telefono":"+52 55 5555 0000","fechaNacimiento":"1985-03-14","sexo":"F","email":"maria.lopez@example.com","notas":null}
            """;

    /** Cuerpo con la ficha completa; la CURP viaja en minúsculas a propósito. */
    private static final String CUERPO_PACIENTE_CON_FICHA = """
            {"nombre":"María López Ramírez","telefono":"+52 55 5555 4321","fechaNacimiento":"1985-03-14","sexo":"F","email":"maria.lopez@example.com","notas":"Alergia a la penicilina","curp":"sasc850101mdfrrn01","ocupacion":"Comerciante","domicilio":"Av. Reforma 123, Col. Centro","nombreResponsable":"Rosa Ramírez Silva","telefonoResponsable":"+52 55 5555 8765","parentesco":"Madre"}
            """;

    /**
     * Token {@code ADMIN} cuyo {@code tenantId} es exactamente el {@code organizacionId}
     * de las rutas anidadas: lo que se ejerce es el contrato del endpoint y no la
     * comprobación de tenant.
     */
    private static final String TOKEN = ClaveRsaDePrueba.tokenPara("ADMIN", TENANT_ID);

    /**
     * Token {@code MEDICO} del mismo tenant. La matriz concede solo las dos lecturas a este
     * rol; las cuatro mutaciones responden {@code 403} en la cadena.
     */
    private static final String TOKEN_MEDICO = ClaveRsaDePrueba.tokenPara("MEDICO", TENANT_ID);

    /**
     * Token {@code PACIENTE} del mismo tenant: el rol existe en el schema pero no tiene
     * ninguna celda concedida en esta matriz.
     */
    private static final String TOKEN_PACIENTE = ClaveRsaDePrueba.tokenPara("PACIENTE", TENANT_ID);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PacienteService pacienteService;

    // ------------------------------------------------------------------
    // Contrato de éxito con el rol ADMIN
    // ------------------------------------------------------------------

    @Test
    @DisplayName("POST devuelve 201, Location relativo a la ruta plana y cuerpo del paciente creado")
    void crear_shouldReturn201WithLocationAndBody() throws Exception {
        when(pacienteService.crear(eq(TENANT_ID), eq(actorEsperado()), any(PacienteRequest.class)))
                .thenReturn(respuesta(PACIENTE_ID, "María López Ramírez", true));

        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_PACIENTE_VALIDO))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/pacientes/" + PACIENTE_ID))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(PACIENTE_ID.toString()))
                .andExpect(jsonPath("$.organizacionId").value(TENANT_ID.toString()))
                .andExpect(jsonPath("$.nombre").value("María López Ramírez"))
                .andExpect(jsonPath("$.sexo").value("F"))
                .andExpect(jsonPath("$.activo").value(true));
        verify(pacienteService).crear(eq(TENANT_ID), eq(actorEsperado()), any(PacienteRequest.class));
    }

    @Test
    @DisplayName("GET /pacientes/{id} devuelve 200 con el paciente encontrado")
    void buscarPorId_shouldReturn200WithBody() throws Exception {
        when(pacienteService.buscarPorId(eq(PACIENTE_ID), eq(actorEsperado())))
                .thenReturn(respuesta(PACIENTE_ID, "María López Ramírez", true));

        perform(get("/api/v1/pacientes/{id}", PACIENTE_ID))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(PACIENTE_ID.toString()))
                .andExpect(jsonPath("$.organizacionId").value(TENANT_ID.toString()))
                .andExpect(jsonPath("$.nombre").value("María López Ramírez"))
                .andExpect(jsonPath("$.telefono").value("+52 55 5555 4321"))
                .andExpect(jsonPath("$.fechaNacimiento").value("1985-03-14"))
                .andExpect(jsonPath("$.email").value("maria.lopez@example.com"))
                .andExpect(jsonPath("$.notas").value("Alergia a la penicilina"))
                .andExpect(jsonPath("$.activo").value(true))
                .andExpect(jsonPath("$.createdAt").exists());
        verify(pacienteService).buscarPorId(eq(PACIENTE_ID), eq(actorEsperado()));
    }

    @Test
    @DisplayName("GET anidado devuelve 200 con el arreglo de pacientes activos en el orden del contrato")
    void listarPorOrganizacion_shouldReturn200WithArray() throws Exception {
        when(pacienteService.listarPorOrganizacion(eq(TENANT_ID), eq(actorEsperado()), eq(false),
                any(PeticionDePagina.class))).thenReturn(Pagina.completa(List.of(
                        respuesta(PACIENTE_ID, "Ana Beltrán", true),
                        respuesta(OTRO_PACIENTE_ID, "María López Ramírez", true))));

        perform(get("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].nombre").value("Ana Beltrán"))
                .andExpect(jsonPath("$[1].nombre").value("María López Ramírez"))
                .andExpect(jsonPath("$[*].activo",
                        org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is(true))));
        verify(pacienteService).listarPorOrganizacion(eq(TENANT_ID), eq(actorEsperado()), eq(false),
                any(PeticionDePagina.class));
    }

    @Test
    @DisplayName("GET anidado con «incluirInactivos» devuelve también los pacientes dados de baja")
    void listarPorOrganizacion_shouldIncludeInactive_whenParamIsTrue() throws Exception {
        when(pacienteService.listarPorOrganizacion(eq(TENANT_ID), eq(actorEsperado()), eq(true),
                any(PeticionDePagina.class))).thenReturn(Pagina.completa(List.of(
                        respuesta(PACIENTE_ID, "Ana Beltrán", true),
                        respuesta(OTRO_PACIENTE_ID, "María López Ramírez", false))));

        perform(get("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                .param("incluirInactivos", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].activo").value(false));

        // El parámetro tiene que llegar al servicio. Si se ignorara, el listado devolvería solo
        // activos y la pantalla no podría ofrecer la reactivación después de recargar.
        verify(pacienteService).listarPorOrganizacion(eq(TENANT_ID), eq(actorEsperado()), eq(true),
                any(PeticionDePagina.class));
    }

    // ------------------------------------------------------------------
    // Paginación aditiva (H12): misma forma de cuerpo, cabeceras siempre
    // ------------------------------------------------------------------

    @Test
    @DisplayName("sin parámetros de página el controller entrega una petición sin ventana y el total real")
    void listarPorOrganizacion_shouldReportTheTotalCount_whenNoPagingParams() throws Exception {
        when(pacienteService.listarPorOrganizacion(eq(TENANT_ID), eq(actorEsperado()), eq(false),
                eq(PeticionDePagina.sinParametros()))).thenReturn(Pagina.completa(List.of(
                        respuesta(PACIENTE_ID, "Ana Beltrán", true),
                        respuesta(OTRO_PACIENTE_ID, "María López Ramírez", true))));

        perform(get("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(header().string("X-Total-Count", "2"))
                .andExpect(header().string("X-Page", "0"))
                .andExpect(header().string("X-Page-Size", "2"))
                .andExpect(header().string("X-Page-Count", "1"));

        verify(pacienteService).listarPorOrganizacion(eq(TENANT_ID), eq(actorEsperado()), eq(false),
                eq(PeticionDePagina.sinParametros()));
    }

    @Test
    @DisplayName("con page, size y sort el controller pasa la ventana y publica sus cabeceras")
    void listarPorOrganizacion_shouldPassTheRequestedWindowAndPublishItsHeaders() throws Exception {
        var peticion = new PeticionDePagina(true, 1, 1, List.of("nombre,desc"));
        when(pacienteService.listarPorOrganizacion(eq(TENANT_ID), eq(actorEsperado()), eq(false),
                eq(peticion))).thenReturn(new Pagina<>(
                        List.of(respuesta(OTRO_PACIENTE_ID, "María López Ramírez", true)), 2, true, 1, 1));

        perform(get("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                .param("page", "1")
                .param("size", "1")
                .param("sort", "nombre,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].nombre").value("María López Ramírez"))
                .andExpect(header().string("X-Total-Count", "2"))
                .andExpect(header().string("X-Page", "1"))
                .andExpect(header().string("X-Page-Size", "1"))
                .andExpect(header().string("X-Page-Count", "2"));
    }

    @Test
    @DisplayName("el parámetro sort repetible llega al service en el orden pedido")
    void listarPorOrganizacion_shouldPassEverySortCriterion() throws Exception {
        var peticion = new PeticionDePagina(true, 0, 2, List.of("curp,desc", "nombre,asc"));
        when(pacienteService.listarPorOrganizacion(eq(TENANT_ID), eq(actorEsperado()), eq(false),
                eq(peticion))).thenReturn(new Pagina<>(
                        List.of(respuesta(PACIENTE_ID, "Ana Beltrán", true)), 3, true, 0, 2));

        perform(get("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                .param("page", "0")
                .param("size", "2")
                .param("sort", "curp,desc", "nombre,asc"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "3"));
    }

    @Test
    @DisplayName("incluirInactivos combinado con la ventana llega al service como un solo pedido")
    void listarPorOrganizacion_shouldCombineIncluirInactivosWithTheWindow() throws Exception {
        var peticion = new PeticionDePagina(true, 0, 1, List.of());
        when(pacienteService.listarPorOrganizacion(eq(TENANT_ID), eq(actorEsperado()), eq(true),
                eq(peticion))).thenReturn(new Pagina<>(
                        List.of(respuesta(OTRO_PACIENTE_ID, "María López Ramírez", false)), 4, true, 0, 1));

        perform(get("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                .param("incluirInactivos", "true")
                .param("page", "0")
                .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].activo").value(false))
                .andExpect(header().string("X-Total-Count", "4"));
    }

    @Test
    @DisplayName("un sort fuera de la lista blanca responde 400 con ErrorResponse")
    void listarPorOrganizacion_shouldReturn400_whenSortFieldIsNotAllowed() throws Exception {
        when(pacienteService.listarPorOrganizacion(eq(TENANT_ID), eq(actorEsperado()), eq(false),
                any(PeticionDePagina.class)))
                .thenThrow(new PeticionDePaginaInvalidaException(MENSAJE_SORT_NO_PERMITIDO));

        perform(get("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                .param("sort", "password,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_SORT_NO_PERMITIDO))
                .andExpect(jsonPath("$.ruta").value("/api/v1/organizaciones/" + TENANT_ID + "/pacientes"));
    }

    @Test
    @DisplayName("una dirección de sort inválida responde 400 con ErrorResponse")
    void listarPorOrganizacion_shouldReturn400_whenSortDirectionIsInvalid() throws Exception {
        when(pacienteService.listarPorOrganizacion(eq(TENANT_ID), eq(actorEsperado()), eq(false),
                any(PeticionDePagina.class)))
                .thenThrow(new PeticionDePaginaInvalidaException(MENSAJE_DIRECCION_INVALIDA));

        perform(get("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                .param("sort", "nombre,arriba"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_DIRECCION_INVALIDA));
    }

    @Test
    @DisplayName("un size por encima del máximo configurado responde 400 con ErrorResponse")
    void listarPorOrganizacion_shouldReturn400_whenSizeExceedsTheMaximum() throws Exception {
        perform(get("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                .param("page", "0")
                .param("size", "1000000"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje")
                        .value("El parámetro 'size' debe ser un número entero entre 1 y 200"));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("un page negativo responde 400 con ErrorResponse")
    void listarPorOrganizacion_shouldReturn400_whenPageIsNegative() throws Exception {
        perform(get("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                .param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje")
                        .value("El parámetro 'page' debe ser un número entero mayor o igual a 0"));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("un page no numérico responde 400 con ErrorResponse")
    void listarPorOrganizacion_shouldReturn400_whenPageIsNotNumeric() throws Exception {
        perform(get("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                .param("page", "dos"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje")
                        .value("El parámetro 'page' debe ser un número entero mayor o igual a 0"));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("un size no numérico responde 400 con ErrorResponse")
    void listarPorOrganizacion_shouldReturn400_whenSizeIsNotNumeric() throws Exception {
        perform(get("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                .param("size", "muchos"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje")
                        .value("El parámetro 'size' debe ser un número entero entre 1 y 200"));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("PUT /pacientes/{id} devuelve 200 con el request validado aplicado")
    void actualizar_shouldReturn200_whenRequestIsValid() throws Exception {
        when(pacienteService.actualizar(eq(PACIENTE_ID), eq(actorEsperado()), any(PacienteRequest.class)))
                .thenReturn(respuesta(PACIENTE_ID, "María López R.", true));

        perform(put("/api/v1/pacientes/{id}", PACIENTE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_PACIENTE_ACTUALIZADO))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(PACIENTE_ID.toString()))
                .andExpect(jsonPath("$.nombre").value("María López R."));
        verify(pacienteService).actualizar(eq(PACIENTE_ID), eq(actorEsperado()), any(PacienteRequest.class));
    }

    @Test
    @DisplayName("DELETE /pacientes/{id} devuelve 204 sin cuerpo")
    void desactivar_shouldReturn204WithoutBody() throws Exception {
        perform(delete("/api/v1/pacientes/{id}", PACIENTE_ID))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        verify(pacienteService).desactivar(eq(PACIENTE_ID), eq(actorEsperado()));
    }

    @Test
    @DisplayName("POST /pacientes/{id}/activar devuelve 204 sin cuerpo")
    void activar_shouldReturn204WithoutBody() throws Exception {
        perform(post("/api/v1/pacientes/{id}/activar", PACIENTE_ID))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        verify(pacienteService).activar(eq(PACIENTE_ID), eq(actorEsperado()));
    }

    // ------------------------------------------------------------------
    // 404 de negocio: los produce el service y los traduce el handler
    // ------------------------------------------------------------------

    @Test
    @DisplayName("GET anidado con organización inexistente devuelve 404 con ErrorResponse")
    void listarPorOrganizacion_shouldReturn404_whenOrganizacionIsMissing() throws Exception {
        when(pacienteService.listarPorOrganizacion(eq(TENANT_ID), eq(actorEsperado()), eq(false),
                any(PeticionDePagina.class)))
                .thenThrow(new ResourceNotFoundException("Organizacion", TENANT_ID));

        perform(get("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_ORGANIZACION_NO_ENCONTRADA + TENANT_ID))
                .andExpect(jsonPath("$.ruta").value("/api/v1/organizaciones/" + TENANT_ID + "/pacientes"));
    }

    @Test
    @DisplayName("POST con organización inexistente devuelve 404 con ErrorResponse")
    void crear_shouldReturn404_whenOrganizacionIsMissing() throws Exception {
        when(pacienteService.crear(eq(TENANT_ID), eq(actorEsperado()), any(PacienteRequest.class)))
                .thenThrow(new ResourceNotFoundException("Organizacion", TENANT_ID));

        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_PACIENTE_VALIDO))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_ORGANIZACION_NO_ENCONTRADA + TENANT_ID))
                .andExpect(jsonPath("$.ruta").value("/api/v1/organizaciones/" + TENANT_ID + "/pacientes"));
    }

    @Test
    @DisplayName("GET /pacientes/{id} inexistente devuelve 404 con ErrorResponse")
    void buscarPorId_shouldReturn404_whenMissing() throws Exception {
        when(pacienteService.buscarPorId(eq(PACIENTE_ID), eq(actorEsperado())))
                .thenThrow(new ResourceNotFoundException("Paciente", PACIENTE_ID));

        perform(get("/api/v1/pacientes/{id}", PACIENTE_ID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_PACIENTE_NO_ENCONTRADO))
                .andExpect(jsonPath("$.ruta").value("/api/v1/pacientes/" + PACIENTE_ID));
    }

    @Test
    @DisplayName("PUT /pacientes/{id} inexistente devuelve 404 con ErrorResponse")
    void actualizar_shouldReturn404_whenMissing() throws Exception {
        when(pacienteService.actualizar(eq(PACIENTE_ID), eq(actorEsperado()), any(PacienteRequest.class)))
                .thenThrow(new ResourceNotFoundException("Paciente", PACIENTE_ID));

        perform(put("/api/v1/pacientes/{id}", PACIENTE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_PACIENTE_ACTUALIZADO))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_PACIENTE_NO_ENCONTRADO))
                .andExpect(jsonPath("$.ruta").value("/api/v1/pacientes/" + PACIENTE_ID));
    }

    @Test
    @DisplayName("DELETE /pacientes/{id} inexistente devuelve 404 con ErrorResponse")
    void desactivar_shouldReturn404_whenMissing() throws Exception {
        doThrow(new ResourceNotFoundException("Paciente", PACIENTE_ID))
                .when(pacienteService).desactivar(eq(PACIENTE_ID), eq(actorEsperado()));

        perform(delete("/api/v1/pacientes/{id}", PACIENTE_ID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_PACIENTE_NO_ENCONTRADO))
                .andExpect(jsonPath("$.ruta").value("/api/v1/pacientes/" + PACIENTE_ID));
    }

    @Test
    @DisplayName("POST /pacientes/{id}/activar con id inexistente devuelve 404 con ErrorResponse")
    void activar_shouldReturn404_whenMissing() throws Exception {
        doThrow(new ResourceNotFoundException("Paciente", PACIENTE_ID))
                .when(pacienteService).activar(eq(PACIENTE_ID), eq(actorEsperado()));

        perform(post("/api/v1/pacientes/{id}/activar", PACIENTE_ID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_PACIENTE_NO_ENCONTRADO))
                .andExpect(jsonPath("$.ruta").value("/api/v1/pacientes/" + PACIENTE_ID + "/activar"));
    }

    // ------------------------------------------------------------------
    // 403 del path ajeno: el service lo lanza y el handler lo publica
    // ------------------------------------------------------------------

    @Test
    @DisplayName("POST con el organizacionId del path distinto del tenant del token devuelve 403 y propaga ambos")
    void crear_shouldReturn403_whenPathOrganizacionIsNotTheTokenTenant() throws Exception {
        when(pacienteService.crear(eq(OTRA_ORGANIZACION_ID), eq(actorEsperado()), any(PacienteRequest.class)))
                .thenThrow(new AccessDeniedException(
                        "El organizacionId de la ruta no corresponde al tenant del token"));

        afirmar403(perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", OTRA_ORGANIZACION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_PACIENTE_VALIDO)),
                "/api/v1/organizaciones/" + OTRA_ORGANIZACION_ID + "/pacientes");

        // El controller no sustituye el path por el claim ni al revés: entrega los dos y
        // deja que el service aplique el orden de comprobaciones que documenta.
        verify(pacienteService).crear(eq(OTRA_ORGANIZACION_ID), eq(actorEsperado()), any(PacienteRequest.class));
    }

    // ------------------------------------------------------------------
    // Actor de la petición: el usuario del token, ni el del path ni el del cuerpo
    // ------------------------------------------------------------------

    @Test
    @DisplayName("POST entrega al service el usuario del token y su organización como actor de la petición")
    void crear_shouldPassTheTokenSubjectAndTenantAsActor() throws Exception {
        when(pacienteService.crear(eq(TENANT_ID), eq(actorEsperado()), any(PacienteRequest.class)))
                .thenReturn(respuesta(PACIENTE_ID, "María López Ramírez", true));

        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_PACIENTE_VALIDO))
                .andExpect(status().isCreated());

        var captor = ArgumentCaptor.forClass(ActorDeLaPeticion.class);
        verify(pacienteService).crear(eq(TENANT_ID), captor.capture(), any(PacienteRequest.class));
        assertThat(captor.getValue().usuarioId())
                .as("la auditoría atribuye el acceso al sub del token, que el cliente no controla")
                .isEqualTo(UUID.fromString(ClaveRsaDePrueba.ID_USUARIO));
        assertThat(captor.getValue().organizacionId())
                .as("y al tenant del claim, que es el que el service contrasta con el path")
                .isEqualTo(TENANT_ID)
                .isNotEqualTo(captor.getValue().usuarioId());
    }

    // ------------------------------------------------------------------
    // Ficha administrativa, canónica de la CURP y conflicto de duplicado
    // ------------------------------------------------------------------

    @Test
    @DisplayName("POST devuelve los seis campos de la ficha planos, en camelCase y al mismo nivel")
    void crear_shouldReturnTheSixFichaFields_whenTheRequestBringsThem() throws Exception {
        when(pacienteService.crear(eq(TENANT_ID), eq(actorEsperado()), any(PacienteRequest.class)))
                .thenReturn(respuesta(PACIENTE_ID, "María López Ramírez", true));

        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_PACIENTE_CON_FICHA))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.curp").value(CURP))
                .andExpect(jsonPath("$.ocupacion").value("Comerciante"))
                .andExpect(jsonPath("$.domicilio").value("Av. Reforma 123, Col. Centro"))
                .andExpect(jsonPath("$.nombreResponsable").value("Rosa Ramírez Silva"))
                .andExpect(jsonPath("$.telefonoResponsable").value("+52 55 5555 8765"))
                .andExpect(jsonPath("$.parentesco").value("Madre"))
                .andExpect(jsonPath("$.ficha").doesNotExist());
    }

    @Test
    @DisplayName("POST entrega al service la CURP ya canónica: recortada y en mayúsculas")
    void crear_shouldCanonicalizeTheCurpBeforeCallingTheService() throws Exception {
        when(pacienteService.crear(eq(TENANT_ID), eq(actorEsperado()), any(PacienteRequest.class)))
                .thenReturn(respuesta(PACIENTE_ID, "María López Ramírez", true));

        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_PACIENTE_CON_FICHA))
                .andExpect(status().isCreated());

        var captor = ArgumentCaptor.forClass(PacienteRequest.class);
        verify(pacienteService).crear(eq(TENANT_ID), eq(actorEsperado()), captor.capture());
        assertThat(captor.getValue().curp())
                .as("la normalización ocurre antes de la validación, en el borde de la API")
                .isEqualTo(CURP);
    }

    @Test
    @DisplayName("POST con CURP vacía se acepta y llega al service como nula")
    void crear_shouldAcceptAnEmptyCurp() throws Exception {
        when(pacienteService.crear(eq(TENANT_ID), eq(actorEsperado()), any(PacienteRequest.class)))
                .thenReturn(respuesta(PACIENTE_ID, "María López Ramírez", true));

        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"María López Ramírez","curp":"   "}
                                """))
                .andExpect(status().isCreated());

        var captor = ArgumentCaptor.forClass(PacienteRequest.class);
        verify(pacienteService).crear(eq(TENANT_ID), eq(actorEsperado()), captor.capture());
        assertThat(captor.getValue().curp())
                .as("una CURP en blanco es «no se registró»: dos registros así no pueden colisionar")
                .isNull();
    }

    @Test
    @DisplayName("POST con CURP de estructura inválida devuelve 400 sin llamar al service")
    void crear_shouldReturn400_whenCurpIsMalformed() throws Exception {
        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"María López Ramírez","curp":"SASC8501"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.mensaje").value("El campo curp es inválido"))
                .andExpect(jsonPath("$.ruta").value("/api/v1/organizaciones/" + TENANT_ID + "/pacientes"));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("POST con CURP duplicada devuelve 409 con el mensaje del motivo")
    void crear_shouldReturn409_whenTheCurpIsAlreadyUsedInTheOrganization() throws Exception {
        doThrow(new CurpDuplicadaEnOrganizacionException(CURP))
                .when(pacienteService).crear(eq(TENANT_ID), eq(actorEsperado()), any(PacienteRequest.class));

        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_PACIENTE_CON_FICHA))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.mensaje").value(containsString(CURP)))
                .andExpect(jsonPath("$.mensaje").value(containsString("La CURP es única")))
                // S3: la baja es lógica justamente para esto, así que el 409 nombra la salida.
                .andExpect(jsonPath("$.mensaje").value(containsString("reactiv")))
                .andExpect(jsonPath("$.mensaje").value(containsString("otras organizaciones")))
                .andExpect(jsonPath("$.ruta").value("/api/v1/organizaciones/" + TENANT_ID + "/pacientes"));
    }

    @Test
    @DisplayName("si la carrera del alta choca contra la unicidad de la CURP, la respuesta es 409 y no 500")
    void crear_shouldReturn409_whenTheUniqueCurpConstraintWinsTheRace() throws Exception {
        doThrow(violacionDeIntegridad(RESTRICCION_CURP))
                .when(pacienteService).crear(eq(TENANT_ID), eq(actorEsperado()), any(PacienteRequest.class));

        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_PACIENTE_CON_FICHA))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.mensaje").value(containsString("CURP")));
    }

    @Test
    @DisplayName("PUT reemplaza los seis campos de la ficha y entrega la CURP canónica")
    void actualizar_shouldReplaceTheSixFichaFields() throws Exception {
        when(pacienteService.actualizar(eq(PACIENTE_ID), eq(actorEsperado()), any(PacienteRequest.class)))
                .thenReturn(respuesta(PACIENTE_ID, "María López Ramírez", true));

        perform(put("/api/v1/pacientes/{id}", PACIENTE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"María López Ramírez","curp":"sasc850101mdfrrn01","ocupacion":"Comerciante","domicilio":"Av. Reforma 123, Col. Centro","nombreResponsable":"Rosa Ramírez Silva","telefonoResponsable":"+52 55 5555 8765","parentesco":"Madre"}
                                """))
                .andExpect(status().isOk());

        var captor = ArgumentCaptor.forClass(PacienteRequest.class);
        verify(pacienteService).actualizar(eq(PACIENTE_ID), eq(actorEsperado()), captor.capture());
        var recibido = captor.getValue();
        assertThat(recibido.curp()).isEqualTo(CURP);
        assertThat(recibido.ocupacion()).isEqualTo("Comerciante");
        assertThat(recibido.domicilio()).isEqualTo("Av. Reforma 123, Col. Centro");
        assertThat(recibido.nombreResponsable()).isEqualTo("Rosa Ramírez Silva");
        assertThat(recibido.telefonoResponsable()).isEqualTo("+52 55 5555 8765");
        assertThat(recibido.parentesco()).isEqualTo("Madre");
    }

    // ------------------------------------------------------------------
    // 400 de validación: ocurren antes del service
    // ------------------------------------------------------------------

    @Test
    @DisplayName("POST con nombre en blanco devuelve 400 (@NotBlank) sin llamar al service")
    void crear_shouldReturn400_whenNombreIsBlank() throws Exception {
        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"   ","sexo":"F"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.mensaje").value("El campo nombre no puede estar vacío"))
                .andExpect(jsonPath("$.ruta").value("/api/v1/organizaciones/" + TENANT_ID + "/pacientes"));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("POST con sexo distinto de M, F u O devuelve 400 (@Pattern) sin llamar al service")
    void crear_shouldReturn400_whenSexoIsNotPermitted() throws Exception {
        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"María López Ramírez","sexo":"X"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.mensaje").value("El campo sexo es inválido"))
                .andExpect(jsonPath("$.ruta").value("/api/v1/organizaciones/" + TENANT_ID + "/pacientes"));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("POST con email de 181 caracteres devuelve 400 (@Size) sin llamar al service")
    void crear_shouldReturn400_whenEmailExceedsTheColumnLength() throws Exception {
        String emailLargo = "a".repeat(180) + "@";

        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"María López Ramírez","email":"%s"}
                                """.formatted(emailLargo)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.mensaje")
                        .value("El campo email tiene una longitud fuera del rango permitido"))
                .andExpect(jsonPath("$.ruta").value("/api/v1/organizaciones/" + TENANT_ID + "/pacientes"));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("POST con nombre con dígitos devuelve 400 (@Pattern) sin llamar al service")
    void crear_shouldReturn400_whenNombreHasDigits() throws Exception {
        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Arturo Beltránñntty354545 5."}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.mensaje").value("El campo nombre es inválido"))
                .andExpect(jsonPath("$.ruta").value("/api/v1/organizaciones/" + TENANT_ID + "/pacientes"));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("POST con teléfono con letras devuelve 400 (@Pattern) sin llamar al service")
    void crear_shouldReturn400_whenTelefonoHasLetters() throws Exception {
        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Paciente de prueba","telefono":"9514445566ttnynt"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value("El campo telefono es inválido"))
                .andExpect(jsonPath("$.ruta").value("/api/v1/organizaciones/" + TENANT_ID + "/pacientes"));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("POST con teléfono de 6 caracteres devuelve 400 (@Pattern: mínimo 7)")
    void crear_shouldReturn400_whenTelefonoIsShorterThanSevenCharacters() throws Exception {
        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Paciente de prueba","telefono":"123456"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value("El campo telefono es inválido"))
                .andExpect(jsonPath("$.ruta").value("/api/v1/organizaciones/" + TENANT_ID + "/pacientes"));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("POST con ocupación con dígitos devuelve 400 (@Pattern) sin llamar al service")
    void crear_shouldReturn400_whenOcupacionHasDigits() throws Exception {
        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Paciente de prueba","ocupacion":"Jubilado454545"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value("El campo ocupacion es inválido"))
                .andExpect(jsonPath("$.ruta").value("/api/v1/organizaciones/" + TENANT_ID + "/pacientes"));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("POST con nombre del responsable numérico devuelve 400 (@Pattern) sin llamar al service")
    void crear_shouldReturn400_whenNombreResponsableHasDigits() throws Exception {
        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Paciente de prueba","nombreResponsable":"45454545"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value("El campo nombreResponsable es inválido"))
                .andExpect(jsonPath("$.ruta").value("/api/v1/organizaciones/" + TENANT_ID + "/pacientes"));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("POST con parentesco numérico devuelve 400 (@Pattern) sin llamar al service")
    void crear_shouldReturn400_whenParentescoHasDigits() throws Exception {
        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Paciente de prueba","nombreResponsable":"Rosa Ramírez Silva","parentesco":"54545454"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value("El campo parentesco es inválido"))
                .andExpect(jsonPath("$.ruta").value("/api/v1/organizaciones/" + TENANT_ID + "/pacientes"));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("POST con teléfono del responsable con letras devuelve 400 (@Pattern) sin llamar al service")
    void crear_shouldReturn400_whenTelefonoResponsableHasLetters() throws Exception {
        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Paciente de prueba","telefonoResponsable":"35tgrgegegege"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value("El campo telefonoResponsable es inválido"))
                .andExpect(jsonPath("$.ruta").value("/api/v1/organizaciones/" + TENANT_ID + "/pacientes"));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("PUT con parentesco numérico devuelve 400 (@Valid también en el PUT)")
    void actualizar_shouldReturn400_whenParentescoHasDigits() throws Exception {
        perform(put("/api/v1/pacientes/{id}", PACIENTE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Paciente de prueba","nombreResponsable":"Rosa Ramírez Silva","parentesco":"54545454"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.mensaje").value("El campo parentesco es inválido"))
                .andExpect(jsonPath("$.ruta").value("/api/v1/pacientes/" + PACIENTE_ID));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("POST con los datos reales de la ficha devuelve 201 (@Pattern los acepta)")
    void crear_shouldReturn201_whenTheRealRecordDataIsSent() throws Exception {
        when(pacienteService.crear(eq(TENANT_ID), eq(actorEsperado()), any(PacienteRequest.class)))
                .thenReturn(respuesta(PACIENTE_ID, "María López Ramírez", true));

        // Incluye el domicilio con número de casa, la ocupación con acento y el parentesco que no
        // está en las sugerencias de la pantalla: los tres tienen que seguir entrando.
        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"María López Ramírez","telefono":"9514445566","ocupacion":"Jubilada","domicilio":"Av. Juárez 210, Col. Centro","nombreResponsable":"Rosa Ramírez Silva","telefonoResponsable":"+52 55 5555 8765","parentesco":"Amigo"}
                                """))
                .andExpect(status().isCreated());
        verify(pacienteService).crear(eq(TENANT_ID), eq(actorEsperado()), any(PacienteRequest.class));
    }

    @Test
    @DisplayName("POST con los opcionales en cadena vacía devuelve 201 (@Pattern los deja pasar)")
    void crear_shouldReturn201_whenOptionalFieldsAreEmptyStrings() throws Exception {
        when(pacienteService.crear(eq(TENANT_ID), eq(actorEsperado()), any(PacienteRequest.class)))
                .thenReturn(respuesta(PACIENTE_ID, "Paciente de prueba", true));

        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Paciente de prueba","telefono":"","ocupacion":"","domicilio":"","nombreResponsable":"","telefonoResponsable":"","parentesco":""}
                                """))
                .andExpect(status().isCreated());
        verify(pacienteService).crear(eq(TENANT_ID), eq(actorEsperado()), any(PacienteRequest.class));
    }

    @Test
    @DisplayName("POST con parentesco de sugerencia y con parentesco libre devuelve 201")
    void crear_shouldReturn201_whenParentescoIsAnyFreeText() throws Exception {
        when(pacienteService.crear(eq(TENANT_ID), eq(actorEsperado()), any(PacienteRequest.class)))
                .thenReturn(respuesta(PACIENTE_ID, "Paciente de prueba", true));

        for (String parentesco : List.of("Madre", "Cónyuge", "Vecino", "Institución")) {
            perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"nombre":"Paciente de prueba","nombreResponsable":"Rosa Ramírez Silva","parentesco":"%s"}
                                    """.formatted(parentesco)))
                    .andExpect(status().isCreated());
        }
    }

    @Test
    @DisplayName("POST con parentesco y sin nombre del responsable devuelve 400 (S5, S8)")
    void crear_shouldReturn400_whenParentescoHasNoResponsable() throws Exception {
        // La regla es de dos campos: «amigo» con el responsable vacío dice qué es esa persona del
        // paciente, pero no quién es. El cuerpo del 400 dice la regla, no el nombre del método que
        // la implementa (S8).
        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Paciente de prueba","parentesco":"Amigo"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value(
                        "Si se registra un parentesco, el nombre del responsable es obligatorio."))
                .andExpect(jsonPath("$.mensaje").value(not(containsString("responsableInformado"))))
                .andExpect(jsonPath("$.ruta").value("/api/v1/organizaciones/" + TENANT_ID + "/pacientes"));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("PUT con parentesco y sin nombre del responsable devuelve 400 (S5, S8)")
    void actualizar_shouldReturn400_whenParentescoHasNoResponsable() throws Exception {
        perform(put("/api/v1/pacientes/{id}", PACIENTE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Paciente de prueba","parentesco":"Amigo"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje").value(
                        "Si se registra un parentesco, el nombre del responsable es obligatorio."))
                .andExpect(jsonPath("$.mensaje").value(not(containsString("responsableInformado"))))
                .andExpect(jsonPath("$.ruta").value("/api/v1/pacientes/" + PACIENTE_ID));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("POST sin parentesco ni responsable devuelve 201 (S5)")
    void crear_shouldReturn201_whenThereIsNeitherParentescoNorResponsable() throws Exception {
        // El caso normal de un paciente que llega solo al mostrador no puede empezar a rechazarse.
        when(pacienteService.crear(eq(TENANT_ID), eq(actorEsperado()), any(PacienteRequest.class)))
                .thenReturn(respuesta(PACIENTE_ID, "Paciente de prueba", true));

        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Paciente de prueba"}
                                """))
                .andExpect(status().isCreated());
        verify(pacienteService).crear(eq(TENANT_ID), eq(actorEsperado()), any(PacienteRequest.class));
    }

    @Test
    @DisplayName("POST con teléfono entre paréntesis en el paciente y en el responsable devuelve 201")
    void crear_shouldReturn201_whenTelefonoUsesParentheses() throws Exception {
        when(pacienteService.crear(eq(TENANT_ID), eq(actorEsperado()), any(PacienteRequest.class)))
                .thenReturn(respuesta(PACIENTE_ID, "Paciente de prueba", true));

        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Paciente de prueba","telefono":"(951) 111 1111","telefonoResponsable":"+52 (55) 5555 8765"}
                                """))
                .andExpect(status().isCreated());
        verify(pacienteService).crear(eq(TENANT_ID), eq(actorEsperado()), any(PacienteRequest.class));
    }

    @Test
    @DisplayName("POST con teléfono sin ningún dígito devuelve 400 (@Pattern) sin llamar al service")
    void crear_shouldReturn400_whenTelefonoHasNoDigits() throws Exception {
        // Siete o más caracteres de paréntesis, espacios y guiones no son un teléfono.
        for (String telefono : List.of("()", "(      )", "-------")) {
            perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"nombre":"Paciente de prueba","telefono":"%s"}
                                    """.formatted(telefono)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.codigo").value(400))
                    .andExpect(jsonPath("$.mensaje").value("El campo telefono es inválido"));
        }
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("POST con JSON mal formado devuelve 400 sin detalles internos del parser")
    void crear_shouldReturn400_whenJsonIsMalformed() throws Exception {
        perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"María\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_CUERPO_MAL_FORMADO))
                .andExpect(jsonPath("$.ruta").value("/api/v1/organizaciones/" + TENANT_ID + "/pacientes"));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("GET anidado con organizacionId inválido devuelve 400 con ErrorResponse")
    void listarPorOrganizacion_shouldReturn400_whenOrganizacionIdIsInvalid() throws Exception {
        perform(get("/api/v1/organizaciones/{organizacionId}/pacientes", "no-es-un-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_ORGANIZACION_ID_INVALIDO))
                .andExpect(jsonPath("$.ruta").value("/api/v1/organizaciones/no-es-un-uuid/pacientes"));
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("GET /pacientes/{id} con UUID de path inválido devuelve 400 con ErrorResponse")
    void buscarPorId_shouldReturn400_whenUuidIsInvalid() throws Exception {
        perform(get("/api/v1/pacientes/{id}", "no-es-un-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_ID_INVALIDO))
                .andExpect(jsonPath("$.ruta").value("/api/v1/pacientes/no-es-un-uuid"));
        verifyNoInteractions(pacienteService);
    }

    // ------------------------------------------------------------------
    // Celdas de rol de la matriz: MEDICO solo lee, PACIENTE no entra
    // ------------------------------------------------------------------

    @Test
    @DisplayName("MEDICO recibe 403 en las cuatro mutaciones sin llegar al service")
    void mutaciones_shouldReturn403_whenActorIsMedico() throws Exception {
        afirmar403(perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_PACIENTE_VALIDO), TOKEN_MEDICO),
                "/api/v1/organizaciones/" + TENANT_ID + "/pacientes");
        afirmar403(perform(put("/api/v1/pacientes/{id}", PACIENTE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_PACIENTE_ACTUALIZADO), TOKEN_MEDICO),
                "/api/v1/pacientes/" + PACIENTE_ID);
        afirmar403(perform(delete("/api/v1/pacientes/{id}", PACIENTE_ID), TOKEN_MEDICO),
                "/api/v1/pacientes/" + PACIENTE_ID);
        afirmar403(perform(post("/api/v1/pacientes/{id}/activar", PACIENTE_ID), TOKEN_MEDICO),
                "/api/v1/pacientes/" + PACIENTE_ID + "/activar");
        verifyNoInteractions(pacienteService);
    }

    @Test
    @DisplayName("MEDICO recibe 200 en las dos lecturas y el tenant del claim llega al service")
    void lecturas_shouldReturn200_whenActorIsMedico() throws Exception {
        when(pacienteService.listarPorOrganizacion(eq(TENANT_ID), eq(actorEsperado()), eq(false),
                any(PeticionDePagina.class))).thenReturn(Pagina.completa(List.of(
                        respuesta(PACIENTE_ID, "María López Ramírez", true))));
        when(pacienteService.buscarPorId(eq(PACIENTE_ID), eq(actorEsperado())))
                .thenReturn(respuesta(PACIENTE_ID, "María López Ramírez", true));

        mockMvc.perform(get("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_MEDICO))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(PACIENTE_ID.toString()));
        mockMvc.perform(get("/api/v1/pacientes/{id}", PACIENTE_ID)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_MEDICO))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(PACIENTE_ID.toString()));

        verify(pacienteService).listarPorOrganizacion(eq(TENANT_ID), eq(actorEsperado()), eq(false),
                any(PeticionDePagina.class));
        verify(pacienteService).buscarPorId(eq(PACIENTE_ID), eq(actorEsperado()));
    }

    @Test
    @DisplayName("PACIENTE recibe 403 en las seis operaciones sin llegar al service")
    void todasLasRutas_shouldReturn403_whenActorIsPaciente() throws Exception {
        afirmar403(perform(post("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_PACIENTE_VALIDO), TOKEN_PACIENTE),
                "/api/v1/organizaciones/" + TENANT_ID + "/pacientes");
        afirmar403(perform(get("/api/v1/organizaciones/{organizacionId}/pacientes", TENANT_ID),
                        TOKEN_PACIENTE),
                "/api/v1/organizaciones/" + TENANT_ID + "/pacientes");
        afirmar403(perform(get("/api/v1/pacientes/{id}", PACIENTE_ID), TOKEN_PACIENTE),
                "/api/v1/pacientes/" + PACIENTE_ID);
        afirmar403(perform(put("/api/v1/pacientes/{id}", PACIENTE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_PACIENTE_ACTUALIZADO), TOKEN_PACIENTE),
                "/api/v1/pacientes/" + PACIENTE_ID);
        afirmar403(perform(delete("/api/v1/pacientes/{id}", PACIENTE_ID), TOKEN_PACIENTE),
                "/api/v1/pacientes/" + PACIENTE_ID);
        afirmar403(perform(post("/api/v1/pacientes/{id}/activar", PACIENTE_ID), TOKEN_PACIENTE),
                "/api/v1/pacientes/" + PACIENTE_ID + "/activar");
        verifyNoInteractions(pacienteService);
    }

    // ------------------------------------------------------------------
    // Utilidades
    // ------------------------------------------------------------------

    /**
     * Actor que el controller debe entregar al service en estas pruebas.
     *
     * <p>Los dos valores son los del token de la clase: el usuario del claim {@code sub} —que
     * {@link ClaveRsaDePrueba#ID_USUARIO} publica para poder afirmarlo— y la organización del
     * claim, que es {@link #TENANT_ID} en los tres tokens. Como {@link ActorDeLaPeticion} es un
     * {@code record}, se compara por valor: un {@code eq(...)} con este actor falla si el
     * controller enviara otro usuario, otro tenant o los intercambiara.</p>
     *
     * @return el actor esperado de una petición autenticada con los tokens de esta clase
     */
    private static ActorDeLaPeticion actorEsperado() {
        return new ActorDeLaPeticion(UUID.fromString(ClaveRsaDePrueba.ID_USUARIO), TENANT_ID);
    }

    /**
     * Construye la representación de salida que devolvería el service.
     *
     * @param id     identificador del paciente
     * @param nombre nombre del paciente
     * @param activo estado lógico del paciente
     * @return la respuesta con los dieciséis campos del contrato
     */
    private static PacienteResponse respuesta(UUID id, String nombre, boolean activo) {
        return new PacienteResponse(id, TENANT_ID, nombre, "+52 55 5555 4321",
                LocalDate.parse("1985-03-14"), "F", "maria.lopez@example.com",
                "Alergia a la penicilina",
                CURP, "Comerciante", "Av. Reforma 123, Col. Centro", "Rosa Ramírez Silva",
                "+52 55 5555 8765", "Madre", activo,
                OffsetDateTime.parse("2025-01-15T10:30:00-06:00"));
    }

    /**
     * Publica la clave pública de prueba y los claims esperados para que el filtro JWT
     * acepte los tokens de esta clase, igual que en los tests MVC de los módulos 02-04.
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
    private ResultActions perform(MockHttpServletRequestBuilder peticion, String token) throws Exception {
        return mockMvc.perform(peticion.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    /**
     * Construye el error de integridad que lanza el proveedor cuando una restricción rechaza la
     * escritura, con el nombre de la restricción dentro del mensaje tal como lo publican H2 y
     * PostgreSQL.
     *
     * @param restriccion nombre de la restricción violada
     * @return la excepción que recibe el traductor
     */
    private static DataIntegrityViolationException violacionDeIntegridad(String restriccion) {
        return new DataIntegrityViolationException("could not execute statement",
                new SQLException("Unique index or primary key violation: \"public." + restriccion
                        + " INDEX public." + restriccion + "_INDEX_F\""));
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
