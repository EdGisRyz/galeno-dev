package com.intoglobe.clinicas.integracion.auth;

import java.util.UUID;

/**
 * Implementación local del alta de cuentas: un {@link UUID} generado en el proceso.
 *
 * <p><strong>Es un sustituto, no un {@code sub}.</strong> Aquí no hay servicio de identidad y la
 * columna exige un valor no nulo y único por organización. En desarrollo funciona porque el emisor
 * local —{@code tools/dev-auth}, que no es el AuthService del producto— consulta <em>esta misma
 * tabla</em> y firma tokens para cualquier fila de {@code usuario}; contra la plataforma el
 * identificador lo emitirá Auth.</p>
 *
 * <p><strong>No es una verificación de nada:</strong> ni correo, ni credenciales, ni contraseñas,
 * porque el backend solo valida tokens (ADR-008). Por eso el modo se llama {@code local} y no
 * {@code dev} —genera una identidad local en vez de simular el alta de la plataforma—, y por eso es
 * el modo por omisión: no depende de la red ni de credenciales.</p>
 */
public final class RegistroLocalDeCuentas implements RegistroDeCuentasDeIdentidad {

    /**
     * Devuelve un identificador nuevo para la cuenta.
     *
     * @param alta datos de la cuenta; se ignoran a propósito, porque en local no hay a quién
     *             enviarlos
     * @return un UUID v4 nuevo, nunca nulo
     */
    @Override
    public UUID registrar(AltaDeCuenta alta) {
        return UUID.randomUUID();
    }
}
