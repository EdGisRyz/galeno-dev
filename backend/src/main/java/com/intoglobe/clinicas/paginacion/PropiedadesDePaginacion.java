package com.intoglobe.clinicas.paginacion;

import org.springframework.core.env.Environment;

/**
 * Tamaños de página configurables (H12, ADR-019).
 *
 * <p>Dos valores y no uno: el tamaño por omisión es lo que recibe un cliente que pide página sin
 * pedir tamaño —una pantalla de tabla, cincuenta filas—, y el máximo es el techo que impide que
 * alguien pida {@code size=1000000} y convierta un listado en una consulta que serializa la clínica
 * entera. Sin ese techo, el parámetro {@code size} es una forma barata de agotar memoria y tiempo de
 * respuesta del servidor con una sola petición autenticada.</p>
 *
 * <p><strong>Una errata aborta el arranque.</strong> Es la misma regla que el límite del registro
 * público (ADR-018) y la llave maestra de cifrado (ADR-017): un valor que no sea un entero positivo,
 * un máximo por debajo del tamaño por omisión o una propiedad presente y en blanco detienen el
 * contexto nombrando la propiedad. Un cero no es «sin límite»: es una configuración que nadie quiso.
 * La propiedad ausente sí toma su valor por omisión, que es el caso de un perfil que no la declara.</p>
 *
 * @param tamanoPorOmision filas que devuelve una página cuando el cliente no pide tamaño
 * @param tamanoMaximo     filas que un cliente puede pedir como máximo
 */
public record PropiedadesDePaginacion(int tamanoPorOmision, int tamanoMaximo) {

    /** Propiedad del tamaño por omisión. */
    public static final String PROPIEDAD_TAMANO_POR_OMISION = "app.paginacion.tamano-por-omision";

    /** Propiedad del tamaño máximo. */
    public static final String PROPIEDAD_TAMANO_MAXIMO = "app.paginacion.tamano-maximo";

    /** Valor por omisión: cincuenta filas, la densidad de una pantalla de tabla. */
    public static final int TAMANO_POR_OMISION_POR_OMISION = 50;

    /** Valor por omisión del techo: doscientas filas por petición. */
    public static final int TAMANO_MAXIMO_POR_OMISION = 200;

    /**
     * Mensaje único de configuración inválida: nombra las propiedades, los valores por omisión y la
     * decisión, para que quien despliega corrija el arranque sin investigar.
     */
    public static final String MENSAJE_INVALIDO =
            "Configuración de la paginación inválida: " + PROPIEDAD_TAMANO_POR_OMISION + " y "
                    + PROPIEDAD_TAMANO_MAXIMO + " deben ser enteros positivos y no pueden quedar en blanco, "
                    + "y el máximo no puede ser menor que el tamaño por omisión (por omisión "
                    + TAMANO_POR_OMISION_POR_OMISION + " y " + TAMANO_MAXIMO_POR_OMISION + "). "
                    + "Ver ADR-019 en docs/decisiones.md";

    /** Sufijo del mensaje que nombra la propiedad concreta que está mal. */
    private static final String PROPIEDAD_CON_PROBLEMA = " Propiedad con problema: ";

    public PropiedadesDePaginacion {
        if (tamanoPorOmision < 1 || tamanoMaximo < 1) {
            throw new IllegalStateException(MENSAJE_INVALIDO);
        }
        if (tamanoMaximo < tamanoPorOmision) {
            throw new IllegalStateException(MENSAJE_INVALIDO + PROPIEDAD_CON_PROBLEMA + PROPIEDAD_TAMANO_MAXIMO);
        }
    }

    /**
     * Lee y valida las dos propiedades del entorno.
     *
     * @param entorno entorno de la aplicación
     * @return las propiedades validadas
     * @throws IllegalStateException si un valor falta en blanco, no es un número o está fuera de rango
     */
    public static PropiedadesDePaginacion desdeEntorno(Environment entorno) {
        int porOmision = enteroPositivo(entorno, PROPIEDAD_TAMANO_POR_OMISION, TAMANO_POR_OMISION_POR_OMISION);
        int maximo = enteroPositivo(entorno, PROPIEDAD_TAMANO_MAXIMO, TAMANO_MAXIMO_POR_OMISION);
        try {
            return new PropiedadesDePaginacion(porOmision, maximo);
        } catch (IllegalStateException excepcion) {
            throw new IllegalStateException(excepcion.getMessage() + " (" + PROPIEDAD_TAMANO_POR_OMISION
                    + "=" + porOmision + ", " + PROPIEDAD_TAMANO_MAXIMO + "=" + maximo + ")", excepcion);
        }
    }

    private static int enteroPositivo(Environment entorno, String propiedad, int porOmision) {
        String valor = entorno.getProperty(propiedad);
        if (valor == null) {
            return porOmision;
        }
        if (valor.isBlank()) {
            throw new IllegalStateException(MENSAJE_INVALIDO + PROPIEDAD_CON_PROBLEMA + propiedad);
        }
        int numero;
        try {
            numero = Integer.parseInt(valor.trim());
        } catch (NumberFormatException excepcion) {
            throw new IllegalStateException(MENSAJE_INVALIDO + PROPIEDAD_CON_PROBLEMA + propiedad, excepcion);
        }
        if (numero < 1) {
            throw new IllegalStateException(MENSAJE_INVALIDO + PROPIEDAD_CON_PROBLEMA + propiedad);
        }
        return numero;
    }
}
