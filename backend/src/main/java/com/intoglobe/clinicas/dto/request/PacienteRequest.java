package com.intoglobe.clinicas.dto.request;

import java.time.LocalDate;

import com.intoglobe.clinicas.model.Paciente;
import com.intoglobe.clinicas.validation.PatronesDeFormato;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Cuerpo de entrada para crear y actualizar un paciente.
 *
 * <p>No incluye la organización porque la pertenencia es el límite de tenant y es inmutable: llega por el
 * path del {@code POST} y el {@code PUT} no la recibe, así que el cuerpo no puede expresar un cambio de
 * dueño y un solo DTO sirve para las dos operaciones. Tampoco incluye {@code activo} ni
 * {@code createdAt}: la baja y la reactivación son operaciones propias y la fecha de alta la asigna el
 * sistema.</p>
 *
 * <p><strong>Dos ausencias a propósito.</strong> {@code email} no lleva {@code @Email} porque la columna
 * de V1 no declara formato: validarlo aquí rechazaría datos que hoy se almacenan. {@code notas} no
 * declara longitud porque la columna es {@code TEXT}.</p>
 *
 * <p><strong>La CURP es opcional</strong> —urgencia, menor, extranjero— y no lleva {@code @NotBlank};
 * vacía se guarda como {@code null} para no competir por el hueco de la restricción única. Llega ya
 * canónica a la validación porque el constructor compacto delega en
 * {@link Paciente#normalizarCurp(String)}: de ahí que el {@code @Pattern} exija la forma canónica y
 * acepte minúsculas. La validación es <strong>estructural</strong>: comprobar que la CURP existe en el
 * registro nacional queda fuera de alcance.</p>
 *
 * <p>El resto de los opcionales no se normaliza, porque el {@code PUT} es un reemplazo y una cadena
 * vacía significa «campo presente y vacío». Solo la CURP se canoniza, porque de ella depende la
 * unicidad.</p>
 *
 * <p><strong>Formato de la ficha.</strong> Nombre, ocupación, nombre del responsable y parentesco son
 * texto sin dígitos; los dos teléfonos comparten la regla de teléfono; y las expresiones son las de
 * {@link PatronesDeFormato}, las mismas de médico y consultorio, porque dos copias desincronizadas
 * aceptarían en un formulario lo que rechazan en otro. El <strong>domicilio es libre</strong> con solo
 * un máximo: una dirección lleva número —{@code Av. Juárez 210}— y aplicarle el alfabeto del nombre
 * rechazaría la mitad de las reales.</p>
 *
 * <p><strong>Parentesco y responsable se validan juntos.</strong> Cada campo por separado puede ser
 * correcto y aun así la ficha no describe nada: un parentesco informado con el responsable vacío dice qué
 * es esa persona sin decir quién es. Va en una sola dirección: los dos vacíos son el caso normal —un
 * paciente que llega solo al mostrador— y un responsable sin parentesco también es válido.</p>
 *
 * <p>Las validaciones Jakarta viven aquí, nunca en la entidad.</p>
 *
 * @param nombre          nombre del paciente (obligatorio, 1..160 caracteres, sin dígitos)
 * @param telefono        teléfono de contacto (opcional, 7..20 caracteres: dígitos, {@code +} inicial
 *                        opcional, espacios, guiones y paréntesis)
 * @param fechaNacimiento fecha de nacimiento (opcional, {@code DATE} sin hora ni zona)
 * @param sexo            sexo registrado (opcional, uno de {@code M}, {@code F}, {@code O})
 * @param email           correo electrónico (opcional, máx. 180 caracteres, sin validación de formato)
 * @param notas           notas libres (opcional, columna {@code TEXT})
 * @param curp            CURP del paciente (opcional, 18 posiciones; se guarda canónica)
 * @param ocupacion       ocupación del paciente (opcional, máx. 120 caracteres, sin dígitos)
 * @param domicilio       domicilio del paciente (opcional y libre, máx. 240 caracteres)
 * @param nombreResponsable nombre del responsable (opcional, máx. 160 caracteres, sin dígitos)
 * @param telefonoResponsable teléfono del responsable (opcional, 7..20 caracteres, regla de {@code telefono})
 * @param parentesco      parentesco del responsable (opcional, máx. 40 caracteres, sin dígitos); si viene
 *                        informado, exige {@code nombreResponsable}
 */
public record PacienteRequest(

        @Schema(description = "Nombre completo del paciente (obligatorio, 1 a 160 caracteres; "
                + "letras, espacios, punto, guion y apóstrofo, sin dígitos).",
                example = "María López Ramírez")
        @NotBlank
        @Size(min = 1, max = 160)
        // Sin dígitos. El blanco lo rechaza @NotBlank, que es quien tiene el mensaje propio.
        @Pattern(regexp = PatronesDeFormato.TEXTO_SIN_DIGITOS)
        String nombre,

        @Schema(description = "Teléfono de contacto del paciente; null o vacío si no se registró. "
                + "De 7 a 20 caracteres: dígitos, un + inicial opcional, espacios, guiones y paréntesis.",
                example = "+52 55 5555 4321")
        // El máximo de 20 vive dentro del patrón compartido: un @Size además produciría dos
        // mensajes para el mismo dato.
        @Pattern(regexp = PatronesDeFormato.TELEFONO)
        String telefono,

        @Schema(description = "Fecha de nacimiento del paciente; null si no se registró.",
                example = "1985-03-14")
        LocalDate fechaNacimiento,

        @Schema(description = "Sexo registrado: M, F u O; null si no se registró.",
                example = "F",
                allowableValues = {"M", "F", "O"})
        @Size(max = 1)
        @Pattern(regexp = "^[MFO]$")
        String sexo,

        @Schema(description = "Correo electrónico del paciente; null si no se registró, máximo 180 caracteres.",
                example = "maria.lopez@example.com")
        @Size(max = 180)
        String email,

        @Schema(description = "Notas libres sobre el paciente; null si no se registraron. La columna es TEXT, sin límite.",
                example = "Alergia a la penicilina")
        String notas,

        @Schema(description = "CURP del paciente; null o vacía si no se registró. Opcional, única "
                + "dentro de la organización y se guarda en mayúsculas.",
                example = "SASC850101MDFRRN01")
        @Size(max = 18)
        // Acepta vacío (la CURP es opcional) y minúsculas (el constructor compacto ya canonizó el
        // valor); con valor exige 18 posiciones: cuatro letras, seis dígitos, sexo, cinco letras,
        // homoclave y dígito de control. Estructural: la autoritativa es del registro nacional.
        @Pattern(regexp = "^$|^(?i)[A-Z]{4}\\d{6}[HM][A-Z]{5}[A-Z0-9]\\d$")
        String curp,

        @Schema(description = "Ocupación del paciente; null o vacía si no se registró, máximo 120 "
                + "caracteres, sin dígitos.",
                example = "Comerciante")
        @Size(max = 120)
        @Pattern(regexp = PatronesDeFormato.TEXTO_SIN_DIGITOS_OPCIONAL)
        String ocupacion,

        @Schema(description = "Domicilio del paciente; null o vacío si no se registró. Campo libre, "
                + "máximo 240 caracteres: una dirección lleva números y letras mezclados.",
                example = "Av. Reforma 123, Col. Centro")
        // Libre a propósito: aquí NO se aplica el patrón de texto sin dígitos. `Av. Juárez 210` es
        // una dirección válida y restringirla rompería la mayoría de las reales.
        @Size(max = 240)
        String domicilio,

        @Schema(description = "Nombre del responsable del paciente; null o vacío si no se registró, "
                + "máximo 160 caracteres, sin dígitos.",
                example = "Rosa Ramírez Silva")
        @Size(max = 160)
        @Pattern(regexp = PatronesDeFormato.TEXTO_SIN_DIGITOS_OPCIONAL)
        String nombreResponsable,

        @Schema(description = "Teléfono del responsable; null o vacío si no se registró. De 7 a 20 "
                + "caracteres: dígitos, un + inicial opcional, espacios, guiones y paréntesis.",
                example = "+52 55 5555 8765")
        @Pattern(regexp = PatronesDeFormato.TELEFONO)
        String telefonoResponsable,

        @Schema(description = "Parentesco del responsable con el paciente; null o vacío si no se "
                + "registró, máximo 40 caracteres, sin dígitos. Texto libre: la pantalla sugiere los "
                + "comunes, pero «amigo» o «vecino» también son válidos.",
                example = "Madre")
        @Size(max = 40)
        @Pattern(regexp = PatronesDeFormato.TEXTO_SIN_DIGITOS_OPCIONAL)
        String parentesco) {

    /**
     * Canoniza la CURP en el borde de la API, antes de que Bean Validation la mire.
     *
     * <p>Delega en {@link Paciente#normalizarCurp(String)}, única definición de la forma canónica: así
     * {@code "  sasc850101mdfrrn01 "} y {@code "SASC850101MDFRRN01"} son la misma CURP, y una CURP en
     * blanco es «no se registró» en lugar de una cadena vacía que competiría consigo misma.</p>
     */
    public PacienteRequest {
        curp = Paciente.normalizarCurp(curp);
    }

    /**
     * Regla de dos campos de la ficha: si hay parentesco, el nombre del responsable es obligatorio.
     *
     * <p>El nombre del método es el que el resumen de errores de validación usa para señalar la regla:
     * {@code El campo responsableInformadoCuandoHayParentesco es inválido}. Un parentesco en blanco cuenta
     * como «no registrado» y un responsable en blanco no cuenta como informado. El camino inverso no se
     * valida a propósito —un responsable sin parentesco es un dato real— y los dos vacíos tampoco producen
     * error.</p>
     *
     * @return {@code true} si la ficha cumple la regla de los dos campos
     */
    @AssertTrue(message = "Si se registra un parentesco, el nombre del responsable es obligatorio.")
    public boolean isResponsableInformadoCuandoHayParentesco() {
        boolean hayParentesco = parentesco != null && !parentesco.isBlank();
        boolean hayResponsable = nombreResponsable != null && !nombreResponsable.isBlank();
        return !hayParentesco || hayResponsable;
    }
}
