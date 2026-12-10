package com.intoglobe.clinicas.integracion.auth;

import java.util.UUID;

import com.intoglobe.clinicas.model.RolUsuario;

/**
 * Lo que una cuenta necesita para darse de alta en el servicio de identidad.
 *
 * <p><strong>No es el cuerpo de ninguna petición HTTP.</strong> Es lo que el backend sabe de una
 * cuenta nueva y lo que un alta de identidad necesita: el correo y el nombre de la persona, el rol
 * con el que va a trabajar y la organización a la que pertenece. Qué endpoint, qué cabeceras y qué
 * campos exactos espera el AuthService de InToGlobe <em>todavía no está documentado</em> (ver
 * {@code docs/limitacion-alta-de-cuentas-auth.md}), así que este registro no imita un contrato que
 * no existe: la implementación que hable con la plataforma decidirá la traducción cuando el
 * contrato llegue, sin tocar a quien llama.</p>
 *
 * <p><strong>La organización viaja de dos formas porque el claim {@code tenantId} admite dos.</strong>
 * El filtro de autenticación acepta un UUID canónico o el slug de la organización —la misma
 * ambigüedad que resuelve {@code JwtAuthenticationFilter.tenantDe}—, así que el alta lleva ambas y la
 * implementación de plataforma enviará la que el contrato pida. Pasar solo una obligaría a cambiar
 * este registro el día que el contrato llegue, que es exactamente lo que el puerto evita.</p>
 *
 * @param correo             correo de la cuenta, tal como llegó del formulario
 * @param nombre             nombre de la persona que usará la cuenta
 * @param rol                rol con el que trabajará dentro de la organización
 * @param organizacionId     identificador de la organización dueña de la cuenta
 * @param organizacionSlug   slug de esa organización: la otra forma del claim {@code tenantId}
 */
public record AltaDeCuenta(String correo, String nombre, RolUsuario rol, UUID organizacionId,
        String organizacionSlug) {
}
