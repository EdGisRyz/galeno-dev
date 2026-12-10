package com.intoglobe.clinicas.arquitectura;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.intoglobe.clinicas.arquitectura.ExcepcionesDeclaradas.Arista;
import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Las direcciones de dependencia permitidas entre paquetes, afirmadas sobre el bytecode de
 * producción (ADR-020).
 *
 * <p>La arquitectura es en capas —{@code controller → service → repository}— y no Clean
 * Architecture: el modelo es a la vez entidad JPA y el servicio devuelve DTO. Lo que estas reglas
 * impiden no es el estilo, sino las direcciones que hoy funcionan por disciplina y que un cambio
 * distraído puede invertir sin que ninguna prueba de comportamiento lo note: el repositorio
 * llamando al servicio, el modelo conociendo la seguridad, el controlador saltándose la capa de
 * servicio.</p>
 *
 * <p>La excepción del modelo está eximida por <strong>par de clases</strong>
 * ({@link ExcepcionesDeclaradas}), no eximiendo la clase de origen: así otra arista de
 * {@code ConfiguracionTenant} hacia {@code security} sigue siendo una violación.</p>
 *
 * <p>Se analiza solo {@code main}: una prueba puede inyectar, crear dobles y saltarse capas sin
 * romper la arquitectura de la aplicación.</p>
 */
@AnalyzeClasses(packages = "com.intoglobe.clinicas", importOptions = ImportOption.DoNotIncludeTests.class)
class ArquitecturaDependenciasTest {

    @ArchTest
    static final ArchRule nadieDependeDelControlador = noClasses()
            .that().resideOutsideOfPackage("..controller..")
            .should().dependOnClassesThat().resideInAPackage("..controller..")
            .because("el controlador es la puerta HTTP: si una capa de abajo lo nombra, el flujo de la petición se invierte y esa capa deja de probarse sin MVC");

    @ArchTest
    static final ArchRule elControladorNoSeSaltaLaCapaDeServicio = noClasses()
            .that().resideInAPackage("..controller..")
            .should().dependOnClassesThat().resideInAnyPackage("..repository..", "..model..", "..mapper..", "..integracion.auth..")
            .because("el controlador delega en el servicio: tocar la base, la entidad o el alta de cuentas desde ahí duplica reglas que ya viven en la capa de aplicación");

    @ArchTest
    static final ArchRule elRepositorioNoDependeDeControladoresServiciosNiDto = noClasses()
            .that().resideInAPackage("..repository..")
            .should().dependOnClassesThat().resideInAnyPackage("..controller..", "..service..", "..dto..")
            .because("el repositorio es el borde de la base: si conoce el DTO o el servicio, la consulta arrastra reglas de aplicación y la capa de arriba deja de poder sustituirse");

    @ArchTest
    static final ArchRule elModeloNoDependeDeLaWebNiDeLosDtoNiDeLosServicios = noClasses()
            .that().resideInAPackage("..model..")
            .should().dependOnClassesThat().resideInAnyPackage("..controller..", "..service..", "..dto..")
            .because("las entidades son el centro del sistema y no deben saber quién las sirve: el mismo modelo lo usan los servicios, los mapeos y las migraciones");

    @ArchTest
    static final ArchRule elModeloNoDependeDeLaSeguridadSalvoLaAristaDeclarada = classes()
            .that().resideInAPackage("..model..")
            .should(noDependerDePaqueteSalvoLasAristasDeclaradas(
                    ExcepcionesDeclaradas.SEGURIDAD, ExcepcionesDeclaradas.DEL_MODELO_HACIA_SEGURIDAD))
            .because("la seguridad se apoya en el modelo y no al revés; la única arista que ADR-020 exime es ConfiguracionTenant → ApiKeyCifradaConverter, la que JPA obliga a nombrar en sus @Convert");

    @ArchTest
    static final ArchRule elMapeoNoDependeDeControladoresNiServicios = noClasses()
            .that().resideInAPackage("..mapper..")
            .should().dependOnClassesThat().resideInAnyPackage("..controller..", "..service..")
            .because("el mapeo traduce entidad a DTO: si conoce al que lo llama deja de ser una función pura y arrastra la capa de aplicación a la conversión");

    @ArchTest
    static final ArchRule laSeguridadNoDependeDeControladoresNiServicios = noClasses()
            .that().resideInAPackage("..security..")
            .should().dependOnClassesThat().resideInAnyPackage("..controller..", "..service..")
            .because("la cadena de seguridad corre antes de que exista un controlador o un servicio: depender de ellos obligaría a cargar la aplicación entera para autenticar una petición");

    @ArchTest
    static final ArchRule lasFronterasDeSalidaNoDependenDeControladoresNiServicios = noClasses()
            .that().resideInAPackage("..integracion..")
            .should().dependOnClassesThat().resideInAnyPackage("..controller..", "..service..")
            .because("integracion/* es el contrato con un sistema externo (ADR-020): la usa el servicio, y una frontera de salida no puede depender del caso de uso que la invoca");

    @ArchTest
    static final ArchRule laValidacionNoDependeDeLasCapasDeAplicacion = noClasses()
            .that().resideInAPackage("..validation..")
            .should().dependOnClassesThat().resideInAnyPackage("..controller..", "..service..", "..repository..")
            .because("los patrones de formato son constantes compartidas: si la validación baja al repositorio o sube al controlador, deja de poder compartirse sin arrastrar una capa entera");

    @ArchTest
    static final ArchRule losDtoNoDependenDeLaAplicacionNiDeLaSeguridad = noClasses()
            .that().resideInAPackage("..dto..")
            .should().dependOnClassesThat().resideInAnyPackage("..controller..", "..service..", "..repository..", "..security..")
            .because("el DTO es el contrato HTTP: si toca la persistencia, el caso de uso o la seguridad, cambiar la forma del contrato obliga a arrastrarlas y el controlador pierde su única frontera");

    /**
     * Prohíbe depender de {@code paqueteProhibido} salvo por los pares origen → destino eximidos.
     * Se escribe como condición propia porque ArchUnit no ofrece un {@code ignoreDependency} para
     * las reglas de dependencia simple (solo para rebanadas), y eximir la clase de origen entera
     * es exactamente lo que ADR-020 no promete.
     */
    private static ArchCondition<JavaClass> noDependerDePaqueteSalvoLasAristasDeclaradas(
            String paqueteProhibido, List<Arista> excepciones) {
        Set<String> clavesEximidas = excepciones.stream().map(Arista::clave).collect(Collectors.toUnmodifiableSet());
        return new ArchCondition<>("no depender de " + paqueteProhibido + " salvo las aristas que declara ADR-020") {
            @Override
            public void check(JavaClass origen, ConditionEvents eventos) {
                for (Dependency dependencia : origen.getDirectDependenciesFromSelf()) {
                    JavaClass destino = dependencia.getTargetClass();
                    boolean prohibida = ExcepcionesDeclaradas.estaEnElPaquete(destino, paqueteProhibido);
                    boolean eximida = clavesEximidas.contains(origen.getName() + " -> " + destino.getName());
                    if (prohibida && !eximida) {
                        eventos.add(SimpleConditionEvent.violated(dependencia, dependencia.getDescription()));
                    }
                }
            }
        };
    }
}
