package com.intoglobe.clinicas.arquitectura;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * La producción no nombra clases de prueba (ADR-020).
 *
 * <p><strong>Esta regla es una red, no una garantía.</strong> Con Maven no puede fallar: el
 * classpath de {@code main} excluye {@code target/test-classes}, así que el caso ni compila. Sirve
 * para el caso en el que sí puede ocurrir —un IDE con todo el módulo en un solo classpath, un
 * build incremental que reutiliza {@code test-classes}— y por eso se conserva. Lo que sí se
 * comprueba de verdad es que el predicado que separa producción de prueba reconozca las dos
 * colecciones: sin eso la regla pasaría sin evaluar nada, y de eso se encarga la comprobación de
 * abajo.</p>
 *
 * <p>La distinción no se puede hacer por paquete —las pruebas viven en el mismo paquete que la
 * clase que prueban, bajo {@code src/test/java}—, así que el predicado mira la ubicación
 * compilada, que es el mismo criterio con el que ArchUnit decide qué es una prueba.</p>
 */
@AnalyzeClasses(packages = "com.intoglobe.clinicas")
class ArquitecturaDePruebasTest {

    private static final String UBICACION_DE_PRUEBAS = "test-classes";

    private static final DescribedPredicate<JavaClass> ES_CLASE_DE_PRUEBA =
            new DescribedPredicate<>("se compila en target/test-classes") {
                @Override
                public boolean test(JavaClass clase) {
                    return clase.getSource()
                            .map(fuente -> fuente.getUri().toString().contains(UBICACION_DE_PRUEBAS))
                            .orElse(false);
                }
            };

    private static final DescribedPredicate<JavaClass> ES_CLASE_DE_PRODUCCION =
            new DescribedPredicate<>("se compila fuera de target/test-classes") {
                @Override
                public boolean test(JavaClass clase) {
                    return !ES_CLASE_DE_PRUEBA.test(clase);
                }
            };

    @ArchTest
    static final ArchRule laProduccionNoDependeDeLasPruebas = noClasses()
            .that(ES_CLASE_DE_PRODUCCION)
            .should().dependOnClassesThat(ES_CLASE_DE_PRUEBA)
            .because("una clase de main que nombra una prueba no compila con `mvn package` ni existe en el artefacto, aunque el IDE la resuelva");

    @ArchTest
    static void lasDosColeccionesSeReconocen(JavaClasses clases) {
        assertThat(clases.that(ES_CLASE_DE_PRUEBA))
                .as("ArchUnit tiene que ver las clases de target/test-classes: si el predicado deja de reconocerlas, la regla de producción contra pruebas pasaría sin comprobar nada")
                .isNotEmpty();
        assertThat(clases.that(ES_CLASE_DE_PRODUCCION))
                .as("ArchUnit tiene que ver las clases de target/classes, no solo las de prueba")
                .isNotEmpty();
    }
}
