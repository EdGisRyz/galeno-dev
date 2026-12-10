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
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * El límite del registro cuando la instancia sí está detrás de un proxy de confianza (H7).
 *
 * <p>{@code app.seguridad.confiar-en-proxy=true} es la otra mitad de la decisión: con un proxy
 * delante, la dirección de la conexión es <em>la del proxy</em> y todas las peticiones del mundo
 * caerían en la misma clave, así que el límite dejaría de distinguir clientes. En ese caso, y solo en
 * ese, la IP del cliente sale de la primera entrada de {@code X-Forwarded-For}.</p>
 *
 * <p>El caso contrario —creer la cabecera sin proxy— lo fija
 * {@link LimiteDeRegistroPublicoTest}: allí la misma cabecera con valores distintos no sirve para
 * saltarse el límite. Las dos pruebas existen para que el valor por omisión no se cambie sin darse
 * cuenta de que hay que desplegar un proxy delante.</p>
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:limite_registro_proxy;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "app.seguridad.limite.registro.intentos-por-minuto=2",
        "app.seguridad.limite.registro.intentos-por-dia=3",
        "app.seguridad.confiar-en-proxy=true"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LimiteDeRegistroConProxyDeConfianzaTest {

    private static final RelojDePrueba RELOJ = new RelojDePrueba();

    private static final String RUTA_REGISTRO = "/api/v1/onboarding/registro-clinica";
    private static final String CABECERA_REENVIADA = "X-Forwarded-For";

    /**
     * Reloj de pruebas para el limitador, igual que en la prueba sin proxy.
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

    @BeforeEach
    void partirDeUnLimitadorVacio() {
        RELOJ.avanzar(Duration.ofDays(2));
    }

    @Test
    @DisplayName("con proxy de confianza el límite se agrupa por la IP de la cabecera, no por la del proxy")
    void conProxyDeConfianzaElLimiteSeAgrupaPorLaCabecera() throws Exception {
        assertThat(registrar("10.0.0.1", "203.0.113.7", "Clínica Proxy Uno", "proxy1@example.com")
                .getResponse().getStatus()).isEqualTo(201);
        assertThat(registrar("10.0.0.2", "203.0.113.7, 10.0.0.2", "Clínica Proxy Dos", "proxy2@example.com")
                .getResponse().getStatus())
                .as("otra conexión del mismo proxy, mismo cliente detrás: sigue contando para el mismo cupo")
                .isEqualTo(201);

        assertThat(registrar("10.0.0.3", "203.0.113.7", "Clínica Proxy Tres", "proxy3@example.com")
                .getResponse().getStatus())
                .as("la tercera del cliente 203.0.113.7 se rechaza aunque venga de otra conexión del proxy")
                .isEqualTo(429);
    }

    @Test
    @DisplayName("con proxy de confianza otro cliente de la cabecera no se ve afectado")
    void conProxyDeConfianzaOtroClienteTieneSuPropioCupo() throws Exception {
        assertThat(registrar("10.0.0.1", "203.0.113.7", "Clínica Proxy Alfa", "proxyalfa@example.com")
                .getResponse().getStatus()).isEqualTo(201);
        assertThat(registrar("10.0.0.1", "203.0.113.7", "Clínica Proxy Beta", "proxybeta@example.com")
                .getResponse().getStatus()).isEqualTo(201);
        assertThat(registrar("10.0.0.1", "203.0.113.7", "Clínica Proxy Gamma", "proxygamma@example.com")
                .getResponse().getStatus()).isEqualTo(429);

        assertThat(registrar("10.0.0.1", "203.0.113.8", "Clínica Proxy Delta", "proxydelta@example.com")
                .getResponse().getStatus())
                .as("otro cliente detrás del mismo proxy tiene su propio cupo")
                .isEqualTo(201);
    }

    @Test
    @DisplayName("con proxy de confianza una cabecera que no es una dirección cae en la conexión y agrupa")
    void conProxyDeConfianzaUnaCabeceraInvalidaAgrupaPorLaConexion() throws Exception {
        assertThat(registrar("10.0.0.9", "no-es-una-ip", "Clínica Proxy Epsilon", "proxyepsilon@example.com")
                .getResponse().getStatus()).isEqualTo(201);
        assertThat(registrar("10.0.0.9", "tampoco", "Clínica Proxy Zeta", "proxyzeta@example.com")
                .getResponse().getStatus()).isEqualTo(201);

        assertThat(registrar("10.0.0.9", "sigue-siendo-basura", "Clínica Proxy Eta", "proxyeta@example.com")
                .getResponse().getStatus())
                .as("sin IP válida en la cabecera manda la conexión, que es la misma: sin intentos extra")
                .isEqualTo(429);
    }

    private MvcResult registrar(String ipDeLaConexion, String ipReenviada, String nombreClinica,
            String correo) throws Exception {
        return mockMvc.perform(LimiteDeRegistroPublicoTest
                        .desdeIp(post(RUTA_REGISTRO), ipDeLaConexion)
                        .header(CABECERA_REENVIADA, ipReenviada)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombreClinica":"%s","plan":"CLINICA",
                                 "nombreAdmin":"Administración","correoAdmin":"%s"}
                                """.formatted(nombreClinica, correo)))
                .andReturn();
    }
}
