package com.intoglobe.clinicas.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Deriva el {@code slug} de una organización a partir de su nombre.
 *
 * <p>El slug es la clave con la que el servicio de identidad identifica a la clínica en el claim
 * {@code tenantId}; la columna {@code organizacion.slug} es {@code VARCHAR(60)} y única en toda la
 * plataforma ({@code organizacion_slug_key}, migración V2). De ahí que el texto salga en minúsculas, sin
 * acentos, sin espacios y sin nada que una URL o un claim no admitan. <strong>Esta clase solo compone el
 * texto:</strong> que el slug esté libre lo decide {@link OrganizacionService} y la última palabra la tiene
 * la restricción única de la base, así que aquí no hay repositorio y la regla de forma se prueba sin
 * contexto de Spring.</p>
 *
 * <p><strong>Los acentos se descomponen, no se borran:</strong> {@link Normalizer.Form#NFKD} separa cada
 * letra acentuada en su letra base más una marca, y las marcas se descartan, así que {@code Clínica} produce
 * {@code clinica} y no {@code clnica}.</p>
 *
 * <p><strong>Un slug nunca tiene forma de UUID:</strong> el claim {@code tenantId} admite un UUID canónico
 * —que el filtro usa tal cual, sin consultar nada— o un slug, que se resuelve contra la tabla. Si el nombre
 * de una clínica fuera {@code 3f1c2b7a-…}, la normalización produciría ese texto y el slug quedaría
 * indistinguible de un identificador. Cuando eso pasa se añade {@link #SUFIJO_NO_UUID} en vez de rechazar el
 * registro, que dejaría ese nombre imposible de dar de alta; la derivación sigue siendo determinista y
 * {@link #conSufijo(String, int)} sigue siendo el mecanismo de desambiguación por colisión.</p>
 */
public final class GeneradorDeSlug {

    /** Longitud de {@code organizacion.slug} en la migración V2. */
    public static final int LONGITUD_MAXIMA = 60;

    /**
     * Sufijo que aparta un slug de la forma canónica de UUID, para que el claim {@code tenantId} se lea
     * siempre como slug y nunca como identificador directo.
     *
     * <p>Se eligió {@code -clinica} y no un número porque un número es el lenguaje de
     * {@link #conSufijo(String, int)} —«el segundo con este nombre»— y aquí no hay colisión: el sufijo solo
     * dice «esto es un nombre». Cabe en la columna: 36 caracteres de UUID más 8 del sufijo.</p>
     */
    public static final String SUFIJO_NO_UUID = "-clinica";

    /** Slug cuando el nombre no aporta ninguna letra latina ni dígito. */
    private static final String SLUG_POR_DEFECTO = "clinica";

    /**
     * Forma canónica de UUID, minúsculas incluidas: es la que el filtro de autenticación interpreta
     * como identificador de organización.
     */
    private static final Pattern FORMA_DE_UUID = Pattern.compile(
            "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");

    private GeneradorDeSlug() {
    }

    /**
     * Compone el slug base de un nombre.
     *
     * @param nombre nombre de la organización, tal como llegó del cliente; puede ser {@code null}
     * @return slug en minúsculas, sin acentos, con guiones simples, de longitud 1..60 y
     *         <strong>nunca con forma de UUID</strong>
     */
    public static String aPartirDe(String nombre) {
        String sinAcentos = Normalizer.normalize(nombre == null ? "" : nombre, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
        String slug = sinAcentos
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (slug.isEmpty()) {
            return SLUG_POR_DEFECTO;
        }
        return apartarDeLaFormaDeUuid(recortar(slug, LONGITUD_MAXIMA));
    }

    /**
     * Añade {@link #SUFIJO_NO_UUID} cuando el slug cayó exactamente en la forma canónica de UUID. El sufijo
     * se reserva antes de recortar, como en {@link #conSufijo(String, int)}, para que nunca se pierda.
     *
     * @param slug slug ya normalizado y recortado
     * @return el mismo slug, o el slug con el sufijo si tenía forma de UUID
     */
    private static String apartarDeLaFormaDeUuid(String slug) {
        if (!FORMA_DE_UUID.matcher(slug).matches()) {
            return slug;
        }
        return recortar(slug, LONGITUD_MAXIMA - SUFIJO_NO_UUID.length()) + SUFIJO_NO_UUID;
    }

    /**
     * Compone la variante con sufijo de un slug base, para cuando el base ya está tomado.
     *
     * <p>El sufijo se reserva <strong>antes</strong> de recortar el base, de modo que {@code base-12} quepa
     * completo en los 60 caracteres: si se recortara después, dos clínicas con un nombre muy largo
     * colisionarían justo en el texto que las distingue.</p>
     *
     * @param base   slug base devuelto por {@link #aPartirDe(String)}
     * @param numero número de la variante; a partir de 2
     * @return slug base con {@code -numero} al final, de longitud 1..60
     */
    public static String conSufijo(String base, int numero) {
        String sufijo = "-" + numero;
        String recortado = recortar(base, LONGITUD_MAXIMA - sufijo.length());
        return recortado + sufijo;
    }

    /**
     * Recorta a un máximo sin dejar un guion colgando al final.
     *
     * @param texto  texto a recortar
     * @param maximo longitud máxima permitida
     * @return el texto, recortado si hacía falta
     */
    private static String recortar(String texto, int maximo) {
        if (texto.length() <= maximo) {
            return texto;
        }
        return texto.substring(0, maximo).replaceAll("-+$", "");
    }
}
