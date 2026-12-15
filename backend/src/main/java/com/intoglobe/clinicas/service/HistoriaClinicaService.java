package com.intoglobe.clinicas.service;

import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.intoglobe.clinicas.dto.request.HistoriaClinicaRequest;
import com.intoglobe.clinicas.dto.response.HistoriaClinicaResponse;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.integracion.audit.AccionAuditada;
import com.intoglobe.clinicas.integracion.audit.ActorDeLaPeticion;
import com.intoglobe.clinicas.integracion.audit.EmisorDeAuditoria;
import com.intoglobe.clinicas.integracion.audit.ObjetoAuditado;
import com.intoglobe.clinicas.integracion.audit.RecursoAuditado;
import com.intoglobe.clinicas.mapper.HistoriaClinicaMapper;
import com.intoglobe.clinicas.model.HistoriaClinica;
import com.intoglobe.clinicas.model.Paciente;
import com.intoglobe.clinicas.model.Usuario;
import com.intoglobe.clinicas.repository.HistoriaClinicaRepository;
import com.intoglobe.clinicas.repository.PacienteRepository;
import com.intoglobe.clinicas.repository.UsuarioRepository;
import com.intoglobe.clinicas.security.AuthenticatedUser;

/**
 * Lectura y escritura de los antecedentes de un paciente: heredofamiliares, personales patológicos y
 * personales no patológicos.
 *
 * <p><strong>El mismo criterio que el expediente</strong> ({@link NotaConsultaService}): solo
 * {@code MEDICO} escribe y solo {@code MEDICO} lee —confidencialidad clínica, NOM-004—, sin límite por
 * autor dentro de la organización. El acotamiento por tenant viaja en el {@code WHERE} a través del
 * paciente, con {@code 404} para uno de otra organización, el mismo que uno inexistente.</p>
 *
 * <p><strong>Alta perezosa.</strong> La fila no nace con el paciente: nace en la primera edición que
 * haga un médico. Leerla antes de esa primera edición no es un {@code 404} —el paciente existe—, sino una
 * respuesta con los tres antecedentes en {@code null} ({@link HistoriaClinicaMapper#vacia}).</p>
 */
@Service
public class HistoriaClinicaService {

    /** Único rol que lee y escribe los antecedentes: el mismo criterio que el expediente. */
    private static final String ROL_MEDICO = "MEDICO";

    private static final String MENSAJE_SOLO_EL_MEDICO_ESCRIBE =
            "Solo el médico escribe los antecedentes del paciente";

    private static final String MENSAJE_CUENTA_SIN_PROVISIONAR =
            "La cuenta del token no está provisionada en esta organización";

    private final HistoriaClinicaRepository historiaClinicaRepository;
    private final PacienteRepository pacienteRepository;
    private final UsuarioRepository usuarioRepository;
    private final EmisorDeAuditoria emisor;

    public HistoriaClinicaService(HistoriaClinicaRepository historiaClinicaRepository,
            PacienteRepository pacienteRepository, UsuarioRepository usuarioRepository,
            EmisorDeAuditoria emisor) {
        this.historiaClinicaRepository = historiaClinicaRepository;
        this.pacienteRepository = pacienteRepository;
        this.usuarioRepository = usuarioRepository;
        this.emisor = emisor;
    }

    /** Un paciente de otra organización y uno inexistente producen el mismo 404. */
    @Transactional(readOnly = true)
    public HistoriaClinicaResponse buscarPorPaciente(UUID pacienteId, AuthenticatedUser actor) {
        var paciente = pacienteDelTenant(pacienteId, actor.tenantId());
        var respuesta = historiaClinicaRepository
                .buscarPorPacienteYOrganizacion(paciente.getId(), actor.tenantId())
                .map(HistoriaClinicaMapper::aResponse)
                .orElseGet(() -> HistoriaClinicaMapper.vacia(paciente.getId()));
        auditar(actor, AccionAuditada.CONSULTA_DE_HISTORIA_CLINICA,
                new ObjetoAuditado.RegistroUnico(paciente.getId()));
        return respuesta;
    }

    /**
     * Crea la fila en la primera edición y la reescribe en las siguientes: las dos son la misma
     * operación de negocio, y separarlas solo movería la decisión de "¿existe ya?" del repositorio al
     * servicio sin cambiar el resultado.
     */
    @Transactional
    public HistoriaClinicaResponse actualizar(UUID pacienteId, AuthenticatedUser actor,
            HistoriaClinicaRequest request) {
        exigirQueElRolEscriba(actor);
        var paciente = pacienteDelTenant(pacienteId, actor.tenantId());
        var autor = cuentaDelActor(actor);
        var historia = historiaClinicaRepository
                .buscarPorPacienteYOrganizacion(paciente.getId(), actor.tenantId())
                .orElseGet(() -> new HistoriaClinica(paciente, autor));
        historia.actualizarAntecedentes(autor, request.antecedentesHeredofamiliares(),
                request.antecedentesPersonalesPatologicos(),
                request.antecedentesPersonalesNoPatologicos());
        var guardada = historiaClinicaRepository.save(historia);
        auditar(actor, AccionAuditada.EDICION_DE_HISTORIA_CLINICA,
                new ObjetoAuditado.RegistroUnico(paciente.getId()));
        return HistoriaClinicaMapper.aResponse(guardada);
    }

    private void auditar(AuthenticatedUser actor, AccionAuditada accion, ObjetoAuditado objeto) {
        emisor.emitir(new ActorDeLaPeticion(actor.id(), actor.tenantId()), accion,
                RecursoAuditado.HISTORIA_CLINICA, objeto);
    }

    private static void exigirQueElRolEscriba(AuthenticatedUser actor) {
        if (!ROL_MEDICO.equals(actor.role())) {
            throw new AccessDeniedException(MENSAJE_SOLO_EL_MEDICO_ESCRIBE);
        }
    }

    private Paciente pacienteDelTenant(UUID pacienteId, UUID tenantId) {
        return pacienteRepository.buscarPorIdYOrganizacion(pacienteId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Paciente", pacienteId));
    }

    private Usuario cuentaDelActor(AuthenticatedUser actor) {
        return usuarioRepository.buscarPorAuthUserIdYOrganizacion(actor.id(), actor.tenantId())
                .orElseThrow(() -> new AccessDeniedException(MENSAJE_CUENTA_SIN_PROVISIONAR));
    }
}
