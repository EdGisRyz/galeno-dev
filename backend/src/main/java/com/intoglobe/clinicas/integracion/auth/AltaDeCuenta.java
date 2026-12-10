package com.intoglobe.clinicas.integracion.auth;

import java.util.UUID;

import com.intoglobe.clinicas.model.RolUsuario;

/**
 * Lo que una cuenta necesita para darse de alta en el servicio de identidad.
 *
 * <p><strong>No es el cuerpo de ninguna petición HTTP.</strong> Qué endpoint, cabeceras y campos
 * espera el AuthService todavía no está documentado ({@code docs/limitacion-alta-de-cuentas-auth.md}),
 * así que este registro no imita un contrato que no existe: la implementación de plataforma hará la
 * traducción cuando llegue, sin tocar a quien llama.</p>
 *
 * <p><strong>La organización viaja de dos formas porque el claim {@code tenantId} admite dos</strong>
 * —UUID canónico o slug, la ambigüedad que resuelve {@code JwtAuthenticationFilter.tenantDe}—:
 * enviar solo una obligaría a cambiar este registro el día que el contrato llegue.</p>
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
