package com.intoglobe.clinicas.security.cifrado;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.core.env.Environment;

/**
 * Cifrado de las API keys de un tenant con AES-GCM de 256 bits (H4, ADR-017).
 *
 * <p><strong>Por qué GCM y no otro modo.</strong> GCM cifra y autentica en la misma operación: un
 * byte alterado del texto cifrado o del tag no produce «basura descifrada», produce una excepción.
 * Con CBC sin MAC una alteración se detecta —si se detecta— al interpretar el resultado, que es
 * exactamente el momento en que ya es tarde. El IV es aleatorio, de 12 bytes, uno por operación:
 * reutilizar el IV con la misma llave en GCM rompe la confidencialidad y permite recuperar la llave
 * de autenticación. El tag es de 128 bits, el máximo del modo.</p>
 *
 * <p><strong>El dato guardado es autodescriptivo.</strong> El texto que va a la columna tiene la
 * forma {@code v1:<base64 de iv||texto cifrado||tag>}. La versión no es decorativa: dice con qué
 * llave maestra se cifró, y es lo que permite rotar la llave sin reescribir la tabla a ciegas. Un
 * valor sin prefijo, con una versión desconocida, con base64 corrupto o más corto que iv + tag + un
 * byte <strong>falla cerrado</strong> con un mensaje que nombra el problema; nunca se descifra «a
 * ver qué sale». La versión viaja además como dato autenticado adicional (AAD), así que renombrar
 * un {@code v1:} a {@code v2:} tampoco cuela.</p>
 *
 * <p>Nula o vacía se preservan: {@code configuracion_tenant} admite filas sin keys y no hay nada que
 * cifrar en una cadena vacía.</p>
 *
 * <p><strong>La llave maestra no vive en la base.</strong> Llega por {@value #PROPIEDAD} (variable de
 * entorno {@value #VARIABLE_DE_ENTORNO}), en base64 de 32 bytes. Sin ella no se puede descifrar lo
 * guardado, así que este backend no arranca: ver {@link CifradoStartupConfig}.</p>
 *
 * <p>Solo se usa {@code javax.crypto} de la JDK: no hay dependencia nueva que auditar.</p>
 */
public final class CifradoDeApiKeys {

    /** Propiedad con la llave maestra en base64 (32 bytes). */
    public static final String PROPIEDAD = "galeno.cifrado.llave-maestra";

    /** Variable de entorno de la que la propiedad toma su valor por omisión. */
    public static final String VARIABLE_DE_ENTORNO = "GALENO_CIFRADO_LLAVE_MAESTRA";

    /** Versión con la que se cifra hoy; es también la única registrada. */
    public static final String VERSION_ACTUAL = "v1";

    /** Separador entre la versión y el cuerpo del dato. */
    public static final String SEPARADOR = ":";

    /** Largo de la llave AES-256. */
    public static final int BYTES_DE_LLAVE = 32;

    /** Largo del IV de GCM: 96 bits es el tamaño para el que el modo está optimizado. */
    public static final int BYTES_DE_IV = 12;

    /** Largo del tag de autenticación de GCM, en bits. */
    public static final int BITS_DE_TAG = 128;

    /** Largo del tag de autenticación de GCM, en bytes. */
    public static final int BYTES_DE_TAG = BITS_DE_TAG / 8;

    /** Cuerpo mínimo legible: iv + tag + al menos un byte de texto cifrado. */
    public static final int BYTES_MINIMOS_DE_CUERPO = BYTES_DE_IV + BYTES_DE_TAG + 1;

    /**
     * Mensaje único de llave maestra inválida: nombra la propiedad y la variable de entorno, da el
     * comando que genera una llave correcta y apunta al ADR. Sin esos cuatro datos el que despliega
     * tiene que investigar; con ellos, corrige el arranque.
     */
    public static final String MENSAJE_LLAVE_INVALIDA =
            "Configuración de cifrado inválida: se requiere la llave maestra de 32 bytes en base64 en la "
            + "propiedad " + PROPIEDAD + " (variable de entorno " + VARIABLE_DE_ENTORNO + "). Genérala con "
            + "`openssl rand -base64 32`. Sin ella el backend no arranca porque no podría descifrar las API "
            + "keys que ya guardó. La decisión y lo que no cubre están en docs/decisiones.md (ADR-017)";

    /** Un valor sin prefijo de versión no dice con qué llave se cifró. */
    public static final String MENSAJE_SIN_VERSION =
            "Dato cifrado ilegible: el valor almacenado no empieza con el prefijo de versión 'v1:' "
            + "(formato v1:<base64 de iv||texto cifrado||tag>). Sin versión no se sabe con qué llave maestra "
            + "se cifró y no se descifra a ciegas";

    /** Una versión que este backend no tiene registrada no se puede descifrar. */
    public static final String MENSAJE_VERSION_DESCONOCIDA =
            "Versión de cifrado desconocida: el dato declara una versión que este backend no tiene registrada "
            + "(versión soportada: v1). No se descifra con la llave de otra versión";

    /** El cuerpo del dato tiene que ser base64. */
    public static final String MENSAJE_BASE64_INVALIDO =
            "Dato cifrado ilegible: el cuerpo del valor no es base64";

    /** Un cuerpo más corto que iv + tag + 1 byte no puede ser un dato cifrado con GCM. */
    public static final String MENSAJE_CUERPO_INCOMPLETO =
            "Dato cifrado ilegible: el cuerpo del valor es más corto que el mínimo de 12 bytes de iv + 16 "
            + "bytes de tag + 1 byte de texto (29 bytes)";

    /** GCM autentica: una llave equivocada y un dato alterado se ven igual, y los dos fallan. */
    public static final String MENSAJE_AUTENTICACION_FALLIDA =
            "No se pudo descifrar el dato: la llave maestra configurada no es la que lo cifró o el dato fue "
            + "alterado (AES-GCM autentica el texto cifrado y el tag)";

    private static final String TRANSFORMACION = "AES/GCM/NoPadding";

    private static final String ALGORITMO = "AES";

    private static final SecureRandom ALEATORIEDAD = new SecureRandom();

    private final Map<String, SecretKey> llavesPorVersion;

    private CifradoDeApiKeys(Map<String, SecretKey> llavesPorVersion) {
        this.llavesPorVersion = llavesPorVersion;
    }

    /**
     * Construye el cifrado con la llave maestra configurada.
     *
     * @param entorno entorno de la aplicación
     * @return el cifrado listo para usar
     * @throws IllegalStateException si {@value #PROPIEDAD} falta, está vacía, no es base64 o no mide
     *                               32 bytes
     */
    public static CifradoDeApiKeys desdeEntorno(Environment entorno) {
        return desdeTexto(valorConfigurado(entorno, PROPIEDAD));
    }

    /**
     * Construye el cifrado con el texto de una llave maestra.
     *
     * @param valor llave en base64 de 32 bytes
     * @return el cifrado listo para usar
     * @throws IllegalStateException si el valor falta, está vacío, no es base64 o no mide 32 bytes
     */
    public static CifradoDeApiKeys desdeTexto(String valor) {
        return conVersiones(Map.of(VERSION_ACTUAL, bytesDeLaLlave(valor)));
    }

    /**
     * Construye el cifrado con una llave por versión.
     *
     * <p>Es el punto donde entra una rotación: la versión nueva se registra aquí con su llave y los
     * datos siguen descifrándose con la versión que cada uno declara. Se lanza si alguna llave no
     * mide 32 bytes, para que un registro a medio construir no cifre nada.</p>
     *
     * @param llavesPorVersion bytes de la llave de cada versión
     * @return el cifrado listo para usar
     */
    static CifradoDeApiKeys conVersiones(Map<String, byte[]> llavesPorVersion) {
        if (llavesPorVersion == null || llavesPorVersion.isEmpty()) {
            throw new IllegalStateException(MENSAJE_LLAVE_INVALIDA);
        }
        Map<String, SecretKey> llaves = new LinkedHashMap<>();
        llavesPorVersion.forEach((version, bytes) -> {
            if (version == null || version.isBlank()) {
                throw new IllegalStateException(MENSAJE_LLAVE_INVALIDA);
            }
            if (bytes == null || bytes.length != BYTES_DE_LLAVE) {
                throw new IllegalStateException(MENSAJE_LLAVE_INVALIDA
                        + " (la llave de la versión '" + version + "' no mide 32 bytes)");
            }
            llaves.put(version, new SecretKeySpec(bytes, ALGORITMO));
        });
        return new CifradoDeApiKeys(Map.copyOf(llaves));
    }

    /**
     * Cifra un valor con la versión actual.
     *
     * @param texto valor en claro
     * @return {@code v1:<base64 de iv||texto cifrado||tag>}, o el mismo valor si es nulo o vacío
     */
    public String cifrar(String texto) {
        if (texto == null || texto.isEmpty()) {
            return texto;
        }
        String version = VERSION_ACTUAL;
        try {
            byte[] iv = new byte[BYTES_DE_IV];
            ALEATORIEDAD.nextBytes(iv);
            Cipher cifrador = Cipher.getInstance(TRANSFORMACION);
            cifrador.init(Cipher.ENCRYPT_MODE, llaveDe(version), new GCMParameterSpec(BITS_DE_TAG, iv));
            cifrador.updateAAD(version.getBytes(StandardCharsets.UTF_8));
            byte[] cifrado = cifrador.doFinal(texto.getBytes(StandardCharsets.UTF_8));

            byte[] cuerpo = new byte[iv.length + cifrado.length];
            System.arraycopy(iv, 0, cuerpo, 0, iv.length);
            System.arraycopy(cifrado, 0, cuerpo, iv.length, cifrado.length);
            return version + SEPARADOR + Base64.getEncoder().encodeToString(cuerpo);
        } catch (GeneralSecurityException excepcion) {
            throw new IllegalStateException(
                    "No se pudo cifrar la API key con " + TRANSFORMACION, excepcion);
        }
    }

    /**
     * Descifra un valor leído de la base.
     *
     * @param almacenado {@code v1:<base64 de iv||texto cifrado||tag>}, o un nulo o vacío
     * @return el valor en claro, o el mismo valor si es nulo o vacío
     * @throws IllegalStateException si el dato no declara versión, declara una desconocida, no es
     *                               base64, es demasiado corto, o la llave o el dato no autentican
     */
    public String descifrar(String almacenado) {
        if (almacenado == null || almacenado.isEmpty()) {
            return almacenado;
        }
        int separador = almacenado.indexOf(SEPARADOR);
        if (separador <= 0) {
            throw new IllegalStateException(MENSAJE_SIN_VERSION);
        }
        String version = almacenado.substring(0, separador);
        SecretKey llave = llavesPorVersion.get(version);
        if (llave == null) {
            throw new IllegalStateException(
                    MENSAJE_VERSION_DESCONOCIDA + " (versión del dato: '" + version + "')");
        }
        byte[] cuerpo;
        try {
            cuerpo = Base64.getDecoder().decode(almacenado.substring(separador + SEPARADOR.length()));
        } catch (IllegalArgumentException excepcion) {
            throw new IllegalStateException(
                    MENSAJE_BASE64_INVALIDO + " (versión del dato: '" + version + "')", excepcion);
        }
        if (cuerpo.length < BYTES_MINIMOS_DE_CUERPO) {
            throw new IllegalStateException(
                    MENSAJE_CUERPO_INCOMPLETO + " (el valor mide " + cuerpo.length + " bytes)");
        }
        try {
            Cipher descifrador = Cipher.getInstance(TRANSFORMACION);
            descifrador.init(Cipher.DECRYPT_MODE, llave,
                    new GCMParameterSpec(BITS_DE_TAG, cuerpo, 0, BYTES_DE_IV));
            descifrador.updateAAD(version.getBytes(StandardCharsets.UTF_8));
            byte[] claro = descifrador.doFinal(cuerpo, BYTES_DE_IV, cuerpo.length - BYTES_DE_IV);
            return new String(claro, StandardCharsets.UTF_8);
        } catch (AEADBadTagException excepcion) {
            throw new IllegalStateException(
                    MENSAJE_AUTENTICACION_FALLIDA + " (versión del dato: '" + version + "')", excepcion);
        } catch (GeneralSecurityException excepcion) {
            throw new IllegalStateException(
                    MENSAJE_AUTENTICACION_FALLIDA + " (versión del dato: '" + version + "')", excepcion);
        }
    }

    private SecretKey llaveDe(String version) {
        SecretKey llave = llavesPorVersion.get(version);
        if (llave == null) {
            throw new IllegalStateException(
                    MENSAJE_VERSION_DESCONOCIDA + " (versión del dato: '" + version + "')");
        }
        return llave;
    }

    /**
     * Decodifica y valida el texto de una llave maestra.
     *
     * @param valor llave en base64; se ignoran espacios y saltos de un pegado
     * @return los 32 bytes de la llave
     * @throws IllegalStateException si el valor falta, está vacío, no es base64 o no mide 32 bytes
     */
    private static byte[] bytesDeLaLlave(String valor) {
        if (valor == null || valor.isBlank()) {
            throw new IllegalStateException(MENSAJE_LLAVE_INVALIDA);
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(valor.replaceAll("\\s", ""));
        } catch (IllegalArgumentException excepcion) {
            throw new IllegalStateException(MENSAJE_LLAVE_INVALIDA, excepcion);
        }
        if (bytes.length != BYTES_DE_LLAVE) {
            throw new IllegalStateException(MENSAJE_LLAVE_INVALIDA
                    + " (el valor configurado mide " + bytes.length + " bytes, no 32)");
        }
        return bytes;
    }

    /**
     * Lee una propiedad tratando como ausente un valor que no se puede resolver.
     *
     * @param entorno   entorno de la aplicación
     * @param propiedad nombre de la propiedad
     * @return el valor configurado o {@code null} si falta o tiene un placeholder sin resolver
     */
    private static String valorConfigurado(Environment entorno, String propiedad) {
        try {
            return entorno.getProperty(propiedad);
        } catch (IllegalArgumentException excepcion) {
            return null;
        }
    }
}
