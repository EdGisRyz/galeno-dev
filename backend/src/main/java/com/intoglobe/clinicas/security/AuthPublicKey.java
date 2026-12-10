package com.intoglobe.clinicas.security;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Locale;

import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

/**
 * Carga la clave pública RSA con la que se validan los tokens del AuthService: el backend solo
 * valida, nunca firma (ADR-008).
 *
 * <p><strong>Dos formas del mismo valor.</strong> La plataforma entrega la clave en <em>PEM</em> y el
 * formato documentado antes era el Base64 del DER SubjectPublicKeyInfo en una línea; las dos se
 * aceptan porque las dos producen la misma clave, sin obligar al operador a convertirla (ADR-009).
 * <strong>Nunca PKCS#1, OpenSSH ni un certificado</strong>: no son Base64 DER SPKI y se rechazan con
 * el mensaje de configuración inválida en vez de adivinar el formato. <strong>Una clave privada tiene
 * mensaje propio</strong>, porque el archivo que se genera primero es el privado y pegarlo por error
 * es el accidente probable: el arranque fallido tiene que decir qué pasó.</p>
 *
 * <p>Si la fuente cambia —por ejemplo un JWKS del AuthService—, se reemplaza esta clase y no la
 * validación ni el mapeo de claims (ADR-016).</p>
 */
public final class AuthPublicKey {

    /**
     * Mensaje único de configuración inválida: nombra la propiedad y la variable de entorno, y
     * enumera las dos formas admitidas para que el arranque fallido sea accionable.
     */
    static final String MENSAJE_CLAVE_INVALIDA =
            "Configuración de seguridad inválida: se requiere la clave pública RSA del AuthService en la "
            + "propiedad auth.public.key (variable de entorno AUTH_PUBLIC_KEY), en PEM "
            + "(-----BEGIN PUBLIC KEY----- ... -----END PUBLIC KEY-----) o en Base64 DER (SPKI) en una "
            + "sola línea";

    /**
     * Mensaje propio de una clave privada: no es un formato que se corrija recortando texto, es el
     * archivo equivocado, y el backend nunca guarda ni usa la mitad privada.
     */
    static final String MENSAJE_CLAVE_PRIVADA =
            "Configuración de seguridad inválida: auth.public.key (AUTH_PUBLIC_KEY) contiene una clave "
            + "privada (-----BEGIN PRIVATE KEY----- o -----BEGIN RSA PRIVATE KEY-----). El backend solo "
            + "configura la clave pública RSA del AuthService; la privada no se guarda ni se distribuye "
            + "con la aplicación";

    private static final String PROPIEDAD = "auth.public.key";
    private static final String ALGORITMO = "RSA";

    private static final String CABECERA_PUBLICA = "-----BEGIN PUBLIC KEY-----";
    private static final String PIE_PUBLICA = "-----END PUBLIC KEY-----";

    /** Marcas de una clave privada en PEM, en mayúsculas para comparar sin distinguir caja. */
    private static final String[] MARCAS_DE_CLAVE_PRIVADA = {
            "BEGIN PRIVATE KEY",
            "BEGIN RSA PRIVATE KEY",
            "BEGIN EC PRIVATE KEY",
            "BEGIN ENCRYPTED PRIVATE KEY",
            "BEGIN OPENSSH PRIVATE KEY"
    };

    /** Propiedad con la clave pública en PEM o en Base64 DER (SPKI). */
    static final String PROPIEDAD_CLAVE = PROPIEDAD;

    /** Propiedad opcional con el emisor ({@code iss}) esperado. */
    static final String PROPIEDAD_ISSUER = "auth.issuer";

    /** Propiedad opcional con la audiencia ({@code aud}) esperada. */
    static final String PROPIEDAD_AUDIENCE = "auth.audience";

    private AuthPublicKey() {
    }

    /**
     * Lee una propiedad tratando como ausente cualquier valor que no se pueda resolver: un
     * placeholder sin sustituir no debe llegar al decodificador de Base64.
     *
     * @param entorno   entorno de la aplicación
     * @param propiedad nombre de la propiedad
     * @return el valor configurado o {@code null} si falta o no se puede resolver
     */
    static String valorConfigurado(Environment entorno, String propiedad) {
        try {
            return entorno.getProperty(propiedad);
        } catch (IllegalArgumentException excepcion) {
            return null;
        }
    }

    /**
     * Lee {@code auth.public.key} del entorno y la convierte en la clave pública RSA.
     *
     * @param entorno entorno de la aplicación
     * @return clave pública RSA lista para verificar firmas
     * @throws IllegalStateException si la propiedad falta, está en blanco, contiene una clave privada
     *                               o no es una clave pública RSA en PEM ni en Base64 DER (SPKI)
     */
    public static RSAPublicKey desdeEntorno(Environment entorno) {
        return desdeBase64(valorConfigurado(entorno, PROPIEDAD));
    }

    /**
     * Convierte el valor configurado —tal como se pega— en la clave pública RSA. El nombre conserva
     * a su llamador original, aunque el valor ya no sea solo Base64 DER: por eso se normaliza aquí
     * en vez de exigir una sola forma al operador.
     *
     * @param valor contenido de {@code auth.public.key}: PEM o Base64 DER (SPKI) en una línea
     * @return clave pública RSA
     * @throws IllegalStateException si el valor falta, está en blanco, es una clave privada o no
     *                               corresponde a una clave pública RSA en ninguna de las dos formas
     */
    public static RSAPublicKey desdeBase64(String valor) {
        String normalizado = normalizar(valor);
        if (!StringUtils.hasText(normalizado)) {
            throw new IllegalStateException(MENSAJE_CLAVE_INVALIDA);
        }
        if (esClavePrivada(normalizado)) {
            throw new IllegalStateException(MENSAJE_CLAVE_PRIVADA);
        }
        try {
            byte[] der = Base64.getDecoder().decode(cuerpoBase64(normalizado));
            PublicKey clave = KeyFactory.getInstance(ALGORITMO)
                    .generatePublic(new X509EncodedKeySpec(der));
            if (clave instanceof RSAPublicKey claveRsa) {
                return claveRsa;
            }
            throw new IllegalStateException(MENSAJE_CLAVE_INVALIDA);
        } catch (IllegalArgumentException | GeneralSecurityException excepcion) {
            throw new IllegalStateException(MENSAJE_CLAVE_INVALIDA, excepcion);
        }
    }

    /**
     * Deshace los escapes que arrastra un valor copiado de un chat o de un archivo de entorno. Solo
     * {@code \r\n}, {@code \n} y {@code \r}: el alfabeto Base64 y las cabeceras PEM no contienen
     * la barra invertida, así que la sustitución no puede romper un valor válido.
     *
     * @param valor valor configurado, posiblemente con saltos escapados o {@code null}
     * @return el valor con saltos de línea reales, o {@code null} si llegó {@code null}
     */
    private static String normalizar(String valor) {
        if (valor == null) {
            return null;
        }
        return valor.replace("\\r\\n", "\n")
                .replace("\\n", "\n")
                .replace("\\r", "\r")
                .trim();
    }

    /**
     * Indica si el valor es una clave privada en PEM. Se mira el texto y no el contenido decodificado
     * a propósito: así el rechazo funciona incluso con un cuerpo truncado, y el mensaje delata el
     * error real en lugar de un fallo de decodificación.
     *
     * @param valor valor ya normalizado
     * @return {@code true} si trae una cabecera de clave privada
     */
    private static boolean esClavePrivada(String valor) {
        String enMayusculas = valor.toUpperCase(Locale.ROOT);
        for (String marca : MARCAS_DE_CLAVE_PRIVADA) {
            if (enMayusculas.contains(marca)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Extrae el cuerpo Base64 del valor, quitando las líneas PEM y todos los espacios. Un PEM sin su
     * línea de cierre es un error: no se completa adivinando. Si no hay cabecera, el valor entero es
     * el cuerpo.
     *
     * @param valor valor ya normalizado y no en blanco
     * @return el cuerpo Base64 sin espacios
     * @throws IllegalStateException si la cabecera PEM no tiene su línea de cierre
     */
    private static String cuerpoBase64(String valor) {
        String cuerpo = valor;
        int inicio = valor.indexOf(CABECERA_PUBLICA);
        if (inicio >= 0) {
            int desde = inicio + CABECERA_PUBLICA.length();
            int fin = valor.indexOf(PIE_PUBLICA, desde);
            if (fin < 0) {
                throw new IllegalStateException(MENSAJE_CLAVE_INVALIDA);
            }
            cuerpo = valor.substring(desde, fin);
        }
        return cuerpo.replaceAll("\\s", "");
    }
}
