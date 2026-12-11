package com.intoglobe.clinicas.integracion.audit;

import java.util.Locale;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Elige la implementación del registro de auditoría según {@code audit.integracion.modo}.
 *
 * <p>{@code local} —el valor por omisión, también cuando la propiedad no está— publica
 * {@link AuditoriaLocal}, una línea por evento en el logger dedicado
 * {@value AuditoriaLocal#NOMBRE_DEL_LOGGER}. {@code plataforma} <strong>aborta el arranque</strong>: el
 * contrato HTTP del servicio de auditoría —endpoint, cabeceras y cuerpo— no está publicado, así que la
 * llamada no se puede escribir, y un arranque que se levante igual haría creer que los accesos a
 * pacientes ya se envían a la plataforma cuando solo van al log. Un valor distinto de los dos también
 * aborta: una errata en la propiedad no puede caer en el modo local por descarte, porque en un entorno
 * real eso dejaría la trazabilidad donde nadie la recoge (ADR-014).</p>
 *
 * <p><strong>Qué exigirá el contrato real</strong>, lo único confirmado hoy por
 * el documento de integración de la plataforma: la URL base es {@code audit.service.url} <em>sin</em>
 * {@code /api/v1}, porque el prefijo de versión es parte del endpoint que falta; la autenticación
 * viaja en {@code X-Api-Key} con la clave de {@code configuracion_tenant.audit_api_key}, que no se
 * registra en claro ni va en un mensaje de error; el envío es <em>fire-and-forget</em> con un tiempo de
 * espera corto; y el cuerpo es el {@link EventoDeAuditoria} ya construido, porque el adaptador traduce
 * y no decide qué se audita. El detalle que falta está en {@code services/audit/docs/INTEGRACION.md}.</p>
 */
@Configuration
public class ConfiguracionDeAuditoria {

    public static final String PROPIEDAD_MODO = "audit.integracion.modo";

    public static final String MODO_LOCAL = "local";

    public static final String MODO_PLATAFORMA = "plataforma";

    /**
     * Mensaje del arranque fallido en modo {@code plataforma}: nombra la limitación, el documento
     * que falta y la salida, para que nadie lo lea como un error de configuración de su entorno.
     */
    static final String MENSAJE_PLATAFORMA_NO_DISPONIBLE =
            "Configuración de integración inválida: audit.integracion.modo=plataforma todavía no está "
            + "disponible. Falta el contrato HTTP del servicio de auditoría de InToGlobe (endpoint, "
            + "cabeceras y cuerpo del evento), que debe estar en services/audit/docs/INTEGRACION.md, "
            + "así que el backend no puede enviar los eventos de acceso a la plataforma. Use "
            + "audit.integracion.modo=local mientras el contrato no exista: registra los mismos eventos "
            + "en el logger " + AuditoriaLocal.NOMBRE_DEL_LOGGER;

    static final String MENSAJE_MODO_DESCONOCIDO =
            "Configuración de integración inválida: audit.integracion.modo solo admite local o plataforma";

    /**
     * Publica el puerto de auditoría que corresponde al modo configurado.
     *
     * @param entorno entorno de la aplicación, del que se lee {@code audit.integracion.modo}
     * @return la implementación del puerto; hoy solo puede ser la local
     * @throws IllegalStateException si el modo es {@code plataforma} o si el valor no es ninguno de
     *                               los dos admitidos
     */
    @Bean
    public RegistroDeAuditoria registroDeAuditoria(Environment entorno) {
        String modo = entorno.getProperty(PROPIEDAD_MODO, MODO_LOCAL).trim().toLowerCase(Locale.ROOT);
        return switch (modo) {
            case MODO_LOCAL -> new AuditoriaLocal();
            case MODO_PLATAFORMA -> auditoriaHaciaLaPlataforma();
            default -> throw new IllegalStateException(MENSAJE_MODO_DESCONOCIDO + ": " + modo);
        };
    }

    /**
     * Punto único donde se escribirá el adaptador del servicio de auditoría de la plataforma.
     *
     * <p>Hoy solo falla, y falla en el arranque y no en el primer acceso a un paciente; el día que el
     * contrato llegue, el cambio es este cuerpo —resolver el endpoint, enviar {@code X-Api-Key},
     * traducir el evento sin contenido clínico y no bloquear la respuesta— y ningún otro.</p>
     *
     * @throws IllegalStateException siempre, con el mensaje que nombra la limitación y el documento
     *                               que falta
     */
    private static RegistroDeAuditoria auditoriaHaciaLaPlataforma() {
        throw new IllegalStateException(MENSAJE_PLATAFORMA_NO_DISPONIBLE);
    }
}
