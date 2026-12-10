package com.intoglobe.clinicas.security.cifrado;

import java.util.Base64;

/**
 * Llaves maestras de prueba: no son secretos ni sirven fuera de la suite.
 *
 * <p>Un solo valor canónico ({@link #VALOR}) para todos los contextos de prueba que cifran, porque
 * el registro del cifrado es de proceso: dos contextos con llaves distintas en la misma JVM dejarían
 * el resultado a merced del orden en que se crean. {@link #OTRA} existe solo para comprobar que una
 * llave distinta <strong>no</strong> descifra.</p>
 */
/**
 * Llaves maestras de cifrado de las pruebas.
 *
 * <p>Públicas a propósito: las rebanadas {@code @DataJpaTest} de otros paquetes necesitan
 * sembrar la llave del proceso antes de que Hibernate instancie el converter de
 * {@code ConfiguracionTenant}, y duplicar el valor en cada una de esas clases convertiría
 * una llave de pruebas en varias. No son secretos: son 32 bytes ASCII obvios del ámbito
 * {@code src/test}, y ninguna sirve para cifrar nada real.</p>
 */
public final class LlaveMaestraDePrueba {

    /** 32 bytes ASCII en base64: la llave con la que cifran todos los contextos de la suite. */
    public static final String VALOR = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";

    /** Otra llave de 32 bytes, distinta de {@link #VALOR}. */
    static final String OTRA = "ZmVkY2JhOTg3NjU0MzIxMGZlZGNiYTk4NzY1NDMyMTA=";

    /** 15 bytes: ni 16 ni 32, para el rechazo por largo. */
    static final String DE_QUINCE_BYTES = "MDEyMzQ1Njc4OWFiY2Rl";

    /** 16 bytes: base64 válido, largo equivocado para AES-256. */
    static final String DE_DIEZ_Y_SEIS_BYTES = "MDEyMzQ1Njc4OWFiY2RlZg==";

    private LlaveMaestraDePrueba() {
    }

    /**
     * Decodifica una llave de prueba.
     *
     * @param valorBase64 llave en base64
     * @return sus bytes
     */
    static byte[] bytes(String valorBase64) {
        return Base64.getDecoder().decode(valorBase64);
    }
}
