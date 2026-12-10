package com.intoglobe.clinicas.arquitectura;

import java.util.List;

import com.tngtech.archunit.core.domain.JavaMember;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

/**
 * Las dependencias de producción entran por el constructor, no por atributo ni por setter
 * (ADR-020).
 *
 * <p>Con inyección por atributo o por método el objeto se puede construir sin sus colaboradores y
 * las pruebas necesitan el contenedor de Spring o reflexión para rellenarlos; con constructor, la
 * lista de dependencias se lee en la firma y un colaborador que falte es un error de compilación.
 * Hoy ninguna clase de {@code main} anota miembros para inyectar, así que las reglas se escriben
 * sin excepciones: si mañana alguna lo necesita, la excepción se declara en el ADR en vez de
 * aflojar la condición.</p>
 *
 * <p>Las anotaciones se comparan por nombre y no por {@code Class} a propósito: {@code @Inject} y
 * {@code @Resource} no están en el classpath de este módulo, y nombrarlas como constante de tipo
 * obligaría a añadir una dependencia solo para poder prohibirlas.</p>
 */
@AnalyzeClasses(packages = "com.intoglobe.clinicas", importOptions = ImportOption.DoNotIncludeTests.class)
class ArquitecturaInyeccionPorConstructorTest {

    private static final List<String> ANOTACIONES_DE_INYECCION = List.of(
            "org.springframework.beans.factory.annotation.Autowired",
            "org.springframework.beans.factory.annotation.Value",
            "jakarta.inject.Inject",
            "jakarta.annotation.Resource");

    @ArchTest
    static final ArchRule losAtributosNoRecibenInyeccion = fields()
            .should(sinInyeccionPor("atributo"))
            .because("un atributo inyectado esconde la dependencia de la firma y obliga a arrancar el contenedor para probar la clase");

    @ArchTest
    static final ArchRule losMetodosNoRecibenInyeccion = methods()
            .should(sinInyeccionPor("método"))
            .because("un setter inyectado esconde la dependencia igual que un atributo y además deja el objeto a medio construir entre la creación y la inyección");

    private static ArchCondition<JavaMember> sinInyeccionPor(String tipoDeMiembro) {
        return new ArchCondition<>("no recibir inyección por " + tipoDeMiembro) {
            @Override
            public void check(JavaMember miembro, ConditionEvents eventos) {
                for (String anotacion : ANOTACIONES_DE_INYECCION) {
                    if (miembro.isAnnotatedWith(anotacion)) {
                        eventos.add(SimpleConditionEvent.violated(miembro, miembro.getFullName()
                                + " recibe inyección por " + tipoDeMiembro + " con @"
                                + anotacion.substring(anotacion.lastIndexOf('.') + 1)
                                + ": muévela al constructor"));
                    }
                }
            }
        };
    }
}
