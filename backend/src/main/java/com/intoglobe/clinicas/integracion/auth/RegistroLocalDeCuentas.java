package com.intoglobe.clinicas.integracion.auth;

import java.util.UUID;

/**
 * Implementación local del alta de cuentas: un {@link UUID} generado en el proceso.
 *
 * <p><strong>Es un sustituto, no un {@code sub}.</strong> Aquí no hay servicio de identidad: el
 * backend inventa el identificador para poder escribir {@code usuario.auth_user_id}, que la columna
 * exige no nula y único por organización. En desarrollo eso funciona porque el emisor local
 * —{@code tools/dev-auth}, que no es el AuthService del producto— consulta <em>esta misma tabla</em>
 * y firma tokens para cualquier fila de {@code usuario}, sin comprobar que el sujeto exista en
 * ninguna otra parte. El día que el backend hable con la plataforma, el identificador será el que
 * Auth emita y este valor dejará de ser un sustituto.</p>
 *
 * <p><strong>No es una verificación de nada.</strong> No comprueba el correo, no comprueba
 * credenciales, no crea cuentas fuera de esta base y no guarda contraseñas: el backend solo valida
 * tokens (R8.2). Por eso el modo se llama {@code local} y no {@code dev}: lo que hace es generar una
 * identidad local, no simular el alta de la plataforma.</p>
 *
 * <p>Es el modo por omisión: un arranque sin {@code auth.integracion.modo} configurado —el de
 * desarrollo y el de toda la suite de pruebas— usa esta implementación, que no depende de la red ni
 * de credenciales.</p>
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
