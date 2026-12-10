package com.intoglobe.clinicas.security.cifrado;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Arranque fail-closed de la llave maestra de cifrado (H4, ADR-017).
 *
 * <p>El contexto se niega a levantarse si {@code galeno.cifrado.llave-maestra}
 * ({@code GALENO_CIFRADO_LLAVE_MAESTRA}) falta, está vacía, no es base64 o no mide 32 bytes. La
 * coherencia con {@code auth.public.key} (ADR-009) es deliberada: un sistema clínico que arranca sin
 * la llave con la que cifró sus API keys no está degradado, está a punto de no poder leer lo que ya
 * guardó. Un fallo al guardar keys se nota tarde; un fallo al arrancar se nota ahora, y el mensaje
 * dice qué propiedad falta, cómo generar la llave y dónde está la decisión.</p>
 *
 * <p><strong>La comprobación no se condiciona a ningún perfil.</strong> El antecedente está en
 * {@code AuthKeyStartupConfig}: una comprobación con {@code @Profile("!test")} se desactiva con
 * {@code --spring.profiles.active=test} y deja la aplicación en un estado que no debería existir. El
 * perfil {@code test} recibe su llave de {@code src/test/resources/application-test.properties}, que
 * no viaja en el artefacto de producción; las pruebas que comprueban el rechazo pasan un valor vacío
 * por línea de comandos, que tiene más precedencia que el perfil.</p>
 *
 * <p>Además de validar, deja el cifrado en {@link LlaveMaestraDeCifrado}: es lo que permite que el
 * converter de JPA cifre sin conocer Spring, y lo que hace que un contexto sin llave falle en el
 * arranque en vez de en el primer tenant que se guarde.</p>
 */
@Configuration
public class CifradoStartupConfig {

    /**
     * Fuerza la lectura y la validación de la llave maestra durante el arranque.
     *
     * @param entorno entorno de la aplicación, del que se lee {@code galeno.cifrado.llave-maestra}
     * @throws IllegalStateException si la llave maestra falta, está vacía, no es base64 o no mide
     *                               32 bytes
     */
    public CifradoStartupConfig(Environment entorno) {
        LlaveMaestraDeCifrado.establecer(CifradoDeApiKeys.desdeEntorno(entorno));
    }
}
