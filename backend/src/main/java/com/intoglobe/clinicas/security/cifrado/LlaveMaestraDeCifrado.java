package com.intoglobe.clinicas.security.cifrado;

import java.util.Objects;

/**
 * Cifrado en uso del proceso: el punto por el que Hibernate y el arranque se encuentran.
 *
 * <p><strong>Por qué un registro de proceso y no un bean.</strong> JPA instancia los
 * {@code AttributeConverter} con su propio constructor, fuera del contenedor de Spring, así que un
 * converter no puede recibir la llave por inyección de dependencias en todos los contextos. La
 * configuración de arranque ({@link CifradoStartupConfig}) lee la propiedad y deja aquí el cifrado
 * ya validado; el converter pide {@link #actual()} y no sabe nada de Spring.</p>
 *
 * <p><strong>Qué pasa cuando nadie lo llenó.</strong> Un contexto que corre JPA sin la configuración
 * de la aplicación —una rebanada {@code @DataJpaTest}, por ejemplo— no tiene de dónde recibirlo, y
 * fallaría en el primer guardado. Para ese caso se lee la misma llave del proceso: la propiedad
 * {@code galeno.cifrado.llave-maestra} como propiedad del sistema o la variable de entorno
 * {@code GALENO_CIFRADO_LLAVE_MAESTRA}, que es de donde la propia aplicación la toma. Pasa por la
 * misma validación y también falla cerrado: <strong>no existe un camino que cifre sin llave</strong>.
 * En la aplicación real el registro siempre lo llena el arranque, porque sin llave no levanta.</p>
 */
public final class LlaveMaestraDeCifrado {

    private static volatile CifradoDeApiKeys enUso;

    private LlaveMaestraDeCifrado() {
    }

    /**
     * Devuelve el cifrado en uso.
     *
     * @return el cifrado configurado
     * @throws IllegalStateException si no hay llave maestra configurada ni en el proceso
     */
    public static CifradoDeApiKeys actual() {
        CifradoDeApiKeys actual = enUso;
        if (actual != null) {
            return actual;
        }
        synchronized (LlaveMaestraDeCifrado.class) {
            if (enUso == null) {
                enUso = desdeElProceso();
            }
            return enUso;
        }
    }

    /**
     * Registra el cifrado que deja el arranque. Lo llama {@link CifradoStartupConfig}.
     *
     * @param cifrado cifrado ya validado
     */
    static void establecer(CifradoDeApiKeys cifrado) {
        enUso = Objects.requireNonNull(cifrado, "el cifrado en uso no puede ser nulo");
    }

    private static CifradoDeApiKeys desdeElProceso() {
        String valor = System.getProperty(CifradoDeApiKeys.PROPIEDAD);
        if (valor == null || valor.isBlank()) {
            valor = System.getenv(CifradoDeApiKeys.VARIABLE_DE_ENTORNO);
        }
        return CifradoDeApiKeys.desdeTexto(valor);
    }
}
