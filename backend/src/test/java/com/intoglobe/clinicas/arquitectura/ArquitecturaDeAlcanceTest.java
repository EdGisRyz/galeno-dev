package com.intoglobe.clinicas.arquitectura;

import java.util.List;
import java.util.ServiceLoader;

import org.junit.jupiter.api.Test;
import org.junit.platform.engine.TestEngine;

import com.intoglobe.clinicas.arquitectura.ExcepcionesDeclaradas.Arista;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guarda contra el verde vacío de las reglas de arquitectura (ADR-020).
 *
 * <p>Un conjunto de reglas de ArchUnit puede pasar sin comprobar nada por tres caminos, y los tres
 * son silenciosos: que el motor no esté registrado —entonces las clases con {@code @ArchTest} no se
 * ejecutan y el build termina en verde—, que una regla no tenga sujeto porque su paquete se
 * renombró, o que una excepción declarada ya no corresponda a ninguna arista real.</p>
 *
 * <p>Esta clase es una prueba <strong>de JUnit</strong>, no de ArchUnit, y es deliberado: si fuera
 * {@code @ArchTest} no podría denunciar el primer caso, porque ella misma dejaría de ejecutarse con
 * el motor ausente. Por eso importa las clases con {@link ClassFileImporter} en vez de con
 * {@code @AnalyzeClasses}.</p>
 *
 * <p>La tercera comprobación es la que mantiene honesta la tabla de ADR-020: las aristas eximidas se
 * comparan contra las que existen en el bytecode, así que una excepción de más o de menos falla aquí
 * en vez de quedarse escrita en el documento. Cuando una excepción desaparezca de verdad —porque el
 * código se movió—, hay que actualizar el ADR y {@link ExcepcionesDeclaradas} a la vez.</p>
 */
class ArquitecturaDeAlcanceTest {

    /** Todo paquete con una regla de dependencia; si uno se queda sin clases, la regla es vacía. */
    private static final List<String> PAQUETES_CON_REGLA = List.of(
            "..controller..",
            "..service..",
            "..repository..",
            "..model..",
            "..mapper..",
            "..security..",
            "..integracion.auth..",
            "..integracion.audit..",
            "..validation..",
            "..dto..");

    private static final JavaClasses CLASES_DE_PRODUCCION = new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages("com.intoglobe.clinicas");

    @Test
    void elMotorDeArchUnitEstaRegistradoYLasReglasTienenSujeto() {
        List<String> motores = ServiceLoader.load(TestEngine.class).stream()
                .map(proveedor -> proveedor.get().getId())
                .toList();
        assertThat(motores)
                .as("sin el motor `archunit` en el ServiceLoader, las clases con @ArchTest no se ejecutan como pruebas y el build pasa en verde sin comprobar ninguna regla")
                .contains("archunit");
        assertThat(CLASES_DE_PRODUCCION)
                .as("el import de producción tiene que traer clases: un import vacío deja todas las reglas sin sujeto")
                .isNotEmpty();
    }

    @Test
    void cadaPaqueteConReglaTieneSujeto() {
        for (String paquete : PAQUETES_CON_REGLA) {
            assertThat(CLASES_DE_PRODUCCION.that(JavaClass.Predicates.resideInAPackage(paquete)))
                    .as("clases del paquete %s: una regla sin sujeto no prohíbe nada", paquete)
                    .isNotEmpty();
        }
    }

    @Test
    void lasAristasEximidasSonExactamenteLasDeclaradas() {
        assertThat(ExcepcionesDeclaradas.aristasEntre(
                CLASES_DE_PRODUCCION, ExcepcionesDeclaradas.MODELO, ExcepcionesDeclaradas.SEGURIDAD))
                .as("aristas model → security: ADR-020 exime solo el @Convert de ConfiguracionTenant, ni una más ni una menos")
                .containsExactlyInAnyOrderElementsOf(
                        claves(ExcepcionesDeclaradas.DEL_MODELO_HACIA_SEGURIDAD));
        assertThat(ExcepcionesDeclaradas.aristasEntre(
                CLASES_DE_PRODUCCION, ExcepcionesDeclaradas.SEGURIDAD, ExcepcionesDeclaradas.CONFIG))
                .as("aristas security → config: ADR-020 exime solo SecurityConfig → CorsConfig, ni una más ni una menos")
                .containsExactlyInAnyOrderElementsOf(
                        claves(ExcepcionesDeclaradas.DE_SEGURIDAD_HACIA_CONFIG));
    }

    private static List<String> claves(List<Arista> aristas) {
        return aristas.stream().map(Arista::clave).toList();
    }
}
