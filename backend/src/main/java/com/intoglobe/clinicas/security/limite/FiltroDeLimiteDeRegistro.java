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
 * Filtro que aplica el límite de tasa al registro público de clínicas (H7, ADR-018).
 *
 * <h2>Dónde se aplica, y por qué ahí</h2>
 *
 * <p>Es un filtro de servlet registrado <strong>antes de la cadena de seguridad</strong> que actúa
 * solo sobre el verbo {@code POST} y sobre la ruta del alta. Se elige ese punto por tres razones:</p>
 * <ul>
 *   <li><strong>Antes de la cadena de seguridad</strong> porque el registro es público: la cadena no
 *       tiene nada que decidir sobre esta petición y todo lo que hace (crear el contexto, resolver el
 *       token ausente) es trabajo que un rechazo no necesita.</li>
 *   <li><strong>Antes de la base</strong> porque el recurso que el ataque agota no es la CPU: es el
 *       espacio de slugs y de organizaciones. Un rechazo tiene que ocurrir antes de que
 *       {@code OnboardingService} escriba la organización, su administrador y consuma un slug. Por eso
 *       el filtro no llama al servicio ni consulta el repositorio: si responde {@code 429}, la cadena
 *       no sigue.</li>
 *   <li><strong>Sobre la ruta del alta y solo el verbo {@code POST}</strong> para no gastar cuota en
 *       peticiones que no son altas: entrar al listado de pacientes, pedir el catálogo de planes o un
 *       {@code OPTIONS} de preflight no son intentos de registro y no deben contar. La ruta se compara
 *       <strong>decodificada y normalizada</strong> ({@link RutaDeRegistro}), no como llega: comparar
 *       {@code getRequestURI()} —codificado— dejaba pasar {@code /registro-clinic%61} sin consumir cupo
 *       y fue un bypass real de la primera versión de este filtro.</li>
 * </ul>
 *
 * <h2>La respuesta es la del contrato de error</h2>
 *
 * <p>Un {@code 429} por omisión de Spring traería el cuerpo del framework ({@code timestamp},
 * {@code status}, {@code path}) y rompería el contrato único de error (ADR-013). Aquí se escribe con
 * el mismo constructor que usan el {@code 401} y el {@code 403}
 * ({@link SecurityErrorResponder}), así que el cliente recibe el mismo {@code ErrorResponse} de
 * siempre, más la cabecera {@code Retry-After} con los segundos que faltan.</p>
 *
 * <p>El mensaje del límite por IP no distingue cuál de sus dos dimensiones se agotó: decirle al
 * cliente cuál es contarle cómo está configurado el limitador. El de la cuota global sí la nombra, y
 * nombra la limitación que la hace necesaria (no hay verificación de correo), porque no es un castigo
 * al cliente sino un techo del servicio. El motivo sí queda en el log, con la IP y la ruta, sin cuerpo
 * de la petición (R-SEG-10, ADR-014).</p>
 *
 * <h2>El rechazo también pasa por CORS</h2>
 *
 * <p>Como el filtro corre antes de la cadena de seguridad, y las cabeceras CORS las pone esa cadena,
 * un {@code 429} escrito aquí llegaría al navegador sin {@code Access-Control-Allow-Origin}: el
 * frontend no podría leer ni el estado ni el {@code Retry-After} y vería un error de red genérico. Por
 * eso el rechazo se escribe a través del mismo {@link CorsFilter} que usa la aplicación, construido con
 * la única {@link CorsConfigurationSource} del proyecto: la política CORS no se duplica, y una petición
 * sin {@code Origin} (curl, un cliente servidor) atraviesa el filtro sin cambios.</p>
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
     * Mensaje del {@code 429} por la cuota global de altas.
     *
     * <p>Este sí nombra la cuota y la limitación, a propósito: la cuota es un tope del servicio —no del
     * cliente— y decir «vuelve más tarde» sin más dejaría a una clínica legítima sin saber que el
     * registro está topado hasta mañana ni por qué. Mientras no exista verificación de correo, la cuota
     * es el único límite del número de clínicas que pueden nacer en un día, y el mensaje lo dice.</p>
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

        // El cuerpo y las cabeceras del rechazo se escriben por el filtro CORS: si no, el navegador
        // no podría leer ni el estado ni el Retry-After (ver el Javadoc de la clase).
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
     * <p><strong>Solo se comprueba el verbo: la ruta la resuelve {@link RutaDeRegistro} sobre la ruta
     * decodificada.</strong> Comparar {@code getRequestURI()} con la ruta esperada —o confiar en el
     * patrón de URL del registro del filtro, que cada contenedor resuelve a su manera— deja pasar
     * {@code /registro-clinic%61} y sus variantes sin consumir cupo: el contenedor las decodifica y las
     * mapea al mismo controlador, así que el límite se esquiva con un {@code %}. Por eso el filtro se
     * registra para todas las rutas y decide aquí, con la misma normalización que aplica el contenedor.
     * El costo es una comparación de cadenas por petición.</p>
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
