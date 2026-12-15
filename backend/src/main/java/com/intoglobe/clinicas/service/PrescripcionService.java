package com.intoglobe.clinicas.service;

import java.util.List;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.intoglobe.clinicas.dto.request.PrescripcionRequest;
import com.intoglobe.clinicas.dto.response.PrescripcionResponse;
import com.intoglobe.clinicas.exception.NotaDeOtroMedicoException;
import com.intoglobe.clinicas.exception.PrescripcionSobreNotaNoEditableException;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.integracion.audit.AccionAuditada;
import com.intoglobe.clinicas.integracion.audit.ActorDeLaPeticion;
import com.intoglobe.clinicas.integracion.audit.EmisorDeAuditoria;
import com.intoglobe.clinicas.integracion.audit.ObjetoAuditado;
import com.intoglobe.clinicas.integracion.audit.RecursoAuditado;
import com.intoglobe.clinicas.mapper.PrescripcionMapper;
import com.intoglobe.clinicas.model.Cita;
import com.intoglobe.clinicas.model.NotaConsulta;
import com.intoglobe.clinicas.model.Prescripcion;
import com.intoglobe.clinicas.repository.NotaConsultaRepository;
import com.intoglobe.clinicas.repository.PrescripcionRepository;
import com.intoglobe.clinicas.security.AuthenticatedUser;
import com.intoglobe.clinicas.security.MedicoDelActor;

/**
 * Lectura y escritura de la receta estructurada: alta de un medicamento, lectura de los de una nota, y
 * suspensión o reactivación de uno ya registrado.
 *
 * <p><strong>El alta documenta la consulta en curso</strong>, igual que {@link NotaConsultaService}: solo
 * sobre una nota <em>original</em> y todavía en <em>borrador</em>, y solo el médico de la cita de esa
 * nota —comprobado contra {@link MedicoDelActor}, con {@code 403} si es la cita de un colega—. Una nota
 * cerrada ya es registro clínico y una corrección no recibe receta propia: las dos responden {@code 409}
 * con {@link PrescripcionSobreNotaNoEditableException}.</p>
 *
 * <p><strong>La lectura y el cambio de estado no se limitan por autor</strong>, el mismo criterio que
 * {@link com.intoglobe.clinicas.service.HistoriaClinicaService}: el expediente pertenece al paciente, así
 * que cualquier médico de la organización puede leer la receta de una nota o suspender/reactivar un
 * medicamento, aunque no haya firmado la nota que lo originó.</p>
 *
 * <p><strong>Auditoría (ADR-014).</strong> El alta, el listado y el cambio de estado dejan un evento con el
 * actor del token; ninguno lleva el medicamento ni la dosis, y suspender o reactivar un medicamento que ya
 * estaba en ese estado no emite otra vez, igual que {@code NotaConsulta.cerrar}.</p>
 */
@Service
public class PrescripcionService {

    private static final String ROL_MEDICO = "MEDICO";

    private static final String MENSAJE_SOLO_EL_MEDICO_ESCRIBE =
            "Solo el médico de la cita escribe la receta del expediente";

    private final PrescripcionRepository prescripcionRepository;
    private final NotaConsultaRepository notaConsultaRepository;
    private final MedicoDelActor medicoDelActor;
    private final EmisorDeAuditoria emisor;

    public PrescripcionService(PrescripcionRepository prescripcionRepository,
            NotaConsultaRepository notaConsultaRepository, MedicoDelActor medicoDelActor,
            EmisorDeAuditoria emisor) {
        this.prescripcionRepository = prescripcionRepository;
        this.notaConsultaRepository = notaConsultaRepository;
        this.medicoDelActor = medicoDelActor;
        this.emisor = emisor;
    }

    /**
     * Agrega un medicamento a la receta de la nota: exige que sea una original en borrador y que la
     * cita de esa nota pertenezca al médico actor.
     */
    @Transactional
    public PrescripcionResponse crear(UUID notaId, AuthenticatedUser actor,
            PrescripcionRequest request) {
        exigirQueElRolEscriba(actor);
        var nota = notaDelTenant(notaId, actor.tenantId());
        exigirNotaOriginalEnBorrador(nota);
        exigirPropiedadDeLaCita(actor, nota.getCita());
        var guardada = prescripcionRepository.save(PrescripcionMapper.aEntidad(nota, request));
        auditar(actor, AccionAuditada.ALTA_DE_PRESCRIPCION,
                new ObjetoAuditado.RegistroUnico(guardada.getId()));
        return PrescripcionMapper.aResponse(guardada);
    }

    /** Sin límite por autor: la receta pertenece al expediente del paciente, no al médico que la escribió. */
    @Transactional(readOnly = true)
    public List<PrescripcionResponse> listarPorNota(UUID notaId, AuthenticatedUser actor) {
        var nota = notaDelTenant(notaId, actor.tenantId());
        var prescripciones = prescripcionRepository.listarPorNota(nota.getId(), actor.tenantId())
                .stream()
                .map(PrescripcionMapper::aResponse)
                .toList();
        auditar(actor, AccionAuditada.LISTADO_DE_PRESCRIPCIONES_DE_NOTA,
                new ObjetoAuditado.RegistroUnico(nota.getId()));
        return prescripciones;
    }

    /** Idempotente, sin cuerpo: suspender uno ya suspendido no mueve nada y no vuelve a auditar. */
    @Transactional
    public void suspender(UUID id, AuthenticatedUser actor) {
        exigirQueElRolEscriba(actor);
        var prescripcion = prescripcionDelTenant(id, actor.tenantId());
        var yaEstabaSuspendida = !prescripcion.isActivo();
        prescripcion.suspender();
        var guardada = prescripcionRepository.save(prescripcion);
        if (!yaEstabaSuspendida) {
            auditar(actor, AccionAuditada.CAMBIO_DE_ESTADO_DE_PRESCRIPCION,
                    new ObjetoAuditado.RegistroUnico(guardada.getId()));
        }
    }

    /** Idempotente, sin cuerpo: reactivar uno ya activo no mueve nada y no vuelve a auditar. */
    @Transactional
    public void reactivar(UUID id, AuthenticatedUser actor) {
        exigirQueElRolEscriba(actor);
        var prescripcion = prescripcionDelTenant(id, actor.tenantId());
        var yaEstabaActiva = prescripcion.isActivo();
        prescripcion.reactivar();
        var guardada = prescripcionRepository.save(prescripcion);
        if (!yaEstabaActiva) {
            auditar(actor, AccionAuditada.CAMBIO_DE_ESTADO_DE_PRESCRIPCION,
                    new ObjetoAuditado.RegistroUnico(guardada.getId()));
        }
    }

    private void auditar(AuthenticatedUser actor, AccionAuditada accion, ObjetoAuditado objeto) {
        emisor.emitir(new ActorDeLaPeticion(actor.id(), actor.tenantId()), accion,
                RecursoAuditado.PRESCRIPCION, objeto);
    }

    private static void exigirQueElRolEscriba(AuthenticatedUser actor) {
        if (!ROL_MEDICO.equals(actor.role())) {
            throw new AccessDeniedException(MENSAJE_SOLO_EL_MEDICO_ESCRIBE);
        }
    }

    /** Solo una original en borrador recibe receta: cerrada ya es registro, y una corrección no tiene la suya. */
    private static void exigirNotaOriginalEnBorrador(NotaConsulta nota) {
        if (nota.getCorreccionDe() != null) {
            throw PrescripcionSobreNotaNoEditableException.porSerCorreccion();
        }
        if (nota.getCerradaEn() != null) {
            throw PrescripcionSobreNotaNoEditableException.porNotaCerrada();
        }
    }

    /** La nota del expediente de otro médico de la misma organización es un 403, no un 404. */
    private void exigirPropiedadDeLaCita(AuthenticatedUser actor, Cita cita) {
        if (!medicoDelActor.de(actor).equals(cita.getMedico().getId())) {
            throw NotaDeOtroMedicoException.porCitaDeOtroMedico();
        }
    }

    private NotaConsulta notaDelTenant(UUID notaId, UUID tenantId) {
        return notaConsultaRepository.buscarPorIdYOrganizacion(notaId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("NotaConsulta", notaId));
    }

    private Prescripcion prescripcionDelTenant(UUID id, UUID tenantId) {
        return prescripcionRepository.buscarPorIdYOrganizacion(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Prescripcion", id));
    }
}
