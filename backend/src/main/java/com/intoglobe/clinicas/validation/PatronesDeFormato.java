package com.intoglobe.clinicas.validation;

/**
 * Patrones de formato compartidos por los DTO de entrada de la API: las reglas de <em>forma</em> de
 * los datos que se teclean en los formularios.
 *
 * <p>Viven en un solo sitio porque los usan varios módulos y una copia por módulo es una oportunidad
 * de que una acepte lo que otra rechaza. Son {@code String} porque {@code @Pattern(regexp = …)} exige
 * una constante de compilación. El porqué de cada expresión, y el espejo que tiene en
 * {@code frontend/src/lib/patronesDeFormato.ts}, están en ADR-023.</p>
 */
public final class PatronesDeFormato {

    /**
     * Texto sin dígitos para nombres de personas: letras Unicode con sus marcas, espacios, punto,
     * guion y apóstrofo. Acepta el blanco porque en un campo obligatorio lo rechaza
     * {@code @NotBlank}, con su propio mensaje (ADR-023).
     */
    public static final String TEXTO_SIN_DIGITOS = "^[\\p{L}\\p{M} .,'\\-]*$";

    /** Lo mismo aceptando la cadena vacía, para los campos opcionales, que no pasan por {@code @NotBlank}. */
    public static final String TEXTO_SIN_DIGITOS_OPCIONAL = "^$|" + TEXTO_SIN_DIGITOS;

    /**
     * Nombre de un local —consultorio o clínica—: admite dígitos pero exige al menos una letra, porque
     * {@code Consultorio 2} es un nombre real y {@code 454545} no. No se aplica a personas (ADR-023).
     */
    public static final String NOMBRE_DE_LOCAL = "^$|^ *$|^(?=.*[\\p{L}])[\\p{L}\\p{M} .,'\\-0-9]*$";

    /**
     * Teléfono opcional de 7 a 20 caracteres: dígitos, un {@code +} inicial y separadores literales
     * —espacio, guion y paréntesis—, con al menos un dígito. Los separadores no son {@code \s} para
     * que el espejo del navegador acepte exactamente lo mismo (ADR-023).
     */
    public static final String TELEFONO = "^$|^(?=.{7,20}$)(?=.*[0-9])\\+?[0-9(][0-9() -]*$";

    /**
     * Cédula profesional opcional: de 5 a 10 dígitos. Sustituye al {@code @Size} de la columna, porque
     * ya es más estricto y declarar los dos daría dos mensajes para el mismo dato.
     */
    public static final String CEDULA_PROFESIONAL = "^$|^[0-9]{5,10}$";

    /**
     * Correo de una <strong>cuenta de usuario</strong>: forma de correo, no la RFC completa. Acepta
     * mayúsculas porque la normalización ocurre después de validar, y no se aplica al correo del
     * paciente, que es un contacto opcional sin regla de formato (ADR-023).
     */
    public static final String CORREO_CUENTA =
            "^$|^[A-Za-z0-9._%+-]+@(?:[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?\\.)+[A-Za-z]{2,}$";

    private PatronesDeFormato() {
    }
}
