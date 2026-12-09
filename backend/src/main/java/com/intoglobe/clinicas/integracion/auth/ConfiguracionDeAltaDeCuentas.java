package com.intoglobe.clinicas.integracion.auth;

import java.util.Locale;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Elige la implementación del alta de cuentas según {@code auth.integracion.modo}.
 *
 * <p><strong>Dos modos, uno de ellos cerrado a propósito.</strong></p>
 * <ul>
 *   <li>{@code local} —el valor por omisión, también cuando la propiedad no está— usa
 *       {@link RegistroLocalDeCuentas}: genera la identidad en el proceso, que es lo que necesita el
 *       emisor de desarrollo. Es el modo de todo el desarrollo y de la suite de pruebas.</li>
 *   <li>{@code plataforma} <strong>aborta el arranque</strong>. No es un modo a medio construir que
 *       funcione de casualidad: mientras el contrato de alta del AuthService no esté disponible no se
 *       puede escribir la llamada, y un arranque que se levante igual haría creer que contra staging
 *       las cuentas reales ya se crean. El fallo es en el arranque y no en el primer registro porque
 *       el operador tiene que enterarse al desplegar, no cuando una clínica intenta registrarse.</li>
 * </ul>
 *
 * <p>Un valor que no sea ninguno de los dos también aborta el arranque: un error de escritura en la
 * propiedad no puede terminar en el modo local por descarte, porque eso sería enviar cuentas de
 * producción a una identidad inventada.</p>
 *
 * <p>El estado de la limitación, el documento que falta y cómo se verificará a mano están en
 * {@code docs/limitacion-alta-de-cuentas-auth.md}.</p>
 */
@Configuration
public class ConfiguracionDeAltaDeCuentas {

    /** Propiedad que elige la implementación del puerto. */
    public static final String PROPIEDAD_MODO = "auth.integracion.modo";

    /** Modo por omisión: identidad generada en el proceso. */
    public static final String MODO_LOCAL = "local";

    /** Modo contra la plataforma: hoy aborta el arranque. */
    public static final String MODO_PLATAFORMA = "plataforma";

    /**
     * Mensaje del arranque fallido en modo {@code plataforma}: nombra la limitación, el documento
     * que falta y la salida, para que nadie lo lea como un error de configuración de su entorno.
     */
    static final String MENSAJE_PLATAFORMA_NO_DISPONIBLE =
            "Configuración de integración inválida: auth.integracion.modo=plataforma todavía no está "
            + "disponible. Falta el contrato del alta de cuentas del AuthService de InToGlobe (el POST "
            + "que registra la cuenta y devuelve el sub que se persiste en usuario.auth_user_id), así que "
            + "el backend no puede crear cuentas reales contra la plataforma. El estado de la limitación "
            + "está en docs/limitacion-alta-de-cuentas-auth.md. Use auth.integracion.modo=local mientras "
            + "el contrato no exista";

    /**
     * Mensaje del arranque fallido con un modo desconocido.
     */
    static final String MENSAJE_MODO_DESCONOCIDO =
            "Configuración de integración inválida: auth.integracion.modo solo admite local o plataforma";

    /**
     * Publica el puerto del alta de cuentas que corresponde al modo configurado.
     *
     * @param entorno entorno de la aplicación, del que se lee {@code auth.integracion.modo}
     * @return la implementación del puerto; hoy solo puede ser la local
     * @throws IllegalStateException si el modo es {@code plataforma} —el contrato de alta todavía no
     *                               existe— o si el valor no es ninguno de los dos admitidos
     */
    @Bean
    public RegistroDeCuentasDeIdentidad registroDeCuentasDeIdentidad(Environment entorno) {
        String modo = entorno.getProperty(PROPIEDAD_MODO, MODO_LOCAL).trim().toLowerCase(Locale.ROOT);
        return switch (modo) {
            case MODO_LOCAL -> new RegistroLocalDeCuentas();
            case MODO_PLATAFORMA -> throw new IllegalStateException(MENSAJE_PLATAFORMA_NO_DISPONIBLE);
            default -> throw new IllegalStateException(MENSAJE_MODO_DESCONOCIDO + ": " + modo);
        };
    }
}
