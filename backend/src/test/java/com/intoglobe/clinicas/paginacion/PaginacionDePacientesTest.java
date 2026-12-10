package com.intoglobe.clinicas.paginacion;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.Paciente;
import com.intoglobe.clinicas.model.PlanTipo;
import com.intoglobe.clinicas.repository.OrganizacionRepository;
import com.intoglobe.clinicas.repository.PacienteRepository;
import com.intoglobe.clinicas.security.ClaveRsaDePrueba;

import com.jayway.jsonpath.JsonPath;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * El contrato HTTP de la paginación aditiva, ejercido de extremo a extremo.
 *
 * <p>Recorre la cadena real: cadena de seguridad, resolución de {@code ?page&size&sort}, servicio,
 * consulta paginada y serialización. La base es la de verdad (H2 en modo PostgreSQL con Flyway), así
 * que la ventana y el total que se afirman aquí son los que produce el motor.</p>
 *
 * <p><strong>Lo que no puede cambiar.</strong> Sin parámetros, la respuesta sigue siendo un arreglo
 * con la misma lista y el mismo orden que devuelve la consulta histórica: el frontend consume ese
 * arreglo tal cual, y por eso la paginación es aditiva y no un envoltorio {@code Page}. La primera
 * prueba compara el cuerpo con {@code listarActivosPorOrganizacion}, que es exactamente lo que el
 * endpoint devolvía antes de este cambio.</p>
 *
 * <p>Las cabeceras {@code X-Total-Count}, {@code X-Page}, {@code X-Page-Size} y
 * {@code X-Page-Count} viajan siempre, también cuando no se pidió ventana, para que un cliente pueda
 * paginar sin cambiar de forma la respuesta.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaginacionDePacientesTest {

    private static final String ROL_ADMIN = "ADMIN";

    private static final List<String> NOMBRES_ACTIVOS = List.of(
            "Ana Alfa", "Beto Beta", "Carla Gamma", "Diego Delta", "Eva Epsilon");

    private static final String NOMBRE_INACTIVO = "Zoe Inactiva";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrganizacionRepository organizacionRepository;

    @Autowired
    private PacienteRepository pacienteRepository;

    private Organizacion organizacion;
    private String token;

    @DynamicPropertySource
    static void inyectarClavePublicaDePrueba(DynamicPropertyRegistry registro) {
        registro.add("auth.public.key", () -> ClaveRsaDePrueba.CLAVE_PUBLICA_BASE64);
        registro.add("auth.issuer", () -> ClaveRsaDePrueba.EMISOR);
        registro.add("auth.audience", () -> ClaveRsaDePrueba.AUDIENCIA);
    }

    @BeforeEach
    void sembrarOrganizacionConPacientes() {
        var sufijo = UUID.randomUUID();
        organizacion = organizacionRepository.save(
                new Organizacion("Clínica Paginación " + sufijo, PlanTipo.CLINICA, "sub-" + sufijo));
        token = ClaveRsaDePrueba.tokenPara(ROL_ADMIN, organizacion.getId());
        for (int indice = 0; indice < NOMBRES_ACTIVOS.size(); indice++) {
            sembrarPaciente(NOMBRES_ACTIVOS.get(indice), indice);
        }
        var inactivo = sembrarPaciente(NOMBRE_INACTIVO, NOMBRES_ACTIVOS.size());
        inactivo.desactivar();
        pacienteRepository.save(inactivo);
    }

    @Test
    @DisplayName("sin parámetros: mismo arreglo, misma lista y mismo orden que el contrato actual, más X-Total-Count")
    void sinParametros_shouldReturnTheSameArrayAsBefore() throws Exception {
        var esperado = pacienteRepository.listarActivosPorOrganizacion(organizacion.getId()).stream()
                .map(Paciente::getNombre)
                .toList();

        var resultado = mockMvc.perform(get(rutaDelListado()).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "5"))
                .andExpect(header().string("X-Page", "0"))
                .andExpect(header().string("X-Page-Size", "5"))
                .andExpect(header().string("X-Page-Count", "1"))
                .andExpect(jsonPath("$.length()").value(5))
                .andReturn();

        assertThat(nombres(resultado))
                .as("el contrato que consume el frontend es el mismo arreglo, en el mismo orden")
                .containsExactlyElementsOf(esperado);
    }

    @Test
    @DisplayName("con page y size devuelve la ventana pedida y el total del filtro, no el de la página")
    void conVentana_shouldReturnTheWindowAndTheRealTotal() throws Exception {
        var resultado = mockMvc.perform(get(rutaDelListado())
                        .param("page", "0")
                        .param("size", "2")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "5"))
                .andExpect(header().string("X-Page", "0"))
                .andExpect(header().string("X-Page-Size", "2"))
                .andExpect(header().string("X-Page-Count", "3"))
                .andExpect(jsonPath("$.length()").value(2))
                .andReturn();

        assertThat(nombres(resultado)).containsExactly("Ana Alfa", "Beto Beta");

        var segunda = mockMvc.perform(get(rutaDelListado())
                        .param("page", "1")
                        .param("size", "2")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "5"))
                .andExpect(header().string("X-Page", "1"))
                .andReturn();

        assertThat(nombres(segunda))
                .as("la segunda página exige desplazamiento real en la base")
                .containsExactly("Carla Gamma", "Diego Delta");
    }

    @Test
    @DisplayName("una página fuera de rango responde 200 con arreglo vacío y el total real, sin error")
    void paginaFueraDeRango_shouldReturnAnEmptyArrayAndTheRealTotal() throws Exception {
        var resultado = mockMvc.perform(get(rutaDelListado())
                        .param("page", "9")
                        .param("size", "2")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "5"))
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(0))
                .andReturn();

        assertThat(resultado.getResponse().getContentAsString()).isEqualTo("[]");
    }

    @Test
    @DisplayName("sort=nombre,desc invierte el orden por omisión, que sigue siendo nombre ascendente")
    void sortPermitido_shouldOrderInBothDirections() throws Exception {
        var ascendente = mockMvc.perform(get(rutaDelListado())
                        .param("sort", "nombre,asc")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        var descendente = mockMvc.perform(get(rutaDelListado())
                        .param("sort", "nombre,desc")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "5"))
                .andReturn();
        var porCurp = mockMvc.perform(get(rutaDelListado())
                        .param("sort", "curp,desc")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(nombres(ascendente)).containsExactlyElementsOf(NOMBRES_ACTIVOS);
        assertThat(nombres(descendente)).containsExactly(
                "Eva Epsilon", "Diego Delta", "Carla Gamma", "Beto Beta", "Ana Alfa");
        assertThat(nombres(porCurp)).first().isEqualTo("Eva Epsilon");
    }

    @Test
    @DisplayName("incluirInactivos combinado con la ventana: el total y las filas reflejan el filtro")
    void incluirInactivos_shouldBeReflectedInTheTotal() throws Exception {
        var conInactivos = mockMvc.perform(get(rutaDelListado())
                        .param("incluirInactivos", "true")
                        .param("page", "0")
                        .param("size", "10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "6"))
                .andExpect(jsonPath("$.length()").value(6))
                .andReturn();

        var soloActivos = mockMvc.perform(get(rutaDelListado())
                        .param("page", "0")
                        .param("size", "10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "5"))
                .andReturn();

        assertThat(nombres(conInactivos)).last().isEqualTo(NOMBRE_INACTIVO);
        assertThat(nombres(soloActivos)).doesNotContain(NOMBRE_INACTIVO);
    }

    @Test
    @DisplayName("un sort fuera de la lista blanca responde 400 con ErrorResponse, no 500 ni una consulta")
    void sortNoPermitido_shouldReturn400WithTheHouseError() throws Exception {
        afirmar400(get(rutaDelListado()).param("sort", "password,asc"),
                "El parámetro 'sort' no admite el campo 'password'. "
                        + "Los campos ordenables son: nombre, curp, id, createdAt");
    }

    @Test
    @DisplayName("una dirección inválida responde 400 con ErrorResponse")
    void direccionInvalida_shouldReturn400WithTheHouseError() throws Exception {
        afirmar400(get(rutaDelListado()).param("sort", "nombre,arriba"),
                "El parámetro 'sort' solo admite las direcciones 'asc' y 'desc' "
                        + "(por ejemplo, sort=nombre,desc)");
    }

    @Test
    @DisplayName("un size por encima del máximo configurado responde 400: nadie pide un millón")
    void sizePorEncimaDelMaximo_shouldReturn400() throws Exception {
        afirmar400(get(rutaDelListado()).param("page", "0").param("size", "1000000"),
                "El parámetro 'size' debe ser un número entero entre 1 y 200");
    }

    @Test
    @DisplayName("un page negativo responde 400 con ErrorResponse")
    void pageNegativo_shouldReturn400() throws Exception {
        afirmar400(get(rutaDelListado()).param("page", "-1"),
                "El parámetro 'page' debe ser un número entero mayor o igual a 0");
    }

    @Test
    @DisplayName("un page no numérico responde 400 con ErrorResponse")
    void pageNoNumerico_shouldReturn400() throws Exception {
        afirmar400(get(rutaDelListado()).param("page", "dos"),
                "El parámetro 'page' debe ser un número entero mayor o igual a 0");
    }

    @Test
    @DisplayName("un size no numérico responde 400 con ErrorResponse")
    void sizeNoNumerico_shouldReturn400() throws Exception {
        afirmar400(get(rutaDelListado()).param("size", "muchos"),
                "El parámetro 'size' debe ser un número entero entre 1 y 200");
    }

    private String rutaDelListado() {
        return "/api/v1/organizaciones/" + organizacion.getId() + "/pacientes";
    }

    private Paciente sembrarPaciente(String nombre, int indice) {
        var paciente = new Paciente(organizacion, nombre, null, null, null, null, null);
        paciente.registrarFicha(String.format("PEA%015d", indice), null, null, null, null, null);
        return pacienteRepository.save(paciente);
    }

    private static List<String> nombres(MvcResult resultado) throws Exception {
        return JsonPath.read(resultado.getResponse().getContentAsString(), "$[*].nombre");
    }

    private void afirmar400(MockHttpServletRequestBuilder peticion, String mensaje) throws Exception {
        mockMvc.perform(peticion.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.mensaje").value(mensaje))
                .andExpect(jsonPath("$.ruta").value(rutaDelListado()));
    }
}
