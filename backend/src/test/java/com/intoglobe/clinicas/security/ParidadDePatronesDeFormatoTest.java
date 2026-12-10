package com.intoglobe.clinicas.security;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.intoglobe.clinicas.validation.PatronesDeFormato;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Paridad entre las reglas de formato del backend y su espejo del frontend (H10).
 *
 * <p>Las reglas de forma de los datos que se teclean viven <strong>dos veces</strong>, una por
 * lenguaje: las constantes de {@link PatronesDeFormato} que consumen los DTO con
 * {@code @Pattern(regexp = …)} y las expresiones de
 * {@code frontend/src/lib/patronesDeFormato.ts} que la pantalla usa para validar antes de enviar.
 * Ese diseño tiene un fallo silencioso: ajustar una regla de un solo lado deja al formulario
 * aceptando lo que la API rechaza —o al revés— y no rompe ninguna compilación. Esta prueba lo
 * convierte en un fallo de la suite.</p>
 *
 * <h2>Cómo compara</h2>
 *
 * <p><strong>No se comparan los textos tal cual</strong>, porque las dos partes escriben la misma
 * regla con formas distintas y todas son correctas: el backend ancla cada alternativa
 * ({@code ^$|^…$}), el frontend envuelve la alternancia en un grupo ({@code ^(?:|…)$}); el backend
 * escapa el guion ({@code \-}) y el frontend lo deja al final de la clase, donde ya es literal; la
 * cédula se escribe {@code [0-9]} en un lado y {@code \d} en el otro, que en las dos sintaxis
 * —sin banderas— es exactamente lo mismo. Comparar el texto obligaría a «arreglar» diferencias que
 * no cambian lo que se acepta, así que las dos expresiones se llevan a una <strong>forma
 * canónica</strong> con reglas pequeñas y declaradas, y se comparan esas:</p>
 *
 * <ol>
 *   <li>se quita el anclaje {@code ^} del principio y el {@code $} del final;</li>
 *   <li>si todo el patrón está envuelto en un grupo {@code (?: … )}, se desenvuelve;</li>
 *   <li>se parte en alternativas por los {@code |} de primer nivel —los que no están dentro de un
 *       grupo ni de una clase de caracteres— y, en cada rama, se quitan otra vez los anclajes de
 *       los extremos;</li>
 *   <li>en cada rama, {@code \-} pasa a {@code -}, {@code \d} a {@code [0-9]} —que es lo que
 *       significan en las dos sintaxis— y una clase de un solo elemento ({@code [\p{L}]}) se
 *       escribe sin corchetes ({@code \p{L}}), que es el mismo elemento.</li>
 * </ol>
 *
 * <p>Nada de eso puede tapar una divergencia real: las cuatro reglas son <em>equivalencias</em>
 * entre las dos sintaxis, se aplican a los dos lados por igual y ninguna borra un carácter que
 * forme parte de la regla. Lo que sí queda fuera de la comparación son los <em>mensajes</em>: su
 * redacción es del frontend y no tienen contraparte en el backend.</p>
 *
 * <h2>Cómo se extrae la expresión del frontend</h2>
 *
 * <p>Sin un analizador de TypeScript, con una regla simple y explícita: una declaración es
 * {@code export const PATRON_<NOMBRE> = <literal>;} y el fuente del patrón es lo que queda entre
 * <strong>la primera barra</strong> después del {@code =} y <strong>la última barra</strong> de la
 * declaración —la que cierra el literal—, tomando la declaración hasta su primer {@code ;}. Así
 * funciona también cuando el literal está en la línea siguiente, y no depende de que la expresión
 * no contenga barras. Las banderas ({@code u}) se ignoran a propósito: solo cambian el modo del
 * motor de JavaScript —con {@code u} los {@code \p{…}} significan lo mismo que en Java—, no la
 * regla.</p>
 *
 * <p><strong>Si el archivo del frontend cambia de forma</strong> —otro nombre de constante, otro
 * tipo de literal— la extracción se queda corta y la prueba falla diciéndolo; no hay verde vacío.
 * Y si se agrega una regla a un solo lado, también: los pares que se comparan están declarados
 * aquí, así que una expresión nueva obliga a registrar su pareja.</p>
 *
 * <p>La ruta es relativa al repositorio y se resuelve desde el directorio del módulo
 * ({@code backend/}) o desde la raíz, para que la prueba funcione igual con {@code ./mvnw} en
 * {@code backend} que desde el IDE. Si el archivo no está, el mensaje nombra las dos rutas
 * probadas: sin el espejo no se puede afirmar la paridad, y callarlo sería el fallo que esta
 * prueba existe para evitar.</p>
 */
class ParidadDePatronesDeFormatoTest {

    /** El espejo del frontend, relativo a la raíz del repositorio. */
    private static final Path ESPEJO_DESDE_LA_RAIZ =
            Path.of("frontend", "src", "lib", "patronesDeFormato.ts");

    /** El mismo espejo, relativo al directorio del módulo {@code backend}, que es el cwd de Maven. */
    private static final Path ESPEJO_DESDE_EL_MODULO =
            Path.of("..", "frontend", "src", "lib", "patronesDeFormato.ts");

    /**
     * Cabecera de una declaración de patrón en el archivo del frontend. Solo se reconocen las
     * constantes {@code PATRON_*}, que son las que tienen contraparte en el backend; los mensajes
     * ({@code MENSAJE_*}) y las funciones quedan fuera.
     */
    private static final Pattern DECLARACION =
            Pattern.compile("export const (PATRON_[A-Z0-9_]+)\\s*=\\s*");

    /**
     * Los pares que se comparan: constante del backend, su valor y el nombre de su espejo en el
     * frontend.
     *
     * <p>{@code TEXTO_SIN_DIGITOS_OPCIONAL} no aparece porque es una derivación
     * ({@code "^$|" + TEXTO_SIN_DIGITOS}) y el patrón base del frontend ya acepta la cadena vacía,
     * así que allí no existe una segunda constante que comparar.</p>
     */
    private static final List<Par> PARES = List.of(
            new Par("TEXTO_SIN_DIGITOS", PatronesDeFormato.TEXTO_SIN_DIGITOS,
                    "PATRON_TEXTO_SIN_DIGITOS"),
            new Par("NOMBRE_DE_LOCAL", PatronesDeFormato.NOMBRE_DE_LOCAL,
                    "PATRON_NOMBRE_DE_LOCAL"),
            new Par("TELEFONO", PatronesDeFormato.TELEFONO, "PATRON_TELEFONO"),
            new Par("CEDULA_PROFESIONAL", PatronesDeFormato.CEDULA_PROFESIONAL,
                    "PATRON_CEDULA_PROFESIONAL"),
            new Par("CORREO_CUENTA", PatronesDeFormato.CORREO_CUENTA, "PATRON_CORREO_CUENTA"));

    @Test
    @DisplayName("el espejo del frontend declara las mismas expresiones que PatronesDeFormato")
    void elEspejoDelFrontend_deberiaTenerLasMismasExpresionesQueElBackend() {
        var delFrontend = extraerDelFrontend(leerElEspejo());

        assertThat(delFrontend.keySet())
                .as("el frontend tiene que declarar exactamente las expresiones que se comparan: si "
                        + "cambió el nombre o el tipo de literal de alguna, esta prueba dejaría de verla "
                        + "y el verde sería falso; si se agregó una regla, regístrala aquí con su pareja")
                .containsExactlyInAnyOrderElementsOf(
                        PARES.stream().map(Par::nombreEnElFrontend).toList());

        for (var par : PARES) {
            var enElFrontend = delFrontend.get(par.nombreEnElFrontend());

            assertThat(enElFrontend)
                    .as("%s tiene que tener un fuente de patrón no vacío en el frontend",
                            par.nombreEnElFrontend())
                    .isNotBlank();
            assertThat(canonica(enElFrontend))
                    .as("%s (frontend) y PatronesDeFormato.%s (backend) tienen que ser la misma regla: "
                                    + "los dos archivos se cambian juntos o la pantalla acepta lo que la API "
                                    + "rechaza", par.nombreEnElFrontend(), par.nombreEnJava())
                    .isEqualTo(canonica(par.expresionEnJava()));
        }
    }

    @Test
    @DisplayName("la comparación falla si una de las dos partes cambia y la otra no")
    void laComparacion_deberiaDetectarUnaReglaQueSoloCambiaEnUnLado() {
        // El teléfono del backend exige al menos un dígito con esta anticipación.
        var delBackend = PatronesDeFormato.TELEFONO;
        var delFrontendDesactualizado = "^$|^(?=.{7,20}$)\\+?[0-9(][0-9() -]*$";

        assertThat(canonica(delFrontendDesactualizado))
                .as("quitar la anticipación es un cambio de regla y tiene que notarse")
                .isNotEqualTo(canonica(delBackend));
    }

    @Test
    @DisplayName("la forma canónica reconoce como iguales las dos maneras de escribir la misma regla")
    void laFormaCanonica_deberiaAceptarLasDosManerasDeEscribirLaMismaRegla() {
        assertThat(canonica("^$|^ *$|^(?=.*[\\p{L}])[\\p{L}\\p{M} .,'\\-0-9]*$"))
                .as("anclajes por rama y grupo envolvente son la misma alternancia")
                .isEqualTo(canonica("^(?:| *|(?=.*\\p{L})[\\p{L}\\p{M} .,'-0-9]*)$"));
        assertThat(canonica("^$|^[0-9]{5,10}$"))
                .as("\\d y [0-9] son la misma clase sin banderas")
                .isEqualTo(canonica("^(?:|\\d{5,10})$"));
    }

    @Test
    @DisplayName("la extracción lee las declaraciones del frontend, también si el literal baja de línea")
    void laExtraccion_deberiaLeerLasDeclaracionesDelFrontend() {
        var fuente = """
                /** Comentario que nombra PATRON_IGNORADO sin declararlo. */
                export const PATRON_UNO = /^a|b$/u;

                export const PATRON_DOS =
                  /^(?:|c)$/;

                export const MENSAJE_UNO = 'no es un patrón';
                """;

        var extraidos = extraerDelFrontend(fuente);

        assertThat(extraidos)
                .containsExactly(Map.entry("PATRON_UNO", "^a|b$"), Map.entry("PATRON_DOS", "^(?:|c)$"));
    }

    /**
     * Lee el espejo del frontend, o falla nombrando las rutas probadas.
     *
     * @return el contenido del archivo TypeScript
     */
    private static String leerElEspejo() {
        var ruta = encontrarElEspejo();
        try {
            return Files.readString(ruta, StandardCharsets.UTF_8);
        } catch (IOException excepcion) {
            throw new UncheckedIOException("No se pudo leer el espejo del frontend: " + ruta, excepcion);
        }
    }

    /**
     * Resuelve la ruta del espejo desde el directorio del módulo o desde la raíz del repositorio.
     *
     * @return la ruta del archivo, existente
     */
    private static Path encontrarElEspejo() {
        for (var candidata : List.of(ESPEJO_DESDE_EL_MODULO, ESPEJO_DESDE_LA_RAIZ)) {
            if (Files.isRegularFile(candidata)) {
                return candidata;
            }
        }
        throw new AssertionError("No se encontró el espejo de los patrones de formato en "
                + ESPEJO_DESDE_EL_MODULO.toAbsolutePath().normalize() + " ni en "
                + ESPEJO_DESDE_LA_RAIZ.toAbsolutePath().normalize()
                + ". Esta prueba compara PatronesDeFormato con el frontend y no puede afirmar la paridad"
                + " sin ese archivo: ejecútala desde el directorio del módulo backend o desde la raíz del"
                + " repositorio.");
    }

    /**
     * Extrae las expresiones declaradas en el archivo del frontend con la regla documentada en el
     * Javadoc de la clase.
     *
     * @param fuente contenido del archivo TypeScript
     * @return expresión de cada {@code PATRON_*}, en el orden en que aparece
     */
    private static Map<String, String> extraerDelFrontend(String fuente) {
        var extraidos = new LinkedHashMap<String, String>();
        for (Matcher cabecera = DECLARACION.matcher(fuente); cabecera.find(); ) {
            var fin = fuente.indexOf(';', cabecera.end());
            if (fin < 0) {
                break;
            }
            var fragmento = fuente.substring(cabecera.end(), fin);
            var abre = fragmento.indexOf('/');
            var cierra = fragmento.lastIndexOf('/');
            if (abre < 0 || cierra <= abre) {
                continue;
            }
            extraidos.put(cabecera.group(1), fragmento.substring(abre + 1, cierra).trim());
        }
        return extraidos;
    }

    /**
     * Lleva una expresión a la forma canónica que se compara, con las cuatro reglas documentadas
     * en el Javadoc de la clase.
     *
     * @param expresion expresión tal como está escrita en su lenguaje
     * @return la forma canónica, lista para comparar con la del otro lado
     */
    private static String canonica(String expresion) {
        var cuerpo = desenvolver(quitarAnclajesDeLosExtremos(expresion.trim()));
        var ramas = new ArrayList<String>();
        for (var rama : partirEnAlternativas(cuerpo)) {
            ramas.add(normalizarRama(rama));
        }
        return String.join("|", ramas);
    }

    /**
     * Quita el anclaje de inicio y el de fin del patrón completo, sin tocar un {@code $} escapado.
     */
    private static String quitarAnclajesDeLosExtremos(String cuerpo) {
        var resultado = cuerpo;
        if (resultado.startsWith("^")) {
            resultado = resultado.substring(1);
        }
        if (resultado.endsWith("$") && !resultado.endsWith("\\$")) {
            resultado = resultado.substring(0, resultado.length() - 1);
        }
        return resultado;
    }

    /**
     * Desenvuelve el grupo {@code (?: … )} cuando ocupa todo el patrón; si hay más contenido
     * alrededor, el grupo forma parte de la regla y se deja como está.
     */
    private static String desenvolver(String cuerpo) {
        if (!cuerpo.startsWith("(?:") || !cuerpo.endsWith(")")) {
            return cuerpo;
        }
        var profundidad = 0;
        var enClase = false;
        for (var i = 0; i < cuerpo.length(); i++) {
            var actual = cuerpo.charAt(i);
            if (actual == '\\') {
                i++;
                continue;
            }
            if (enClase) {
                enClase = actual != ']';
                continue;
            }
            if (actual == '[') {
                enClase = true;
            } else if (actual == '(') {
                profundidad++;
            } else if (actual == ')') {
                profundidad--;
                if (profundidad == 0) {
                    return i == cuerpo.length() - 1 ? cuerpo.substring(3, i) : cuerpo;
                }
            }
        }
        return cuerpo;
    }

    /**
     * Parte el patrón por los {@code |} de primer nivel, ignorando los que están dentro de un grupo
     * o de una clase de caracteres.
     */
    private static List<String> partirEnAlternativas(String cuerpo) {
        var ramas = new ArrayList<String>();
        var actual = new StringBuilder();
        var profundidad = 0;
        var enClase = false;
        for (var i = 0; i < cuerpo.length(); i++) {
            var caracter = cuerpo.charAt(i);
            if (caracter == '\\' && i + 1 < cuerpo.length()) {
                actual.append(caracter).append(cuerpo.charAt(i + 1));
                i++;
                continue;
            }
            if (enClase) {
                enClase = caracter != ']';
                actual.append(caracter);
                continue;
            }
            if (caracter == '[') {
                enClase = true;
            } else if (caracter == '(') {
                profundidad++;
            } else if (caracter == ')') {
                profundidad--;
            } else if (caracter == '|' && profundidad == 0) {
                ramas.add(actual.toString());
                actual.setLength(0);
                continue;
            }
            actual.append(caracter);
        }
        ramas.add(actual.toString());
        return ramas;
    }

    /** Normaliza una rama: anclajes sobrantes y las equivalencias entre las dos sintaxis. */
    private static String normalizarRama(String rama) {
        var resultado = quitarAnclajesDeLosExtremos(rama);
        return resultado
                .replace("\\-", "-")
                .replace("\\d", "[0-9]")
                .replaceAll("\\[\\\\p\\{([A-Za-z]+)\\}\\]", "\\\\p{$1}");
    }

    /**
     * Un par de la paridad.
     *
     * @param nombreEnJava        nombre de la constante en {@link PatronesDeFormato}
     * @param expresionEnJava     su valor, es decir la expresión regular de Java
     * @param nombreEnElFrontend  nombre de la constante espejo en el archivo del frontend
     */
    private record Par(String nombreEnJava, String expresionEnJava, String nombreEnElFrontend) {
    }
}
