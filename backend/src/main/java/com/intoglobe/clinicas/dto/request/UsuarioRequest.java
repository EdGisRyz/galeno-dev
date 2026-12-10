package com.intoglobe.clinicas.dto.request;

import java.util.UUID;

import com.intoglobe.clinicas.model.RolUsuario;
import com.intoglobe.clinicas.model.Usuario;
import com.intoglobe.clinicas.validation.PatronesDeFormato;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Cuerpo de entrada para crear y actualizar una cuenta de usuario.
 *
 * <p>Deliberadamente no incluye la organización: la pertenencia de una cuenta es el límite de tenant, llega por el
 * path del {@code POST} y el {@code PUT} no la recibe. Tampoco incluye {@code authUserId}, que lo aporta el
 * servicio: aceptarlo del cliente permitiría a una organización reclamar la identidad de otra persona. Ni
 * {@code activo} ni {@code createdAt}, porque la baja y la reactivación son operaciones propias y la fecha de
 * alta la asigna el sistema.</p>
 *
 * <p><strong>El rol es un {@link RolUsuario}</strong>, espejo del CHECK de la base: un rol fuera del conjunto
 * cerrado no se puede deserializar y la petición responde 400 en el borde, en lugar de morir en el CHECK como un
 * 500. <strong>{@code medicoId} no lleva {@code @NotNull} a propósito:</strong> solo es obligatorio cuando el rol
 * es {@code MEDICO}, y una anotación de campo no puede expresar una obligación condicionada al valor de otro
 * campo; esa comprobación vive en el servicio, y la pertenencia del médico a la organización la impone además la
 * clave foránea compuesta de la base (V3).</p>
 *
 * <p><strong>El nombre es obligatorio y el teléfono opcional.</strong> El alta pedía solo correo y rol, como si la
 * cuenta fuera un identificador y no una persona que trabaja ahí: la lista del personal mostraba únicamente el
 * correo. Los dos campos se persisten en las columnas que la V10 ya creó —nulables— y viajan en el mismo DTO para
 * que la edición los corrija. El nombre sigue la regla de las <strong>personas</strong>
 * ({@link PatronesDeFormato#TEXTO_SIN_DIGITOS}) y el teléfono usa {@link PatronesDeFormato#TELEFONO}, el mismo que
 * el de médico y paciente (ADR-023).</p>
 *
 * <p><strong>Editar una cuenta anterior obliga a completarle el nombre:</strong> las cuentas creadas antes de esta
 * entrega tienen {@code nombre} nulo y la lista las muestra por correo, sin inventar uno a partir de la dirección;
 * como el campo es obligatorio también en la edición, guardar una de esas cuentas exige escribirlo. Es la misma
 * consecuencia asumida que el paciente con CURP duplicada. El teléfono sí puede quedar nulo.</p>
 *
 * <p><strong>{@code email} lleva una comprobación estructural de forma, y el correo del paciente no:</strong> aquí
 * el correo es el <em>identificador de inicio de sesión</em> y una cuenta creada con {@code juan@} nace sin que
 * nadie pueda entrar con ella, mientras que {@code paciente.email} es un contacto opcional. Se valida la forma, no
 * la existencia: eso corresponde al servicio de identidad. Por eso no se usa {@code @Email}, cuya definición cambia
 * entre versiones de Hibernate Validator. El patrón acepta mayúsculas a propósito, porque la normalización ocurre
 * <em>después</em> de validar, y el constructor compacto recorta los espacios de los extremos antes, con
 * {@link Usuario#recortarEmail(String)} —la misma función que la entidad usa al guardar y el servicio al buscar—.
 * </p>
 *
 * @param email    correo de la cuenta (obligatorio, 1..180 caracteres, con forma
 *                 {@code algo@dominio.mx}); se recortan los espacios de los extremos y se guarda
 *                 normalizado a minúsculas
 * @param rol      rol de la cuenta (obligatorio, uno de {@link RolUsuario})
 * @param medicoId médico asociado (opcional; obligatorio cuando el rol es {@code MEDICO})
 * @param nombre   nombre de la persona (obligatorio, 1..120 caracteres, sin dígitos); editar una
 *                 cuenta anterior a la V10 exige enviarlo, y sin él la petición responde 400
 * @param telefono teléfono de contacto (opcional; 7..20 caracteres, dígitos, {@code +} inicial
 *                 opcional, espacios, guiones y paréntesis)
 */
public record UsuarioRequest(

        @Schema(description = "Correo de la cuenta (obligatorio, 1 a 180 caracteres, con forma "
                + "algo@dominio.mx; los espacios de los extremos se recortan). Se guarda "
                + "normalizado a minúsculas y es único dentro de la organización. Es el "
                + "identificador de inicio de sesión: se valida su forma, no su existencia.",
                example = "laura.mendez@example.com")
        @NotBlank
        @Size(min = 1, max = 180)
        // Estructural, no la RFC completa. La existencia la comprueba el servicio de identidad.
        @Pattern(regexp = PatronesDeFormato.CORREO_CUENTA)
        String email,

        @Schema(description = "Rol de la cuenta. Solo el conjunto cerrado del esquema.",
                example = "MEDICO",
                allowableValues = {"ADMIN", "MEDICO", "PACIENTE", "RECEPCIONISTA"})
        @NotNull
        RolUsuario rol,

        @Schema(description = "Médico asociado a la cuenta; obligatorio si el rol es MEDICO, "
                + "opcional para los demás roles (por ejemplo, una cuenta ADMIN que además atiende).",
                example = "5b2e9c1a-7d34-4f80-9a2b-6c1d9e0f3a41")
        UUID medicoId,

        @Schema(description = "Nombre completo de la persona (obligatorio, 1 a 120 caracteres: letras, "
                + "espacios, punto, guion y apóstrofo; sin dígitos).",
                example = "Administración")
        @NotBlank
        @Size(min = 1, max = 120)
        // Letras, espacios, punto, guion y apóstrofo, sin dígitos. El blanco lo rechaza @NotBlank.
        @Pattern(regexp = PatronesDeFormato.TEXTO_SIN_DIGITOS)
        String nombre,

        @Schema(description = "Teléfono de contacto de la persona; null o vacío si no se registró. "
                + "De 7 a 20 caracteres: dígitos, un + inicial opcional, espacios, guiones y paréntesis.",
                example = "+52 55 5555 9876")
        // De 7 a 20 caracteres contando el +: el largo lo acota el patrón compartido. Acepta la
        // cadena vacía porque el teléfono es opcional.
        @Pattern(regexp = PatronesDeFormato.TELEFONO)
        String telefono) {

    /**
     * Recorta los espacios de los extremos del correo <strong>antes</strong> de que Bean Validation aplique
     * {@link PatronesDeFormato#CORREO_CUENTA}.
     *
     * <p>Los registros se validan sobre el objeto ya construido, así que un constructor compacto es el único punto
     * que corre antes del patrón sin duplicar la regla. La función es la de la entidad —
     * {@link Usuario#recortarEmail(String)}— para que el recorte del borde, el del guardado y el de la búsqueda de
     * duplicados sean el mismo.</p>
     */
    public UsuarioRequest {
        email = Usuario.recortarEmail(email);
    }
}
