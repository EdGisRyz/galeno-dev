package com.intoglobe.clinicas.integracion.auth;

import java.util.Locale;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Elige la implementación del alta de cuentas según {@code auth.integracion.modo}.
 *
 * <p>{@code local} —el valor por omisión, también cuando la propiedad no está— publica
 * {@link RegistroLocalDeCuentas}: genera la identidad en el proceso, que es lo que necesita el emisor
 * de desarrollo, y es el modo del desarrollo y de la suite. {@code plataforma} <strong>aborta el
 * arranque</strong>: sin el contrato de alta del AuthService la llamada no se puede escribir, y un
 * arranque que se levante igual haría creer que contra staging las cuentas reales ya se crean. El
 * fallo es al desplegar y no en el primer registro, porque es el operador quien tiene que
 * enterarse.</p>
 *
 * <p>Un valor distinto de los dos también aborta: una errata en la propiedad no puede terminar en el
 * modo local por descarte, porque eso sería enviar cuentas de producción a una identidad inventada. El
 * estado de la limitación y cómo se verifica a mano están en
 * {@code docs/limitacion-alta-de-cuentas-auth.md}.</p>
 */
@Configuration
public class ConfiguracionDeAltaDeCuentas {

    public static final String PROPIEDAD_MODO = "auth.integracion.modo";

    public static final String MODO_LOCAL = "local";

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

    static final String MENSAJE_MODO_DESCONOCIDO =
            "Configuración de integración inválida: auth.integracion.modo solo admite local o plataforma";

    /**
     * Publica el puerto del alta de cuentas que corresponde al modo configurado.
     *
     * @param entorno entorno de la aplicación, del que se lee {@code auth.integracion.modo}
     * @return la implementación del puerto; hoy solo puede ser la local
     * @throws IllegalStateException si el modo es {@code plataforma} o si el valor no es ninguno de
     *                               los dos admitidos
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
