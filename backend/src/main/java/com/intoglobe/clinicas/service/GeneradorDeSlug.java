package com.intoglobe.clinicas.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Deriva el {@code slug} de una organización a partir de su nombre.
 *
 * <p>El slug es la clave con la que el servicio de identidad identifica a la clínica en el claim
 * {@code tenantId}; la columna {@code organizacion.slug} es {@code VARCHAR(60)} y única en toda la
 * plataforma ({@code organizacion_slug_key}, migración V2). Por eso el texto que sale de aquí tiene
 * que ser: minúsculas, sin acentos, sin espacios y sin nada que una URL o un claim no admitan.</p>
 *
 * <p><strong>Esta clase solo compone el texto.</strong> Que el slug esté libre lo decide
 * {@link OrganizacionService}, que consulta la tabla, y la última palabra la tiene la restricción
 * única de la base. La separación importa: aquí no hay repositorio y por eso la regla de forma se
 * puede probar sin contexto de Spring.</p>
 *
 * <p><strong>Los acentos se descomponen, no se borran.</strong> {@link Normalizer.Form#NFKD} separa
 * cada letra acentuada en su letra base más una marca combinada, y las marcas se descartan: así
 * {@code Clínica} produce {@code clinica} y no {@code clnica}, que es lo que daría eliminar los
 * caracteres no ASCII a secas.</p>
 *
 * <p><strong>Un slug nunca tiene forma de UUID (H8).</strong> El claim {@code tenantId} admite dos
 * formas: un UUID canónico, que {@code JwtAuthenticationFilter} usa tal cual sin consultar nada, y
 * un slug, que resuelve contra la tabla de organizaciones. Si el nombre de una clínica fuera, por
 * ejemplo, {@code 3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90}, la normalización produciría exactamente
 * ese texto y el slug quedaría indistinguible de un identificador: el token se leería como el id
 * directo y el slug de la clínica nunca se resolvería. Por eso, cuando el texto normalizado cae en
 * la forma canónica de UUID, se le añade el sufijo {@link #SUFIJO_NO_UUID}.</p>
 *
 * <p><strong>Por qué un sufijo y no un rechazo.</strong> Ese texto puede ser el nombre real de una
 * clínica —alguien pega un identificador como nombre, o la organización se llama así por cualquier
 * razón—, y rechazar el registro dejaría ese nombre imposible de dar de alta. El sufijo conserva la
 * derivación (el slug sigue saliendo del nombre), la hace determinista (el mismo nombre da siempre
 * el mismo slug) y rompe la ambigüedad sin perder el texto original. {@link #conSufijo(String, int)}
 * sigue siendo el mecanismo de desambiguación por colisión: un slug ya desambiguado aquí recibe su
 * {@code -2} como cualquier otro.</p>
 */
public final class GeneradorDeSlug {

    /** Longitud de {@code organizacion.slug} en la migración V2. */
    public static final int LONGITUD_MAXIMA = 60;

    /**
     * Sufijo que aparta un slug de la forma canónica de UUID, para que el claim {@code tenantId}
     * se lea siempre como slug y nunca como identificador directo.
     *
     * <p>Se eligió {@code -clinica} y no un número porque un número es el lenguaje de
     * {@link #conSufijo(String, int)} —«el segundo con este nombre»—, y aquí no hay ninguna
     * colisión: el sufijo solo dice «esto es un nombre, no un identificador». Cabe en la columna:
     * la forma canónica de UUID mide 36 caracteres y el sufijo otros 8.</p>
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
     * Añade {@link #SUFIJO_NO_UUID} cuando el slug cayó exactamente en la forma canónica de UUID.
     *
     * <p>El sufijo se reserva antes de recortar, igual que en {@link #conSufijo(String, int)}: así
     * nunca se pierde y el resultado sigue cabiendo en la columna. La forma canónica de UUID mide 36
     * caracteres, muy por debajo de los 60, así que el recorte no entra en juego en la práctica; se
     * hace igual para que la regla no dependa de esa cuenta.</p>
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
     * <p>El sufijo se reserva <strong>antes</strong> de recortar el base, de modo que
     * {@code base-12} quepa completo en los 60 caracteres y el sufijo nunca se pierda: si se
     * recortara después, dos clínicas con un nombre muy largo colisionarían justo en el texto que
     * las distingue.</p>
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
