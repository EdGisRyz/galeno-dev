package com.intoglobe.clinicas.security;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.intoglobe.clinicas.exception.AgendaDeOtroMedicoException;
import com.intoglobe.clinicas.repository.UsuarioRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Pruebas de {@link MedicoDelActor}: la precedencia con la que se resuelve de qué médico es el actor.
 *
 * <p>Son tres ramas y una promesa de coste. El claim {@code medicoId} del token manda y no toca la base
 * —lo que el emisor afirma ya basta—, el vínculo {@code usuario.medico_id} cubre al emisor que todavía no
 * emite el claim y se busca acotado a la organización del token, y sin ninguna de las dos fuentes la cuenta
 * no tiene agenda propia: la excepción lleva el motivo que dice qué hacer, no un 403 genérico. Ese tercer
 * caso es lo que impide que «sin médico» signifique «cualquier médico».</p>
 *
 * <p>El repositorio de cuentas se simula con Mockito y no se levanta contexto de Spring: el componente es
 * una función de dos fuentes, y la consulta que usa —el vínculo por {@code sub} y organización— ya tiene sus
 * propias pruebas en {@code UsuarioRepositoryTest}.</p>
 */
@ExtendWith(MockitoExtension.class)
class MedicoDelActorTest {

    private static final String ROL_MEDICO = "MEDICO";
    private static final String CORREO = "ana.torres@clinicasanrafael.test";

    @Mock
    private UsuarioRepository usuarioRepository;

    private MedicoDelActor medicoDelActor;

    @BeforeEach
    void construirElComponente() {
        medicoDelActor = new MedicoDelActor(usuarioRepository);
    }

    @Test
    @DisplayName("el claim medicoId del token manda y no consulta el vínculo en la base")
    void de_shouldReturnTheClaimWithoutReadingTheDataBase() {
        var tenantId = UUID.randomUUID();
        var medicoDelClaim = UUID.randomUUID();

        var medico = medicoDelActor.de(actorDe(tenantId, medicoDelClaim));

        assertThat(medico).isEqualTo(medicoDelClaim);
        verifyNoInteractions(usuarioRepository);
    }

    @Test
    @DisplayName("sin claim cae al vínculo usuario.medico_id acotado a la organización del token")
    void de_shouldFallBackToTheLinkOfTheAccount_whenTheTokenHasNoClaim() {
        var tenantId = UUID.randomUUID();
        var usuarioId = UUID.randomUUID();
        var medicoVinculado = UUID.randomUUID();
        when(usuarioRepository.buscarMedicoIdDeLaCuentaAutenticada(usuarioId, tenantId))
                .thenReturn(Optional.of(medicoVinculado));

        var medico = medicoDelActor.de(new AuthenticatedUser(usuarioId, CORREO, ROL_MEDICO, tenantId, null));

        assertThat(medico)
                .as("el emisor de staging no confirma que emita el claim: el vínculo es la segunda fuente")
                .isEqualTo(medicoVinculado);
        verify(usuarioRepository).buscarMedicoIdDeLaCuentaAutenticada(usuarioId, tenantId);
    }

    @Test
    @DisplayName("sin claim ni vínculo lanza el motivo de negocio, no un 403 genérico")
    void de_shouldThrowPorFaltaDeVinculo_whenThereIsNeitherClaimNorLink() {
        var tenantId = UUID.randomUUID();
        var usuarioId = UUID.randomUUID();
        when(usuarioRepository.buscarMedicoIdDeLaCuentaAutenticada(usuarioId, tenantId))
                .thenReturn(Optional.empty());
        var actor = new AuthenticatedUser(usuarioId, CORREO, ROL_MEDICO, tenantId, null);

        assertThatThrownBy(() -> medicoDelActor.de(actor))
                .as("sin médico no significa cualquier médico: la cuenta no tiene agenda propia")
                .isInstanceOf(AgendaDeOtroMedicoException.class)
                .hasMessageContaining("vinculada");
    }

    /**
     * Actor del tenant indicado, con o sin claim {@code medicoId}.
     *
     * @param tenantId organización del token
     * @param medicoId claim {@code medicoId}; {@code null} simula el token que no lo trae
     * @return el principal que deja el filtro JWT
     */
    private static AuthenticatedUser actorDe(UUID tenantId, UUID medicoId) {
        return new AuthenticatedUser(UUID.randomUUID(), CORREO, ROL_MEDICO, tenantId, medicoId);
    }
}
