package com.intoglobe.clinicas.security.limite;

import java.io.IOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.filter.OncePerRequestFilter;

import com.intoglobe.clinicas.security.SecurityErrorResponder;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * Filtro que aplica el límite de tasa al registro público de clínicas (ADR-018).
 *
 * <p>Corre antes de la cadena de seguridad y antes de la base: lo que el ataque agota no es la CPU
 * sino el espacio de slugs y de organizaciones, así que el rechazo tiene que ocurrir antes de que
 * {@code OnboardingService} escriba nada. Solo mira el {@code POST} del alta y compara la ruta
 * <strong>decodificada</strong> ({@link RutaDeRegistro}): comparar {@code getRequestURI()} dejaba
 * pasar {@code /registro-clinic%61} sin consumir cupo, que fue un bypass real.</p>
 *
 * <p>El {@code 429} se escribe con el contrato de error de la casa —{@link SecurityErrorResponder}
 * más {@code Retry-After}, no el cuerpo por omisión de Spring, que rompería el contrato único
 * (ADR-013)— y a través del mismo {@link CorsFilter} de la aplicación: como el filtro corre antes de
 * la cadena, sin eso el navegador no podría leer ni el estado ni el plazo.</p>
 */
public class FiltroDeLimiteDeRegistro extends OncePerRequestFilter {

    /** Ruta exacta del alta pública. La cadena de seguridad la abre con el mismo verbo. */
    public static final String RUTA_REGISTRO = RutaDeRegistro.RUTA;

    /**
     * Mensaje del {@code 429} por IP: qué pasó, sin decir cuál de las dos dimensiones por IP se agotó
     * ni cuál es el límite.
     */
    public static final String MENSAJE_LIMITE_EXCEDIDO =
            "Se alcanzó el límite de intentos de registro. Vuelve a intentarlo más tarde";

    /**
     * Mensaje del {@code 429} por la cuota global de altas: este sí nombra la cuota y la limitación que
     * la hace necesaria, porque es un techo del servicio y no un castigo al cliente.
     */
    public static final String MENSAJE_CUOTA_DE_ALTAS_EXCEDIDA =
            "Se alcanzó la cuota diaria de altas del registro público. Vuelve a intentarlo mañana. "
                    + "Mientras no exista verificación de correo, esa cuota es el límite de clínicas nuevas por día";

    private static final Logger REGISTRO = LoggerFactory.getLogger(FiltroDeLimiteDeRegistro.class);

    private final RegistroDeIntentosPorIp registro;
    private final PropiedadesDelLimite propiedades;
    private final JsonMapper jsonMapper;
    private final CorsFilter cors;

    /**
     * Crea el filtro.
     *
     * @param registro     estado del límite, compartido por todas las peticiones del proceso
     * @param propiedades  límites configurados y confianza en el proxy
     * @param jsonMapper   serializador con el que se escribe el {@code ErrorResponse}
     * @param origenesCors fuente de la política CORS de la aplicación, para que el rechazo llegue
     *                     legible al navegador del frontend
     */
    public FiltroDeLimiteDeRegistro(RegistroDeIntentosPorIp registro, PropiedadesDelLimite propiedades,
            JsonMapper jsonMapper, CorsConfigurationSource origenesCors) {
        this.registro = registro;
        this.propiedades = propiedades;
        this.jsonMapper = jsonMapper;
        this.cors = new CorsFilter(origenesCors);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest peticion, HttpServletResponse respuesta,
            FilterChain cadena) throws ServletException, IOException {
        String ip = DireccionDeOrigen.resolver(peticion.getRemoteAddr(),
                peticion.getHeader(DireccionDeOrigen.CABECERA_REENVIADA), propiedades.confiarEnProxy());

        DecisionDeLimite decision = registro.evaluar(ip);
        if (decision.permitido()) {
            cadena.doFilter(peticion, respuesta);
            return;
        }

        REGISTRO.warn("Límite del registro público excedido: origen={} {} {} motivo={} reintento={}s",
                ip, peticion.getMethod(), peticion.getRequestURI(), decision.motivo(),
                decision.segundosParaReintentar());

        // El rechazo pasa por el filtro CORS: si no, el navegador no lee el estado ni el Retry-After.
        cors.doFilter(peticion, respuesta, (solicitud, respuestaConCors) -> escribirRechazo(
                (HttpServletRequest) solicitud, (HttpServletResponse) respuestaConCors, decision));
    }

    private void escribirRechazo(HttpServletRequest peticion, HttpServletResponse respuesta,
            DecisionDeLimite decision) throws IOException {
        respuesta.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(decision.segundosParaReintentar()));
        SecurityErrorResponder.escribir(peticion, respuesta, HttpStatus.TOO_MANY_REQUESTS,
                mensajeDe(decision.motivo()), jsonMapper);
    }

    /**
     * Elige el mensaje del rechazo.
     *
     * @param motivo dimensión que se agotó
     * @return el mensaje de la cuota global, o el genérico del límite por IP
     */
    private static String mensajeDe(MotivoDeRechazo motivo) {
        return motivo == MotivoDeRechazo.CUOTA_GLOBAL_DE_ALTAS
                ? MENSAJE_CUOTA_DE_ALTAS_EXCEDIDA
                : MENSAJE_LIMITE_EXCEDIDO;
    }

    /**
     * Decide si la petición es el alta pública y, por lo tanto, si consume cupo.
     *
     * <p>Aquí solo se comprueba el verbo: la ruta la resuelve {@link RutaDeRegistro} sobre la ruta
     * decodificada, porque el patrón de URL del registro deja pasar las variantes que el contenedor
     * decodifica y mapea al mismo controlador.</p>
     *
     * @param peticion petición en curso
     * @return {@code true} si la petición no es el alta y no debe consumir cupo
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest peticion) {
        return !HttpMethod.POST.matches(peticion.getMethod())
                || !RutaDeRegistro.esElAlta(peticion.getRequestURI(), peticion.getContextPath());
    }
}
