package com.intoglobe.clinicas.security.limite;

import org.springframework.core.env.Environment;

/**
 * Las cinco propiedades del límite del registro público, validadas al arrancar (H7, ADR-018).
 *
 * <p>Las tres dimensiones se configuran por separado porque responden a ataques distintos: la ventana
 * corta frena el pico —un script que dispara cien altas en un segundo—, la cuota diaria por IP frena la
 * suma de una IP, y la cuota global de altas pone el techo del servicio sin importar cuántas IP
 * participen. Esa última es la única que no se esquiva repartiendo intentos, y hoy es el único tope
 * honesto del número de organizaciones que pueden nacer en un día (ver
 * {@code docs/limitacion-registro-publico.md}). Las otras dos propiedades no son límites: el techo de IP
 * rastreadas acota la memoria del proceso y {@code confiar-en-proxy} decide si se puede leer la cabecera
 * reenviada (ver {@link DireccionDeOrigen}).</p>
 *
 * <p><strong>Una errata aborta el arranque, y una propiedad en blanco también.</strong> Un valor que no
 * sea un entero positivo se rechaza con un mensaje que nombra la propiedad, igual que
 * {@code auth.integracion.modo} y la llave maestra de cifrado (ADR-009, ADR-017): un límite en cero o
 * negativo no es «desactivado», es una configuración que nadie quiso y que dejaría el registro sin
 * protección o cerrado para siempre. Una propiedad <strong>presente y en blanco</strong> se trata igual
 * que una inválida: en la línea base versionada todos los valores tienen un default, así que un blanco
 * solo aparece cuando algo se resolvió vacío —una variable de entorno sin valor, una copia local
 * incompleta—, y en ese caso callar y usar el default esconde la avería. La propiedad
 * <strong>ausente</strong> sí toma su valor por omisión: es el caso de un perfil que no la declara.</p>
 *
 * @param intentosPorMinuto  altas admitidas por IP en un minuto
 * @param intentosPorDia     altas admitidas por IP en 24 horas
 * @param cuotaDeAltasPorDia altas admitidas en total por la instancia en 24 horas
 * @param maximoDeIps        máximo de IP rastreadas a la vez; al llegar, se descarta la menos usada
 * @param confiarEnProxy     {@code true} solo si hay un proxy de confianza delante de esta instancia
 */
public record PropiedadesDelLimite(int intentosPorMinuto, int intentosPorDia, int cuotaDeAltasPorDia,
        int maximoDeIps, boolean confiarEnProxy) {

    /** Propiedad de la ventana corta. */
    public static final String PROPIEDAD_INTENTOS_POR_MINUTO =
            "app.seguridad.limite.registro.intentos-por-minuto";

    /** Propiedad de la cuota diaria por IP. */
    public static final String PROPIEDAD_INTENTOS_POR_DIA =
            "app.seguridad.limite.registro.intentos-por-dia";

    /** Propiedad de la cuota diaria global de altas. */
    public static final String PROPIEDAD_CUOTA_DE_ALTAS_POR_DIA =
            "app.seguridad.limite.registro.cuota-de-altas-por-dia";

    /** Propiedad del techo de memoria: cuántas IP se rastrean a la vez. */
    public static final String PROPIEDAD_MAXIMO_DE_IPS = "app.seguridad.limite.registro.maximo-de-ips";

    /** Propiedad que autoriza a leer la IP de la cabecera reenviada. */
    public static final String PROPIEDAD_CONFIAR_EN_PROXY = "app.seguridad.confiar-en-proxy";

    /** Valor por omisión de la ventana corta: cinco altas por minuto y por IP. */
    public static final int POR_MINUTO_POR_OMISION = 5;

    /** Valor por omisión de la cuota diaria por IP: veinte altas por día y por IP. */
    public static final int POR_DIA_POR_OMISION = 20;

    /** Valor por omisión de la cuota global: cien altas por día para la instancia. */
    public static final int CUOTA_DE_ALTAS_POR_DIA_POR_OMISION = 100;

    /**
     * Valor por omisión del techo de IP rastreadas: diez mil. Con una lista de intentos por IP acotada
     * por la cuota diaria, son unos pocos megabytes en el peor caso, y deja sitio de sobra para el
     * tráfico real de una instancia.
     */
    public static final int MAXIMO_DE_IPS_POR_OMISION = 10_000;

    /**
     * Mensaje único de configuración inválida: nombra las propiedades, los valores por omisión y la
     * decisión. Sin esos datos, el que despliega tiene que investigar; con ellos, corrige el arranque.
     */
    public static final String MENSAJE_INVALIDO =
            "Configuración del límite del registro público inválida: "
                    + PROPIEDAD_INTENTOS_POR_MINUTO + ", " + PROPIEDAD_INTENTOS_POR_DIA + ", "
                    + PROPIEDAD_CUOTA_DE_ALTAS_POR_DIA + " y " + PROPIEDAD_MAXIMO_DE_IPS
                    + " deben ser enteros positivos y no pueden quedar en blanco (por omisión "
                    + POR_MINUTO_POR_OMISION + " por minuto y por IP, " + POR_DIA_POR_OMISION
                    + " por día y por IP, " + CUOTA_DE_ALTAS_POR_DIA_POR_OMISION
                    + " altas por día en total y " + MAXIMO_DE_IPS_POR_OMISION
                    + " IP rastreadas). " + PROPIEDAD_CONFIAR_EN_PROXY + " debe ser true o false. "
                    + "Ver ADR-018 en docs/decisiones.md";

    /** Sufijo del mensaje que nombra la propiedad concreta que está mal. */
    private static final String PROPIEDAD_CON_PROBLEMA = " Propiedad con problema: ";

    /**
     * Lee y valida las cinco propiedades del entorno.
     *
     * @param entorno entorno de la aplicación
     * @return las propiedades validadas
     * @throws IllegalStateException si un límite no es un entero positivo o está en blanco
     */
    public static PropiedadesDelLimite desdeEntorno(Environment entorno) {
        return new PropiedadesDelLimite(
                enteroPositivo(entorno, PROPIEDAD_INTENTOS_POR_MINUTO, POR_MINUTO_POR_OMISION),
                enteroPositivo(entorno, PROPIEDAD_INTENTOS_POR_DIA, POR_DIA_POR_OMISION),
                enteroPositivo(entorno, PROPIEDAD_CUOTA_DE_ALTAS_POR_DIA, CUOTA_DE_ALTAS_POR_DIA_POR_OMISION),
                enteroPositivo(entorno, PROPIEDAD_MAXIMO_DE_IPS, MAXIMO_DE_IPS_POR_OMISION),
                booleano(entorno, PROPIEDAD_CONFIAR_EN_PROXY));
    }

    private static int enteroPositivo(Environment entorno, String propiedad, int porOmision) {
        String valor = valorDeclarado(entorno, propiedad);
        if (valor == null) {
            return porOmision;
        }
        int limite;
        try {
            limite = Integer.parseInt(valor.trim());
        } catch (NumberFormatException excepcion) {
            throw new IllegalStateException(MENSAJE_INVALIDO + PROPIEDAD_CON_PROBLEMA + propiedad,
                    excepcion);
        }
        if (limite < 1) {
            throw new IllegalStateException(MENSAJE_INVALIDO + PROPIEDAD_CON_PROBLEMA + propiedad);
        }
        return limite;
    }

    private static boolean booleano(Environment entorno, String propiedad) {
        String valor = valorDeclarado(entorno, propiedad);
        if (valor == null) {
            return false;
        }
        if ("true".equalsIgnoreCase(valor.trim())) {
            return true;
        }
        if ("false".equalsIgnoreCase(valor.trim())) {
            return false;
        }
        throw new IllegalStateException(MENSAJE_INVALIDO + PROPIEDAD_CON_PROBLEMA + propiedad);
    }

    /**
     * Devuelve el valor declarado de una propiedad, o {@code null} si no está declarada.
     *
     * @param entorno   entorno de la aplicación
     * @param propiedad nombre de la propiedad
     * @return el valor recortado, o {@code null} si la propiedad no existe
     * @throws IllegalStateException si la propiedad existe pero está en blanco
     */
    private static String valorDeclarado(Environment entorno, String propiedad) {
        String valor = entorno.getProperty(propiedad);
        if (valor == null) {
            return null;
        }
        if (valor.isBlank()) {
            throw new IllegalStateException(MENSAJE_INVALIDO + PROPIEDAD_CON_PROBLEMA + propiedad);
        }
        return valor;
    }
}
