package com.intoglobe.clinicas.config;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.ZoneId;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * El reloj de la clínica: el único instante con el que se decide si una cita ya empezó y con el que se fecha
 * un cierre.
 *
 * <p>No es el del servidor porque la agenda se interpreta en la zona de la clínica y un despliegue en UTC
 * fecharía en otro día lo que la clínica lee como hoy; tenerlo en un bean permite además fijarlo en las
 * pruebas.</p>
 */
// Nombre propio para que el bean que importa se quede con `relojDeLaClinica`.
@Configuration("configuracionDelRelojDeLaClinica")
public class RelojDeLaClinica {

    /** La zona de la clínica: la misma con la que el módulo de citas interpreta los bloques de horario. */
    public static final String PROPIEDAD_ZONA_HORARIA = "app.citas.zona-horaria";

    /** Nombre con el que se inyecta: el limitador del registro resuelve su reloj por tipo y aporta el suyo. */
    public static final String NOMBRE_DEL_RELOJ = "relojDeLaClinica";

    /** Nombra la propiedad y la decisión: una errata no puede degradar en silencio a UTC. */
    private static final String MENSAJE_ZONA_HORARIA_INVALIDA =
            "Configuración de citas inválida: " + PROPIEDAD_ZONA_HORARIA
                    + " debe ser una zona horaria IANA —por ejemplo America/Mexico_City— y no puede quedar "
                    + "en blanco. Una zona inválida no cae a UTC: la agenda quedaría en otra hora";

    /**
     * El bean se pide por nombre —{@code defaultCandidate = false}— para no competir por tipo con el reloj
     * que el limitador del registro recibe de sus pruebas.
     *
     * @param entorno entorno de la aplicación, del que sale la zona de la clínica
     * @return el reloj del sistema en la zona de la clínica
     */
    @Bean(name = NOMBRE_DEL_RELOJ, defaultCandidate = false)
    public Clock relojDeLaClinica(Environment entorno) {
        return Clock.system(zonaDeLaClinica(entorno));
    }

    /**
     * Se valida al construir el bean: una zona inválida o en blanco aborta el arranque en vez de degradar a
     * UTC. La propiedad ausente toma la zona del despliegue.
     */
    private static ZoneId zonaDeLaClinica(Environment entorno) {
        String valor = entorno.getProperty(PROPIEDAD_ZONA_HORARIA);
        if (valor == null) {
            return ZoneId.systemDefault();
        }
        if (valor.isBlank()) {
            throw new IllegalStateException(MENSAJE_ZONA_HORARIA_INVALIDA);
        }
        try {
            return ZoneId.of(valor.trim());
        } catch (DateTimeException excepcion) {
            throw new IllegalStateException(
                    MENSAJE_ZONA_HORARIA_INVALIDA + " (valor recibido: " + valor + ")", excepcion);
        }
    }
}
