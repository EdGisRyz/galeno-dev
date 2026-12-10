package com.intoglobe.clinicas.arquitectura;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import com.intoglobe.clinicas.config.CorsConfig;
import com.intoglobe.clinicas.model.ConfiguracionTenant;
import com.intoglobe.clinicas.security.SecurityConfig;
import com.intoglobe.clinicas.security.cifrado.ApiKeyCifradaConverter;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;

/**
 * Las excepciones de ADR-020, declaradas una sola vez.
 *
 * <p>Un par de clases eximido se declara aquí y lo usan tres pruebas: la regla que lo aplica
 * ({@link ArquitecturaDependenciasTest}), la regla de ciclos que lo ignora
 * ({@link ArquitecturaSinCiclosTest}) y la prueba de alcance que comprueba que las aristas
 * eximidas son exactamente las que existen en el bytecode ({@link ArquitecturaDeAlcanceTest}). Si
 * alguien añade una excepción en un sitio y no en los otros dos, la suite falla.</p>
 *
 * <p>La excepción es siempre un par <strong>origen → destino</strong>, nunca una clase de origen
 * eximida entera: eximir la clase escondería cualquier otra arista suya hacia el mismo paquete.</p>
 */
final class ExcepcionesDeclaradas {

    static final String MODELO = "com.intoglobe.clinicas.model";
    static final String SEGURIDAD = "com.intoglobe.clinicas.security";
    static final String CONFIG = "com.intoglobe.clinicas.config";

    /** Una arista eximida, con la clase concreta de cada extremo. */
    record Arista(Class<?> origen, Class<?> destino) {

        String clave() {
            return origen.getName() + " -> " + destino.getName();
        }
    }

    /** ADR-020, excepción 1: la entidad cifrada nombra el converter de JPA en sus {@code @Convert}. */
    static final List<Arista> DEL_MODELO_HACIA_SEGURIDAD = List.of(
            new Arista(ConfiguracionTenant.class, ApiKeyCifradaConverter.class));

    /** ADR-020, excepción 2: la cadena de seguridad importa la política CORS que vive en {@code config}. */
    static final List<Arista> DE_SEGURIDAD_HACIA_CONFIG = List.of(
            new Arista(SecurityConfig.class, CorsConfig.class));

    /** Todas las excepciones, para la regla de ciclos. */
    static final List<Arista> TODAS = Stream
            .concat(DEL_MODELO_HACIA_SEGURIDAD.stream(), DE_SEGURIDAD_HACIA_CONFIG.stream())
            .toList();

    static boolean estaEnElPaquete(JavaClass clase, String paquete) {
        return clase.getPackageName().equals(paquete) || clase.getPackageName().startsWith(paquete + ".");
    }

    /**
     * Aristas reales, medidas sobre el bytecode, de un paquete a otro (ambos con sus subpaquetes).
     * Es la medición con la que se escribe la tabla de ADR-020: un import sin uso o una constante
     * inlinada no aparecen aquí, porque no dejan referencia en el {@code .class}.
     */
    static Set<String> aristasEntre(JavaClasses clases, String paqueteOrigen, String paqueteDestino) {
        Set<String> aristas = new LinkedHashSet<>();
        for (JavaClass origen : clases) {
            if (!estaEnElPaquete(origen, paqueteOrigen)) {
                continue;
            }
            for (Dependency dependencia : origen.getDirectDependenciesFromSelf()) {
                JavaClass destino = dependencia.getTargetClass();
                if (estaEnElPaquete(destino, paqueteDestino)) {
                    aristas.add(origen.getName() + " -> " + destino.getName());
                }
            }
        }
        return aristas;
    }

    private ExcepcionesDeclaradas() {
    }
}
