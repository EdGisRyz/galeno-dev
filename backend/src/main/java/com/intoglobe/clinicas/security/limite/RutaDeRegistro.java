package com.intoglobe.clinicas.security.limite;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Decide si una petición va al alta pública, comparando la ruta <strong>decodificada</strong>
 * (ADR-018).
 *
 * <p>{@code getRequestURI()} llega codificada y el contenedor decodifica antes de mapear, así que
 * {@code /registro-clinic%61}, {@code /registro-clinica;x=1} y {@code /registro-clinica/} acaban en el
 * mismo controlador: una comparación sobre la ruta cruda se esquiva con un {@code %}, que es lo que
 * pasó en la primera versión del filtro.</p>
 *
 * <p>Se normaliza en la dirección de <em>reconocer más formas como el alta</em> —decodificar
 * {@code %XX} como UTF-8 (sin {@code URLDecoder}, que convierte {@code +} en espacio), descartar los
 * parámetros de ruta y colapsar barras y segmentos vacíos— y solo la ruta idéntica a {@link #RUTA}
 * cuenta. Lo que no se puede decodificar no coincide y el contenedor responde {@code 400} antes de
 * mapear.</p>
 */
public final class RutaDeRegistro {

    /**
     * Tope de pasadas de decodificación: una cadena construida para no terminar de decodificar no
     * puede consumir CPU, y al agotarse se compara lo último obtenido.
     */
    private static final int PASADAS_MAXIMAS = 3;

    /** Ruta del alta pública, ya normalizada: es la forma contra la que se compara. */
    public static final String RUTA = "/api/v1/onboarding/registro-clinica";

    private RutaDeRegistro() {
    }

    /**
     * Indica si la petición corresponde al alta pública, mirando la ruta decodificada y normalizada.
     *
     * @param uriDeLaPeticion valor de {@code getRequestURI()}, codificado y con el contexto incluido
     * @param rutaDeContexto  valor de {@code getContextPath()}, vacío si la aplicación cuelga de la raíz
     * @return {@code true} si la ruta normalizada es exactamente la del alta
     */
    public static boolean esElAlta(String uriDeLaPeticion, String rutaDeContexto) {
        return RUTA.equals(normalizar(sinContexto(uriDeLaPeticion, rutaDeContexto)));
    }

    /**
     * Normaliza una ruta como la normaliza el contenedor antes de mapear: decodifica, descarta los
     * parámetros de ruta y colapsa barras, segmentos vacíos y {@code .}/{@code ..}.
     *
     * @param ruta ruta tal como llega, codificada
     * @return la ruta normalizada, siempre empezando por {@code /}
     */
    static String normalizar(String ruta) {
        if (ruta == null || ruta.isEmpty()) {
            return "";
        }
        List<String> segmentos = new ArrayList<>();
        for (String segmento : decodificar(ruta).split("/", -1)) {
            String sinParametros = sinParametrosDeRuta(segmento);
            if (sinParametros.isEmpty() || ".".equals(sinParametros)) {
                continue;
            }
            if ("..".equals(sinParametros)) {
                if (!segmentos.isEmpty()) {
                    segmentos.remove(segmentos.size() - 1);
                }
                continue;
            }
            segmentos.add(sinParametros);
        }
        return "/" + String.join("/", segmentos);
    }

    private static String sinContexto(String uri, String rutaDeContexto) {
        if (uri == null) {
            return null;
        }
        if (rutaDeContexto == null || rutaDeContexto.isEmpty() || !uri.startsWith(rutaDeContexto)) {
            return uri;
        }
        return uri.substring(rutaDeContexto.length());
    }

    private static String sinParametrosDeRuta(String segmento) {
        int parametros = segmento.indexOf(';');
        return parametros < 0 ? segmento : segmento.substring(0, parametros);
    }

    /**
     * Decodifica las secuencias {@code %XX} como bytes UTF-8; una secuencia inválida deja la ruta tal
     * cual, que no coincide con el alta y el contenedor responde {@code 400} antes de mapear.
     *
     * @param ruta ruta codificada
     * @return la ruta decodificada, o la original si no se pudo decodificar
     */
    private static String decodificar(String ruta) {
        String actual = ruta;
        for (int pasada = 0; pasada < PASADAS_MAXIMAS && actual.indexOf('%') >= 0; pasada++) {
            String siguiente = decodificarUnaVez(actual);
            if (siguiente.equals(actual)) {
                return siguiente;
            }
            actual = siguiente;
        }
        return actual;
    }

    /**
     * Decodifica una sola vez la ruta.
     *
     * <p>Separada de {@link #decodificar(String)} para repetir la operación sin duplicar el recorrido:
     * la codificación doble ({@code %2561} → {@code %61} → {@code a}) también llega al alta, y agrupar
     * de más solo cuesta un intento, mientras que no reconocer una forma deja pasar un alta sin cupo.</p>
     *
     * @param ruta ruta tal como la recibió el contenedor
     * @return la ruta decodificada, o la original si no se pudo decodificar
     */
    private static String decodificarUnaVez(String ruta) {
        if (ruta.indexOf('%') < 0) {
            return ruta;
        }
        StringBuilder salida = new StringBuilder(ruta.length());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int posicion = 0; posicion < ruta.length(); posicion++) {
            char caracter = ruta.charAt(posicion);
            if (caracter != '%') {
                volcar(bytes, salida);
                salida.append(caracter);
                continue;
            }
            if (posicion + 2 >= ruta.length()) {
                return ruta;
            }
            int alto = Character.digit(ruta.charAt(posicion + 1), 16);
            int bajo = Character.digit(ruta.charAt(posicion + 2), 16);
            if (alto < 0 || bajo < 0) {
                return ruta;
            }
            bytes.write((alto << 4) + bajo);
            posicion += 2;
        }
        volcar(bytes, salida);
        return salida.toString();
    }

    private static void volcar(ByteArrayOutputStream bytes, StringBuilder salida) {
        if (bytes.size() > 0) {
            salida.append(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            bytes.reset();
        }
    }
}
