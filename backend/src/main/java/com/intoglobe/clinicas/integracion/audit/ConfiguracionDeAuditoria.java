package com.intoglobe.clinicas.integracion.audit;

import java.util.Locale;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Elige la implementación del registro de auditoría según {@code audit.integracion.modo}.
 *
 * <p><strong>Dos modos, uno de ellos cerrado a propósito.</strong></p>
 * <ul>
 *   <li>{@code local} —el valor por omisión, también cuando la propiedad no está— publica
 *       {@link AuditoriaLocal}: una línea estructurada por evento en el logger dedicado
 *       {@value AuditoriaLocal#NOMBRE_DEL_LOGGER}. Es el modo del desarrollo, de la suite de
 *       pruebas y hoy también el único que registra algo.</li>
 *   <li>{@code plataforma} <strong>aborta el arranque</strong>. No es un modo a medio construir
 *       que funcione por casualidad: el contrato HTTP del servicio de auditoría de InToGlobe
 *       —endpoint, cabeceras y cuerpo— no está publicado, así que la llamada no se puede
 *       escribir. Un arranque que se levante igual haría creer que los accesos a pacientes ya se
 *       envían a la plataforma, cuando no se envían a ninguna parte más que al log.</li>
 * </ul>
 *
 * <p>Un valor que no sea ninguno de los dos también aborta el arranque: una errata en la
 * propiedad no puede caer en el modo local por descarte, porque en un entorno real eso dejaría la
 * trazabilidad donde nadie la recoge.</p>
 *
 * <p><strong>Qué exigirá el contrato real.</strong> Lo único confirmado hoy por
 * {@code INTEGRACION-STAGING-vitalix.md} es lo siguiente, y está aquí para que el adaptador se
 * escriba en un solo archivo cuando el contrato llegue:</p>
 * <ul>
 *   <li>La URL base es la de {@code audit.service.url}, <em>sin</em> {@code /api/v1}: el
 *       prefijo de versión es parte del endpoint que falta, no de la configuración.</li>
 *   <li>La autenticación viaja en la cabecera {@code X-Api-Key}, con la clave del tenant en
 *       {@code configuracion_tenant.audit_api_key}. Esa clave no se registra en claro ni se
 *       incluye en ningún mensaje de error o de log.</li>
 *   <li>El envío es <em>fire-and-forget</em> con un tiempo de espera corto, del orden de dos
 *       segundos: la respuesta clínica no espera al servicio de auditoría y su fallo no la
 *       bloquea (S5).</li>
 *   <li>El evento que se envía es el {@link EventoDeAuditoria} ya construido —actor, tenant,
 *       acción, recurso, objeto y momento—: el adaptador traduce, no decide qué se audita.</li>
 * </ul>
 *
 * <p>El detalle del contrato que falta está en {@code services/audit/docs/INTEGRACION.md}; en
 * cuanto exista, la rama {@code plataforma} de {@link #registroDeAuditoria(Environment)} devuelve
 * el adaptador y nadie más cambia: ni los servicios que auditan, ni sus pruebas.</p>
 */
@Configuration
public class ConfiguracionDeAuditoria {

    /** Propiedad que elige la implementación del puerto. */
    public static final String PROPIEDAD_MODO = "audit.integracion.modo";

    /** Modo por omisión: una línea por evento en el logger dedicado. */
    public static final String MODO_LOCAL = "local";

    /** Modo contra la plataforma: hoy aborta el arranque. */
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

    /**
     * Mensaje del arranque fallido con un modo desconocido.
     */
    static final String MENSAJE_MODO_DESCONOCIDO =
            "Configuración de integración inválida: audit.integracion.modo solo admite local o plataforma";

    /**
     * Publica el puerto de auditoría que corresponde al modo configurado.
     *
     * @param entorno entorno de la aplicación, del que se lee {@code audit.integracion.modo}
     * @return la implementación del puerto; hoy solo puede ser la local
     * @throws IllegalStateException si el modo es {@code plataforma} —el contrato HTTP todavía no
     *                               existe— o si el valor no es ninguno de los dos admitidos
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
     * <p>Hoy no hay nada que escribir: falta el contrato documentado en
     * {@code services/audit/docs/INTEGRACION.md}. Este método existe para que el fallo esté en el
     * arranque y no en el primer acceso a un paciente, y para que el día que el contrato llegue el
     * cambio sea este cuerpo y ningún otro. Deberá:</p>
     * <ol>
     *   <li>resolver el endpoint sobre {@code audit.service.url}, que llega <em>sin</em>
     *       {@code /api/v1};</li>
     *   <li>enviar la cabecera {@code X-Api-Key} con la clave del tenant, sin registrarla ni
     *       incluirla en mensajes de error;</li>
     *   <li>traducir el {@link EventoDeAuditoria} al cuerpo que pida el contrato, sin añadir
     *       contenido clínico;</li>
     *   <li>no bloquear la respuesta: tiempo de espera del orden de dos segundos y fallo
     *       silencioso —con aviso en el log y sin credenciales— porque la auditoría es
     *       <em>fire-and-forget</em>.</li>
     * </ol>
     *
     * @return nunca devuelve nada: el contrato no existe
     * @throws IllegalStateException siempre, con el mensaje que nombra la limitación y el
     *                               documento que falta
     */
    private static RegistroDeAuditoria auditoriaHaciaLaPlataforma() {
        throw new IllegalStateException(MENSAJE_PLATAFORMA_NO_DISPONIBLE);
    }
}
