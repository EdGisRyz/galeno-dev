package com.intoglobe.clinicas.security;

import java.util.UUID;

import org.springframework.stereotype.Component;

import com.intoglobe.clinicas.exception.AgendaDeOtroMedicoException;
import com.intoglobe.clinicas.repository.UsuarioRepository;

/**
 * Resuelve de qué médico es el actor autenticado, con una sola precedencia para todos los módulos.
 *
 * <p>Manda el claim {@code medicoId} del token, que es lo que el emisor afirma y no cuesta una lectura;
 * si no viene, el vínculo {@code usuario.medico_id} acotado a la organización, porque el emisor de staging
 * no confirma todavía que emita el claim y el dato es de la clínica, no del token. Sin ninguna de las dos
 * fuentes la cuenta no tiene agenda propia y el rechazo es de negocio: 403 con el motivo que dice qué hacer.</p>
 */
@Component
public class MedicoDelActor {

    private final UsuarioRepository usuarioRepository;

    public MedicoDelActor(UsuarioRepository usuarioRepository) {
        this.usuarioRepository = usuarioRepository;
    }

    /**
     * Devuelve el médico del actor: el claim del token si viene y, si no, el vínculo de la cuenta.
     *
     * @param actor usuario autenticado de la petición: identidad, organización y claim {@code medicoId}
     * @return el identificador del médico al que pertenece la cuenta
     * @throws AgendaDeOtroMedicoException si la cuenta no está vinculada a ningún médico de la organización
     */
    public UUID de(AuthenticatedUser actor) {
        if (actor.medicoId() != null) {
            return actor.medicoId();
        }
        return usuarioRepository.buscarMedicoIdDeLaCuentaAutenticada(actor.id(), actor.tenantId())
                .orElseThrow(AgendaDeOtroMedicoException::porFaltaDeVinculo);
    }
}
