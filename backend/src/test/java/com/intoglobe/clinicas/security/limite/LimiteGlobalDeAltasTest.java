package com.intoglobe.clinicas.security.limite;

import java.time.Clock;
import java.time.Duration;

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

import com.intoglobe.clinicas.repository.OrganizacionRepository;
import com.intoglobe.clinicas.repository.UsuarioRepository;
import com.intoglobe.clinicas.security.limite.FiltroDeLimiteDeRegistro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * La cuota global de altas del registro público (H7, ADR-018).
 *
 * <p>Las dos dimensiones por IP no topan el servicio: quien reparte sus intentos entre muchas IP —o
 * falsea la cabecera reenviada el día que alguien confíe en ella sin proxy— da de alta sin límite. La
 * cuota global es la tercera dimensión y no depende de la IP; es el techo que hoy hace las veces de la
 * verificación de correo que no existe. Esta prueba la agota con IP distintas para demostrar que no es
 * otro límite por IP disfrazado.</p>
 *
 * <p>La cuota se fija en dos altas y los límites por IP se dejan holgados: si el rechazo llega en la
 * tercera alta, cada una desde una IP diferente, solo la dimensión global puede ser la que corta. El
 * mensaje se comprueba entero porque es el único que nombra la cuota y la limitación.</p>
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:limite_global;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "app.seguridad.limite.registro.intentos-por-minuto=50",
        "app.seguridad.limite.registro.intentos-por-dia=50",
        "app.seguridad.limite.registro.cuota-de-altas-por-dia=2",
        "app.seguridad.confiar-en-proxy=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LimiteGlobalDeAltasTest {

    private static final RelojDePrueba RELOJ = new RelojDePrueba();

    private static final String RUTA_REGISTRO = FiltroDeLimiteDeRegistro.RUTA_REGISTRO;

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
     * Vacía el limitador entre métodos: al avanzar dos días, todo intento anterior sale de la ventana
     * diaria y también la cuota global, así que cada método empieza con el techo entero.
     */
    @BeforeEach
    void partirDeUnLimitadorVacio() {
        RELOJ.avanzar(Duration.ofDays(2));
    }

    @Test
    @DisplayName("la cuota global corta el alta aunque cada intento venga de una IP distinta")
    void laCuotaGlobalCortaAunqueCadaAltaVengaDeUnaIpDistinta() throws Exception {
        assertThat(registrar("198.51.100.11", "Clínica Global Uno", "global1@example.com")
                .getResponse().getStatus()).isEqualTo(201);
        assertThat(registrar("198.51.100.12", "Clínica Global Dos", "global2@example.com")
                .getResponse().getStatus()).isEqualTo(201);

        long organizacionesAntes = organizacionRepository.count();
        long cuentasAntes = usuarioRepository.count();

        MvcResult rechazo = registrar("198.51.100.13", "Clínica Global Tres", "global3@example.com");

        assertThat(rechazo.getResponse().getStatus())
                .as("la tercera alta del día no entra, venga de donde venga")
                .isEqualTo(429);
        assertThat(rechazo.getResponse().getHeader(HttpHeaders.RETRY_AFTER))
                .as("el techo del servicio se repone con la ventana diaria, no con la de un minuto")
                .isNotNull();
        assertThat(Long.parseLong(rechazo.getResponse().getHeader(HttpHeaders.RETRY_AFTER)))
                .isGreaterThan(60L);
        assertThat(organizacionRepository.count()).isEqualTo(organizacionesAntes);
        assertThat(usuarioRepository.count()).isEqualTo(cuentasAntes);
        assertThat(organizacionRepository.buscarPorSlug("clinica-global-tres"))
                .as("el rechazo no consume el slug")
                .isEmpty();
    }

    @Test
    @DisplayName("el rechazo por cuota global nombra la cuota y la limitación en el contrato de error")
    void elRechazoPorCuotaGlobalNombraLaCuotaYLaLimitacion() throws Exception {
        assertThat(registrar("198.51.100.21", "Clínica Cuota Uno", "cuota1@example.com")
                .getResponse().getStatus()).isEqualTo(201);
        assertThat(registrar("198.51.100.22", "Clínica Cuota Dos", "cuota2@example.com")
                .getResponse().getStatus()).isEqualTo(201);

        mockMvc.perform(LimiteDeRegistroPublicoTest
                        .desdeIp(post(RUTA_REGISTRO), "198.51.100.23")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("Clínica Cuota Tres", "cuota3@example.com")))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.codigo").value(429))
                .andExpect(jsonPath("$.mensaje").value(FiltroDeLimiteDeRegistro.MENSAJE_CUOTA_DE_ALTAS_EXCEDIDA))
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("cuota")))
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("verificación de correo")))
                .andExpect(jsonPath("$.ruta").value(RUTA_REGISTRO));
    }

    @Test
    @DisplayName("la cuota global se repone al pasar el día")
    void laCuotaGlobalSeReponeAlPasarElDia() throws Exception {
        assertThat(registrar("198.51.100.31", "Clínica Repuesta Uno", "repuesta1@example.com")
                .getResponse().getStatus()).isEqualTo(201);
        assertThat(registrar("198.51.100.32", "Clínica Repuesta Dos", "repuesta2@example.com")
                .getResponse().getStatus()).isEqualTo(201);
        assertThat(registrar("198.51.100.33", "Clínica Repuesta Tres", "repuesta3@example.com")
                .getResponse().getStatus()).isEqualTo(429);

        RELOJ.avanzar(Duration.ofHours(24).plusMinutes(1));

        assertThat(registrar("198.51.100.34", "Clínica Repuesta Cuatro", "repuesta4@example.com")
                .getResponse().getStatus())
                .as("un día después, el servicio vuelve a admitir altas")
                .isEqualTo(201);
    }

    private MvcResult registrar(String ip, String nombreClinica, String correo) throws Exception {
        return mockMvc.perform(LimiteDeRegistroPublicoTest.desdeIp(post(RUTA_REGISTRO), ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(nombreClinica, correo)))
                .andReturn();
    }

    private static String cuerpo(String nombreClinica, String correo) {
        return """
                {"nombreClinica":"%s","plan":"CLINICA",
                 "nombreAdmin":"Administración","correoAdmin":"%s"}
                """.formatted(nombreClinica, correo);
    }
}
