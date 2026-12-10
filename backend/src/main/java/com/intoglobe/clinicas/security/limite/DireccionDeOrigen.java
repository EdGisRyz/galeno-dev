package com.intoglobe.clinicas.security.limite;

import java.util.regex.Pattern;

/**
 * Resuelve la IP de origen de una petición, y decide cuándo se puede creer la cabecera reenviada (H7).
 *
 * <p><strong>Por omisión manda la conexión.</strong> {@code getRemoteAddr()} es la dirección del
 * extremo TCP: la escribe el contenedor, no el cliente, así que no se puede falsear. Se usa siempre
 * que no haya un proxy de confianza declarado.</p>
 *
 * <p><strong>{@code X-Forwarded-For} solo se lee con proxy de confianza.</strong> Es una cabecera que
 * escribe el cliente: sin un proxy delante que la sobrescriba, cualquiera puede poner una IP distinta
 * en cada petición y tener intentos infinitos. Por eso el valor por omisión de
 * {@code app.seguridad.confiar-en-proxy} es {@code false}: creerla «por si acaso» es exactamente lo
 * que convierte el límite en decorativo. Con un proxy delante, en cambio, la dirección de la conexión
 * es la del proxy y todas las peticiones del mundo caerían en la misma clave, así que hay que leer la
 * cabecera —la primera entrada, que es el cliente; las siguientes las agregan los proxies—.</p>
 *
 * <p><strong>Un valor que no es una dirección no se acepta.</strong> La cabecera se valida con una
 * forma de IPv4/IPv6 literal, sin resolver nombres: resolver un nombre en el camino de una petición
 * pública es una consulta DNS que un atacante puede provocar, y un valor arbitrario como clave del
 * mapa es memoria que también puede provocar. Si la cabecera no sirve, se cae en la dirección de la
 * conexión, que agrupa de más en vez de repartir de menos.</p>
 */
public final class DireccionDeOrigen {

    /** Cabecera que agregan los proxies con la IP del cliente. */
    public static final String CABECERA_REENVIADA = "X-Forwarded-For";

    /** Clave única para una petición de la que no se puede determinar la IP. */
    public static final String DESCONOCIDA = "desconocida";

    /** Largo máximo aceptado de una dirección: 45 caracteres es el máximo de una IPv6 con zona. */
    private static final int MAXIMO_DE_CARACTERES = 45;

    private static final Pattern IPV4 = Pattern.compile(
            "^(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$");

    /** IPv6 literal: hexadecimales, dos puntos y, opcionalmente, la zona ({@code %eth0}). */
    private static final Pattern IPV6 = Pattern.compile("^[0-9a-fA-F:.]*(%[A-Za-z0-9_.-]+)?$");

    private DireccionDeOrigen() {
    }

    /**
     * Resuelve la IP de origen de una petición.
     *
     * @param direccionDeLaConexion valor de {@code getRemoteAddr()}: la dirección del extremo TCP
     * @param cabeceraReenviada     valor de {@code X-Forwarded-For}, o {@code null} si no vino
     * @param confiarEnProxy        {@code true} solo si hay un proxy de confianza delante
     * @return la IP del cliente, o {@link #DESCONOCIDA} si no hay ninguna utilizable
     */
    public static String resolver(String direccionDeLaConexion, String cabeceraReenviada,
            boolean confiarEnProxy) {
        if (confiarEnProxy) {
            String delCliente = primeraDireccionDe(cabeceraReenviada);
            if (delCliente != null) {
                return delCliente;
            }
        }
        String deLaConexion = normalizar(direccionDeLaConexion);
        return deLaConexion != null ? deLaConexion : DESCONOCIDA;
    }

    private static String primeraDireccionDe(String cabecera) {
        if (cabecera == null || cabecera.isBlank()) {
            return null;
        }
        for (String parte : cabecera.split(",")) {
            String direccion = normalizar(parte);
            if (direccion != null) {
                return direccion;
            }
        }
        return null;
    }

    private static String normalizar(String valor) {
        if (valor == null) {
            return null;
        }
        String limpio = valor.trim();
        if (limpio.isEmpty() || limpio.length() > MAXIMO_DE_CARACTERES) {
            return null;
        }
        return esDireccion(limpio) ? limpio : null;
    }

    private static boolean esDireccion(String valor) {
        if (IPV4.matcher(valor).matches()) {
            return true;
        }
        // Sin resolver nombres: una IPv6 tiene al menos dos puntos y solo hexadecimales.
        return valor.indexOf(':') >= 0 && valor.indexOf(':') != valor.lastIndexOf(':')
                && IPV6.matcher(valor).matches();
    }
}
