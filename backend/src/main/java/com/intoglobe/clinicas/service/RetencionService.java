package com.intoglobe.clinicas.service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.intoglobe.clinicas.dto.response.CandidatoAPurgaResponse;
import com.intoglobe.clinicas.integracion.audit.AccionAuditada;
import com.intoglobe.clinicas.integracion.audit.ActorDeLaPeticion;
import com.intoglobe.clinicas.integracion.audit.EmisorDeAuditoria;
import com.intoglobe.clinicas.integracion.audit.ObjetoAuditado;
import com.intoglobe.clinicas.integracion.audit.RecursoAuditado;
import com.intoglobe.clinicas.repository.NotaConsultaRepository;
import com.intoglobe.clinicas.security.AuthenticatedUser;

/**
 * Identifica qué expedientes ya pasaron el piso de retención de cinco años (R18), para que una
 * persona decida qué hacer con cada uno fuera de este sistema.
 *
 * <p><strong>No hay verbo de borrado, a propósito.</strong> NOM-004-SSA3-2012 fija un
 * <em>mínimo</em> de conservación desde el último acto médico, no un máximo ni una obligación de
 * destruir: automatizar un {@code DELETE} no cumple ningún mandato de la norma y sí agrega un riesgo
 * sancionable si el cálculo de un solo expediente fuera incorrecto. Esta clase solo reporta.</p>
 *
 * <p><strong>Por expediente completo, no por nota</strong>: el plazo se cuenta sobre el máximo de
 * {@code created_at}/{@code cerrada_en} de todas las notas del paciente
 * ({@link NotaConsultaRepository#listarPacientesConExpedienteVencido}). Un paciente con una sola nota
 * reciente no aparece, aunque el resto de su historial sea viejo.</p>
 *
 * <p><strong>Solo ADMIN</strong>: a diferencia del resto del expediente —que es exclusivo de
 * MEDICO—, decidir qué hacer con un expediente vencido es una operación administrativa, no clínica.</p>
 */
@Service
public class RetencionService {

    private static final String ROL_ADMIN = "ADMIN";

    private static final String MENSAJE_SOLO_EL_ADMIN =
            "Solo ADMIN consulta los expedientes que ya pasaron el piso de retención";

    /** R18: cinco años desde la última actividad del expediente. */
    private static final int AÑOS_DE_RETENCION = 5;

    private final NotaConsultaRepository notaConsultaRepository;
    private final EmisorDeAuditoria emisor;

    public RetencionService(NotaConsultaRepository notaConsultaRepository, EmisorDeAuditoria emisor) {
        this.notaConsultaRepository = notaConsultaRepository;
        this.emisor = emisor;
    }

    @Transactional(readOnly = true)
    public List<CandidatoAPurgaResponse> candidatosAPurga(AuthenticatedUser actor) {
        if (!ROL_ADMIN.equals(actor.role())) {
            throw new AccessDeniedException(MENSAJE_SOLO_EL_ADMIN);
        }
        var limite = OffsetDateTime.now().minusYears(AÑOS_DE_RETENCION);
        var candidatos = notaConsultaRepository
                .listarPacientesConExpedienteVencido(actor.tenantId(), limite).stream()
                .map(fila -> new CandidatoAPurgaResponse(UUID.fromString(fila.getPacienteId()),
                        fila.getNombrePaciente(), fila.getUltimaActividad()))
                .toList();
        emisor.emitir(new ActorDeLaPeticion(actor.id(), actor.tenantId()),
                AccionAuditada.LISTADO_DE_CANDIDATOS_A_PURGA, RecursoAuditado.RETENCION,
                new ObjetoAuditado.ConjuntoDeRegistros(candidatos.size()));
        return candidatos;
    }
}
