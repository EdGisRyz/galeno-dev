package com.intoglobe.clinicas.security.cifrado;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Arranque fail-closed de la llave maestra de cifrado (ADR-017).
 *
 * <p>El contexto se niega a levantarse si la llave falta, está vacía, no es base64 o no mide 32
 * bytes: un backend que arranca sin la llave con la que cifró sus API keys no está degradado, está a
 * punto de no poder leer lo que ya guardó. Un fallo al guardar se nota tarde; uno al arrancar se nota
 * ahora, y el mensaje dice qué falta y cómo generarla.</p>
 *
 * <p><strong>La comprobación no se condiciona a ningún perfil:</strong> acotarla a {@code !test} deja
 * la aplicación en un estado que no debería existir, como enseñó {@code AuthKeyStartupConfig}. El
 * perfil {@code test} recibe su llave de {@code src/test/resources}, que no viaja en el artefacto.</p>
 *
 * <p>Además de validar, deja el cifrado en {@link LlaveMaestraDeCifrado}: es lo que permite que el
 * converter de JPA cifre sin conocer Spring.</p>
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
