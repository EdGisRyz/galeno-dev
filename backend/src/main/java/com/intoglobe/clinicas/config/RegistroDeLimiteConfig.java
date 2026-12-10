package com.intoglobe.clinicas.config;

import java.time.Clock;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.web.cors.CorsConfigurationSource;

import com.intoglobe.clinicas.security.limite.FiltroDeLimiteDeRegistro;
import com.intoglobe.clinicas.security.limite.PropiedadesDelLimite;
import com.intoglobe.clinicas.security.limite.RegistroDeIntentosPorIp;

import jakarta.servlet.DispatcherType;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cablea el límite de tasa del registro público de clínicas (H7, ADR-018).
 *
 * <h2>Por qué un filtro de servlet y no un filtro de la cadena de seguridad</h2>
 *
 * <p>El registro público es la única escritura anónima de la API y su cadena de seguridad ya la deja
 * pasar ({@code SecurityConfig} abre exactamente ese verbo y esa ruta). Lo que hay que frenar ocurre
 * <em>antes</em> de que la petición llegue al controlador: crear la organización, su administrador y
 * consumir un slug. Un filtro de servlet registrado aquí, con orden
 * {@link Ordered#HIGHEST_PRECEDENCE}, corre antes que {@code springSecurityFilterChain} (orden
 * {@code -100}) y antes de cualquier acceso a la base, y no obliga a tocar la cadena de seguridad ni
 * el controlador.</p>
 *
 * <p><strong>El filtro se registra para todas las rutas y decide él mismo.</strong> Un patrón de URL
 * exacto parece más prolijo, pero no sirve para esto: el contenedor decodifica la ruta <em>antes</em> de
 * casar el patrón, así que {@code /registro-clinic%61} entra al filtro, y una comparación de cadenas
 * sobre {@code getRequestURI()} —que va codificado— lo dejaría salir sin consumir cupo. Esa fue la
 * primera versión de este cambio, y el límite se esquivaba con un {@code %}. Ahora el registro es
 * {@code /*} y la decisión la toma {@link com.intoglobe.clinicas.security.limite.RutaDeRegistro} sobre
 * la ruta normalizada: una sola definición, la misma en cualquier contenedor y en las pruebas.</p>
 *
 * <p>El despacho se acota a {@code REQUEST}: un reenvío de error no es un intento y el mismo request no
 * se evalúa dos veces. El verbo lo comprueba el filtro, porque el patrón de URL no distingue métodos:
 * así un {@code GET} sobre la misma ruta —que la cadena responde con {@code 401}— no gasta cuota.</p>
 *
 * @see PropiedadesDelLimite
 * @see FiltroDeLimiteDeRegistro
 */
@Configuration
public class RegistroDeLimiteConfig {

    /** Nombre con el que se registra el filtro; aparece en el arranque del contenedor. */
    private static final String NOMBRE_DEL_FILTRO = "filtroDeLimiteDeRegistro";

    /**
     * Publica las tres propiedades ya validadas.
     *
     * <p>La lectura ocurre al construir el bean, es decir durante el arranque: un valor inválido
     * detiene el contexto en vez de descubrirse en la primera petición pública.</p>
     *
     * @param entorno entorno de la aplicación
     * @return las propiedades del límite
     * @throws IllegalStateException si un límite no es un entero positivo
     */
    @Bean
    public PropiedadesDelLimite propiedadesDelLimite(Environment entorno) {
        return PropiedadesDelLimite.desdeEntorno(entorno);
    }

    /**
     * Crea el estado del límite: intentos por IP y cuota global de altas, en memoria del proceso.
     *
     * @param propiedades límites configurados
     * @param relojes     proveedor de relojes; si la aplicación no declara uno se usa el del sistema.
     *                    Se recibe como proveedor para que una prueba pueda inyectar un reloj que
     *                    avanza a mano sin dormir el hilo
     * @return el registro de intentos
     */
    @Bean
    public RegistroDeIntentosPorIp registroDeIntentosPorIp(PropiedadesDelLimite propiedades,
            ObjectProvider<Clock> relojes) {
        return new RegistroDeIntentosPorIp(propiedades.intentosPorMinuto(), propiedades.intentosPorDia(),
                propiedades.cuotaDeAltasPorDia(), propiedades.maximoDeIps(),
                relojes.getIfAvailable(Clock::systemUTC));
    }

    /**
     * Registra el filtro del límite delante de la cadena de seguridad.
     *
     * @param registro      estado del límite
     * @param propiedades   límites configurados y confianza en el proxy
     * @param jsonMapper    serializador con el que se escribe el {@code ErrorResponse} del {@code 429}
     * @param origenesCors  fuente de la política CORS de la aplicación, para que el rechazo llegue
     *                      legible al navegador del frontend. Se pide por nombre —el bean de
     *                      {@code CorsConfig}— porque el introspector de MVC también implementa
     *                      {@code CorsConfigurationSource} y no es el que se quiere
     * @return el registro del filtro, con su orden y su patrón de URL
     */
    @Bean
    public FilterRegistrationBean<FiltroDeLimiteDeRegistro> filtroDeLimiteDeRegistro(
            RegistroDeIntentosPorIp registro, PropiedadesDelLimite propiedades, JsonMapper jsonMapper,
            @Qualifier("corsConfigurationSource") CorsConfigurationSource origenesCors) {
        FilterRegistrationBean<FiltroDeLimiteDeRegistro> registracion = new FilterRegistrationBean<>(
                new FiltroDeLimiteDeRegistro(registro, propiedades, jsonMapper, origenesCors));
        registracion.setName(NOMBRE_DEL_FILTRO);
        // Antes de springSecurityFilterChain (-100) y, por lo tanto, antes de que nada toque la base.
        registracion.setOrder(Ordered.HIGHEST_PRECEDENCE);
        // Todas las rutas: la coincidencia la resuelve el filtro sobre la ruta decodificada, porque el
        // patrón del contenedor y getRequestURI() no coinciden en su forma de codificar.
        registracion.addUrlPatterns("/*");
        // Solo el despacho normal: un reenvío de error no es un intento de registro.
        registracion.setDispatcherTypes(DispatcherType.REQUEST);
        return registracion;
    }
}
