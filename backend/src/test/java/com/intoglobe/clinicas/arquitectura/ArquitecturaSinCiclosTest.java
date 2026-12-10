package com.intoglobe.clinicas.arquitectura;

import com.intoglobe.clinicas.arquitectura.ExcepcionesDeclaradas.Arista;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.dependencies.SliceRule;

import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * Ningún paquete del proyecto queda atrapado en un ciclo (ADR-020).
 *
 * <p>Un ciclo entre paquetes no rompe la compilación, así que se cuela sin ruido: se convierte en
 * un problema el día que alguien quiere reutilizar una de las dos partes y arrastra la otra, o
 * cuando hay que probarla y la inicialización de las dos se necesita mutuamente. Las aristas que
 * forman ciclo hoy están eximidas <strong>por par de clases</strong>, desde
 * {@link ExcepcionesDeclaradas}, que es también lo que aplica la regla del modelo y lo que la
 * prueba de alcance compara contra el bytecode.</p>
 *
 * <p>Son dos reglas y no una porque la coincidencia de rebanadas de ArchUnit admite un solo grupo
 * de captura: la primera cubre los paquetes de primer nivel y la segunda las fronteras de salida,
 * que viven un nivel más abajo.</p>
 */
@AnalyzeClasses(packages = "com.intoglobe.clinicas", importOptions = ImportOption.DoNotIncludeTests.class)
class ArquitecturaSinCiclosTest {

    @ArchTest
    static final ArchRule noHayCiclosEntreLosPaquetesDePrimerNivel = sinCiclosEntrePaquetesDePrimerNivel();

    @ArchTest
    static final ArchRule noHayCiclosEntreLasFronterasDeSalida = slices()
            .matching("com.intoglobe.clinicas.integracion.(*)..")
            .should().beFreeOfCycles()
            .as("integracion.auth e integracion.audit no forman ciclos")
            .because("son dos contratos con sistemas externos distintos: la auditoría no puede depender del alta de cuentas ni al revés, o el fallo de una frontera arrastra a la otra");

    private static ArchRule sinCiclosEntrePaquetesDePrimerNivel() {
        SliceRule regla = slices()
                .matching("com.intoglobe.clinicas.(*)..")
                .should().beFreeOfCycles();
        for (Arista arista : ExcepcionesDeclaradas.TODAS) {
            regla = regla.ignoreDependency(arista.origen(), arista.destino());
        }
        return regla.as("los paquetes de primer nivel no forman ciclos")
                .because("un ciclo entre paquetes ata dos partes que deberían poder cambiar y probarse por separado; las únicas aristas eximidas son las que declara ADR-020");
    }
}
