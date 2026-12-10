package com.intoglobe.clinicas.security.limite;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Decide si una petición va al alta pública, comparando la ruta <strong>decodificada</strong> (H7).
 *
 * <h2>Por qué no basta comparar la ruta tal como llega</h2>
 *
 * <p>{@code getRequestURI()} devuelve la ruta <em>codificada</em>: {@code %61} sigue siendo
 * {@code %61}. El contenedor, en cambio, decodifica antes de mapear, así que
 * {@code /registro-clinic%61}, {@code /registro-clinica;x=1} y {@code /registro-clinica/} llegan al
 * mismo controlador que {@code /registro-clinica}. Una comparación de cadenas sobre la ruta cruda
 * —o confiar en el patrón de URL del registro del filtro, que cada contenedor resuelve a su manera—
 * deja que un atacante escriba la misma ruta de otra forma y pase sin consumir cupo: el límite se
 * esquiva con un {@code %}. Eso es exactamente lo que pasó en la primera versión de este filtro.</p>
 *
 * <h2>Qué normaliza, y por qué agrupa de más en vez de repartir de menos</h2>
 *
 * <p>La comparación se hace sobre la ruta con estas tres operaciones, todas en la dirección de
 * <em>reconocer más formas como el alta</em>:</p>
 * <ol>
 *   <li><strong>Decodificar</strong> las secuencias {@code %XX} como bytes UTF-8. No se usa
 *       {@code URLDecoder} porque convierte {@code +} en espacio, y en una ruta {@code +} es un
 *       carácter literal.</li>
 *   <li><strong>Descartar los parámetros de ruta</strong> ({@code ;x=1}), también cuando llegan
 *       codificados como {@code %3B}: el contenedor los quita antes de mapear, así que la petición
 *       llega al alta igual.</li>
 *   <li><strong>Colapsar</strong> barras repetidas, segmentos vacíos, {@code .} y {@code ..}, y la
 *       barra final, que es lo que hace la normalización del contenedor.</li>
 * </ol>
 *
 * <p>El resultado es una <strong>lista blanca</strong>: solo la ruta normalizada exactamente igual a
 * {@link #RUTA} se considera el alta. Cualquier cosa que no se pueda decodificar se compara tal cual y,
 * por lo tanto, no coincide; el contenedor responde {@code 400} a esas formas antes de llegar a ningún
 * controlador, así que no hay nada que limitar. La query string no forma parte de la ruta y no se mira:
 * {@code ?x=1} no cambia el endpoint.</p>
 */
public final class RutaDeRegistro {

    /**
     * Tope de pasadas de decodificación. Con dos basta para {@code %2561} y {@code %252561}; el
     * tope está para que una cadena construida para no terminar nunca de decodificar no consuma
     * CPU, y al agotarse se compara lo último obtenido, que no coincide con el alta.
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
     * Decodifica las secuencias {@code %XX} como bytes UTF-8.
     *
     * <p>Una secuencia incompleta o con dígitos que no son hexadecimales deja la ruta tal cual: la
     * comparación no coincidirá y el contenedor responderá {@code 400} antes de mapear, así que no hay
     * nada que proteger.</p>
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
     * <p>Separada de {@link #decodificar(String)} para poder repetir la operación sin duplicar el
     * recorrido de bytes: la codificación doble ({@code %2561} es {@code %61} y luego {@code a})
     * llega al alta si alguien relaja la defensa del contenedor, y aquí se ve igual porque se
     * decodifica hasta que no queda nada. Agrupar de más es la dirección segura: una forma que
     * acabe respondiendo un error solo gasta un intento, y una que llegue al servicio sin
     * consumir cupo es el bypass que ya se corrigió una vez.</p>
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
