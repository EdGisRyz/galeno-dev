package com.intoglobe.clinicas.security.limite;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.intoglobe.clinicas.repository.OrganizacionRepository;
import com.intoglobe.clinicas.repository.UsuarioRepository;
import com.intoglobe.clinicas.security.limite.FiltroDeLimiteDeRegistro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * El límite del registro público a través de la cadena real (H7).
 *
 * <p>Lo que estas pruebas fijan, y que ninguna prueba del limitador por separado puede fijar:</p>
 * <ul>
 *   <li>La petición que excede el límite responde {@code 429} con el <strong>contrato de error de la
 *       casa</strong> ({@code ErrorResponse}), no con el cuerpo por defecto de Spring, y con
 *       {@code Retry-After} numérico.</li>
 *   <li>El rechazo ocurre <strong>antes de tocar la base</strong>: ni organización, ni administrador,
 *       ni slug consumido. Se comprueba por el repositorio, no por un doble del servicio: lo que
 *       importa es que no queda nada escrito.</li>
 *   <li>El límite es <strong>por IP</strong>, y la cabecera {@code X-Forwarded-For} <strong>no</strong>
 *       sirve para saltárselo mientras no haya un proxy de confianza declarado.</li>
 *   <li>Las demás rutas <strong>no</strong> consumen la cuota: entrar al listado de pacientes no
 *       gasta intentos de registro.</li>
 *   <li>Las dos dimensiones se agotan por separado: la ventana corta frena el pico y la cuota diaria
 *       frena el goteo espaciado.</li>
 * </ul>
 *
 * <p><strong>El reloj es de pruebas y nadie duerme.</strong> El contexto recibe un
 * {@link RelojDePrueba} en lugar del reloj del sistema, así que la ventana se repone avanzando el
 * reloj. Los límites se fijan bajos (2 por minuto, 3 por día) para poder agotarlos; la base es propia
 * de la clase para no alterar lo que otras pruebas esperan encontrar.</p>
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:limite_registro;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "app.seguridad.limite.registro.intentos-por-minuto=2",
        "app.seguridad.limite.registro.intentos-por-dia=3",
        "app.seguridad.confiar-en-proxy=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LimiteDeRegistroPublicoTest {

    private static final RelojDePrueba RELOJ = new RelojDePrueba();

    private static final String RUTA_REGISTRO = "/api/v1/onboarding/registro-clinica";
    private static final String CABECERA_REENVIADA = "X-Forwarded-For";
    private static final String RUTA_PACIENTES = "/api/v1/pacientes/3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90";

    private static final String IP = "198.51.100.1";
    private static final String OTRA_IP = "198.51.100.2";

    /** Origen por omisión del servidor de desarrollo del frontend ({@code CorsConfig}). */
    private static final String ORIGEN_DEL_FRONTEND = "http://localhost:5173";

    /**
     * Formas de escribir la misma ruta que el contenedor resuelve al mismo controlador.
     *
     * <p>Un carácter percent-encoded, un parámetro de ruta —literal o codificado como {@code %3B}—,
     * una barra final o una query string no cambian a qué endpoint llega la petición: el contenedor
     * decodifica y normaliza antes de mapear. Por eso ninguna de estas formas puede esquivar el
     * límite. Es la lista que el revisor no probaría y la que produjo el bypass de la versión
     * anterior, que comparaba la ruta <em>codificada</em>.</p>
     */
    private static final List<String> RUTAS_EQUIVALENTES_AL_ALTA = List.of(
            "/api/v1/onboarding/registro-clinic%61",
            "/api/v1/onboarding/%72egistro-clinica",
            "/api/v1/onboarding/registro%2Dclinica",
            "/api/v1/onboarding/registro-clin%69ca",
            "/api/v1/%6Fnboarding/registro-clinica",
            "/api/v1/onboarding/registro-clinica;x=1",
            "/api/v1/onboarding/registro-clinica%3Bx=1",
            "/api/v1/onboarding/registro-clinica/",
            "/api/v1/onboarding/registro-clinica?x=1");

    /**
     * Reloj de pruebas para el limitador: el {@code Clock} que recibe por dependencia.
     */
    @TestConfiguration
    static class RelojDelLimite {

        @Bean
        Clock relojDePrueba() {
            return RELOJ;
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrganizacionRepository organizacionRepository;

    @Autowired
    private UsuarioRepository usuarioRepository;

    /**
     * Deja el limitador como recién arrancado: al avanzar dos días, todo intento anterior sale de la
     * ventana de 24 horas y se descarta. Sin esto, los métodos de la clase se estorbarían entre sí.
     */
    @BeforeEach
    void partirDeUnLimitadorVacio() {
        RELOJ.avanzar(Duration.ofDays(2));
    }

    @Test
    @DisplayName("la petición N+1 responde 429 con el ErrorResponse de la casa y un Retry-After numérico")
    void laPeticionQueExcedeElLimiteResponde429ConElContratoDeError() throws Exception {
        assertThat(registrarDesde(IP, "Clínica Uno", "uno@example.com").getResponse().getStatus())
                .isEqualTo(201);
        assertThat(registrarDesde(IP, "Clínica Dos", "dos@example.com").getResponse().getStatus())
                .isEqualTo(201);

        MvcResult rechazo = registrarDesde(IP, "Clínica Tres", "tres@example.com");

        assertThat(rechazo.getResponse().getStatus()).isEqualTo(429);
        String reintento = rechazo.getResponse().getHeader(HttpHeaders.RETRY_AFTER);
        assertThat(reintento)
                .as("Retry-After es obligatorio en un 429 y es numérico, en segundos")
                .isNotNull();
        assertThat(Long.parseLong(reintento))
                .as("lo que falta de la ventana corta")
                .isBetween(1L, 60L);

        mockMvc.perform(desdeIp(post(RUTA_REGISTRO), IP)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("Clínica Cuatro", "cuatro@example.com")))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value(429))
                .andExpect(jsonPath("$.error").value("Too Many Requests"))
                .andExpect(jsonPath("$.mensaje").value(FiltroDeLimiteDeRegistro.MENSAJE_LIMITE_EXCEDIDO))
                .andExpect(jsonPath("$.ruta").value(RUTA_REGISTRO))
                .andExpect(jsonPath("$.marcaTemporal").isNotEmpty());
    }

    @Test
    @DisplayName("el 429 lleva las cabeceras CORS del origen del frontend, para que el navegador pueda leerlo")
    void elRechazoConservaLasCabecerasCors() throws Exception {
        assertThat(registrarDesde(IP, "Clínica Cors Uno", "cors1@example.com").getResponse().getStatus())
                .isEqualTo(201);
        assertThat(registrarDesde(IP, "Clínica Cors Dos", "cors2@example.com").getResponse().getStatus())
                .isEqualTo(201);

        mockMvc.perform(desdeIp(post(RUTA_REGISTRO), IP)
                        .header(HttpHeaders.ORIGIN, ORIGEN_DEL_FRONTEND)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("Clínica Cors Tres", "cors3@example.com")))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ORIGEN_DEL_FRONTEND))
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, org.hamcrest.Matchers.notNullValue()))
                .andExpect(jsonPath("$.codigo").value(429));
    }

    @Test
    @DisplayName("con el cupo agotado, ninguna forma codificada de la ruta esquiva el límite ni escribe en la base")
    void ningunaFormaCodificadaDeLaRutaEsquivaElLimite() throws Exception {
        assertThat(registrarDesde(IP, "Clínica Cupo Uno", "cupo1@example.com").getResponse().getStatus())
                .isEqualTo(201);
        assertThat(registrarDesde(IP, "Clínica Cupo Dos", "cupo2@example.com").getResponse().getStatus())
                .isEqualTo(201);

        long organizacionesAntes = organizacionRepository.count();
        long cuentasAntes = usuarioRepository.count();

        Map<String, Integer> estados = new LinkedHashMap<>();
        int variante = 0;
        for (String ruta : RUTAS_EQUIVALENTES_AL_ALTA) {
            estados.put(ruta, mockMvc.perform(altaEnRutaCruda(ruta, IP)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(cuerpo("Clínica Variante " + variante, "variante" + variante + "@example.com")))
                    .andReturn().getResponse().getStatus());
            variante++;
        }

        assertThat(estados)
                .as("con el cupo agotado, toda forma de llegar al alta responde 429")
                .allSatisfy((ruta, estado) -> assertThat(estado).as("ruta %s", ruta).isEqualTo(429));

        assertThat(organizacionRepository.count())
                .as("ninguna variante de la ruta puede llegar al servicio")
                .isEqualTo(organizacionesAntes);
        assertThat(usuarioRepository.count()).isEqualTo(cuentasAntes);
        assertThat(organizacionRepository.buscarPorSlug("clinica-variante-0"))
                .as("ni consumir el slug")
                .isEmpty();
    }

    @Test
    @DisplayName("un rechazo por límite no crea organización, ni administrador, ni consume el slug")
    void unRechazoPorLimiteNoEscribeNada() throws Exception {
        long organizacionesAntes = organizacionRepository.count();
        long cuentasAntes = usuarioRepository.count();

        assertThat(registrarDesde(IP, "Clínica Permitida Uno", "permitida1@example.com")
                .getResponse().getStatus()).isEqualTo(201);
        assertThat(registrarDesde(IP, "Clínica Permitida Dos", "permitida2@example.com")
                .getResponse().getStatus()).isEqualTo(201);

        assertThat(registrarDesde(IP, "Clínica Rechazada", "rechazada@example.com")
                .getResponse().getStatus()).isEqualTo(429);

        assertThat(organizacionRepository.count())
                .as("el rechazo no escribió la organización rechazada")
                .isEqualTo(organizacionesAntes + 2);
        assertThat(usuarioRepository.count())
                .as("ni su administrador")
                .isEqualTo(cuentasAntes + 2);
        assertThat(organizacionRepository.buscarPorSlug("clinica-rechazada"))
                .as("y el slug del rechazo sigue libre: no se consumió")
                .isEmpty();
    }

    @Test
    @DisplayName("dos IP distintas no se afectan entre sí")
    void dosIpDistintasNoSeAfectanEntreSi() throws Exception {
        assertThat(registrarDesde(IP, "Clínica Alfa", "alfa@example.com").getResponse().getStatus())
                .isEqualTo(201);
        assertThat(registrarDesde(IP, "Clínica Beta", "beta@example.com").getResponse().getStatus())
                .isEqualTo(201);
        assertThat(registrarDesde(IP, "Clínica Gamma", "gamma@example.com").getResponse().getStatus())
                .isEqualTo(429);

        assertThat(registrarDesde(OTRA_IP, "Clínica Delta", "delta@example.com").getResponse().getStatus())
                .as("la IP saturada es una sola: otra IP sigue registrando")
                .isEqualTo(201);
    }

    @Test
    @DisplayName("las peticiones a otras rutas no consumen el límite del registro")
    void lasPeticionesAOtrasRutasNoConsumenElLimite() throws Exception {
        for (int peticion = 0; peticion < 5; peticion++) {
            mockMvc.perform(desdeIp(get(RUTA_PACIENTES), IP))
                    .andExpect(status().isUnauthorized());
        }

        assertThat(registrarDesde(IP, "Clínica Epsilon", "epsilon@example.com").getResponse().getStatus())
                .as("cinco peticiones a pacientes no gastaron ninguno de los dos intentos")
                .isEqualTo(201);
        assertThat(registrarDesde(IP, "Clínica Zeta", "zeta@example.com").getResponse().getStatus())
                .isEqualTo(201);
    }

    @Test
    @DisplayName("la ventana se repone al avanzar el reloj, sin dormir el hilo")
    void laVentanaSeReponeAlAvanzarElReloj() throws Exception {
        assertThat(registrarDesde(IP, "Clínica Eta", "eta@example.com").getResponse().getStatus())
                .isEqualTo(201);
        assertThat(registrarDesde(IP, "Clínica Theta", "theta@example.com").getResponse().getStatus())
                .isEqualTo(201);
        assertThat(registrarDesde(IP, "Clínica Iota", "iota@example.com").getResponse().getStatus())
                .isEqualTo(429);

        RELOJ.avanzar(Duration.ofSeconds(61));

        assertThat(registrarDesde(IP, "Clínica Kappa", "kappa@example.com").getResponse().getStatus())
                .as("pasada la ventana corta la IP vuelve a tener intentos")
                .isEqualTo(201);
    }

    @Test
    @DisplayName("la cuota diaria se agota aunque las peticiones estén espaciadas más que la ventana corta")
    void laCuotaDiariaSeAgotaConPeticionesEspaciadas() throws Exception {
        assertThat(registrarDesde(IP, "Clínica Lambda", "lambda@example.com").getResponse().getStatus())
                .isEqualTo(201);
        RELOJ.avanzar(Duration.ofSeconds(61));
        assertThat(registrarDesde(IP, "Clínica My", "my@example.com").getResponse().getStatus())
                .isEqualTo(201);
        RELOJ.avanzar(Duration.ofSeconds(61));
        assertThat(registrarDesde(IP, "Clínica Ny", "ny@example.com").getResponse().getStatus())
                .isEqualTo(201);
        RELOJ.avanzar(Duration.ofSeconds(61));

        MvcResult rechazo = registrarDesde(IP, "Clínica Xi", "xi@example.com");

        assertThat(rechazo.getResponse().getStatus())
                .as("ninguna ventana corta se llenó: la que rechaza es la cuota del día")
                .isEqualTo(429);
        assertThat(Long.parseLong(rechazo.getResponse().getHeader(HttpHeaders.RETRY_AFTER)))
                .as("lo que falta es casi un día, no un minuto: es la cuota diaria la que se agotó")
                .isGreaterThan(60L);
    }

    @Test
    @DisplayName("sin proxy de confianza, cambiar X-Forwarded-For en cada petición NO sirve para saltarse el límite")
    void sinProxyDeConfianzaLaCabeceraNoSirveParaSaltarseElLimite() throws Exception {
        assertThat(registrarConCabecera(IP, "203.0.113.1", "Clínica Omicron", "omicron@example.com")
                .getResponse().getStatus()).isEqualTo(201);
        assertThat(registrarConCabecera(IP, "203.0.113.2", "Clínica Pi", "pi@example.com")
                .getResponse().getStatus()).isEqualTo(201);

        assertThat(registrarConCabecera(IP, "203.0.113.3", "Clínica Rho", "rho@example.com")
                .getResponse().getStatus())
                .as("la cabecera se ignora: manda la dirección de la conexión, que es la misma")
                .isEqualTo(429);
    }

    @Test
    @DisplayName("una petición inválida al alta también consume: el contador mide intentos, no aciertos")
    void unaPeticionInvalidaTambienConsume() throws Exception {
        for (int intento = 0; intento < 2; intento++) {
            mockMvc.perform(desdeIp(post(RUTA_REGISTRO), IP)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(cuerpo("Clínica Sin Correo " + intento, "no-es-un-correo")))
                    .andExpect(status().isBadRequest());
        }

        assertThat(registrarDesde(IP, "Clínica Tau", "tau@example.com").getResponse().getStatus())
                .as("dos cuerpos inválidos gastaron los dos intentos del minuto")
                .isEqualTo(429);
    }

    @Test
    @DisplayName("el límite se cuenta por IP de la conexión y no por nombre de clínica ni correo")
    void elLimiteNoDistinguePorCuerpo() throws Exception {
        assertThat(registrarDesde(IP, "Clínica Sigma", "sigma@example.com").getResponse().getStatus())
                .isEqualTo(201);

        assertThat(registrarDesde(IP, "Otra Clínica Totalmente Distinta", "otro@example.com")
                .getResponse().getStatus()).isEqualTo(201);

        assertThat(registrarDesde(IP, "Tercera Clínica Distinta", "tercera@example.com")
                .getResponse().getStatus())
                .as("el contador es de la IP, no del cuerpo")
                .isEqualTo(429);
    }

    private MvcResult registrarDesde(String ip, String nombreClinica, String correo) throws Exception {
        return mockMvc.perform(desdeIp(post(RUTA_REGISTRO), ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(nombreClinica, correo)))
                .andReturn();
    }

    private MvcResult registrarConCabecera(String ip, String ipReenviada, String nombreClinica,
            String correo) throws Exception {
        return mockMvc.perform(desdeIp(post(RUTA_REGISTRO), ip)
                        .header(CABECERA_REENVIADA, ipReenviada)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(nombreClinica, correo)))
                .andReturn();
    }

    /**
     * Construye una petición de alta con la <em>URI cruda</em> indicada, sin que MockMvc la vuelva a
     * codificar.
     *
     * <p>El constructor de peticiones de MockMvc expande la ruta como plantilla de URI, así que un
     * {@code %} escrito en la ruta se enviaría como {@code %25}: eso probaría una ruta con un carácter
     * literal distinto, no una variante codificada. Aquí se fija la URI ya codificada en el
     * posprocesador, que es lo más parecido a lo que llega desde un cliente real.</p>
     *
     * @param rutaCruda URI tal como viaja en la petición, con sus secuencias {@code %XX}
     * @param ip        dirección de la conexión simulada
     * @return la petición lista para ejecutar
     */
    private static MockHttpServletRequestBuilder altaEnRutaCruda(String rutaCruda, String ip) {
        return post(FiltroDeLimiteDeRegistro.RUTA_REGISTRO).with(peticion -> {
            int finDeLaRuta = rutaCruda.indexOf('?');
            if (finDeLaRuta >= 0) {
                peticion.setRequestURI(rutaCruda.substring(0, finDeLaRuta));
                peticion.setQueryString(rutaCruda.substring(finDeLaRuta + 1));
            } else {
                peticion.setRequestURI(rutaCruda);
            }
            peticion.setRemoteAddr(ip);
            return peticion;
        });
    }

    /**
     * Fija la dirección de la conexión de la petición simulada, que es la que el limitador usa cuando
     * no hay proxy de confianza.
     *
     * @param constructor petición simulada
     * @param ip          dirección de origen
     * @return la misma petición con la dirección fijada
     */
    static MockHttpServletRequestBuilder desdeIp(MockHttpServletRequestBuilder constructor, String ip) {
        return constructor.with(peticion -> {
            peticion.setRemoteAddr(ip);
            return peticion;
        });
    }

    private static String cuerpo(String nombreClinica, String correo) {
        return """
                {"nombreClinica":"%s","plan":"CLINICA",
                 "nombreAdmin":"Administración","correoAdmin":"%s"}
                """.formatted(nombreClinica, correo);
    }
}
