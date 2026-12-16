import { useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Alert, Button, Card, CardContent } from '@/components/ui';
import type { Cita, EstadoCita } from '@/features/citas/citas.types';
import { useAuthStore } from '@/store/auth.store';
import { RefreshCw } from 'lucide-react';
import { PacienteForm } from '@/features/pacientes/PacienteForm';
import { pacientesService } from '@/features/pacientes/pacientes.service';
import type { Paciente } from '@/features/pacientes/pacientes.types';
import { AgendaSidebar } from './AgendaSidebar';
import { AgendaCalendario } from './AgendaCalendario';
import { AgendaMetricas } from './AgendaMetricas';
import { AgendaFiltros } from './AgendaFiltros';
import { NuevaCitaModal } from './NuevaCitaModal';
import { DetalleCitaModal } from './DetalleCitaModal';
import { ReprogramarCitaModal } from './ReprogramarCitaModal';
import { AusenciaModal } from './AusenciaModal';
import { useCitasDeLaAgenda, useDirectorioDeLaAgenda } from './useCitasAgenda';
import { colorDeMotivo, MOTIVOS_INICIALES, type MotivoCita } from './motivosCita';
import { eventosDeAusencias } from './disponibilidadMedico';
import { buscarAusenciaPorId, type AusenciaMedico } from '@/features/medicos/ausenciasMedico';
import { canceladaPorDelRol, permisosDeCita } from './permisosDeCita';
import { resolverNombresDeCita, SIN_PACIENTE } from './nombresDeCita';
import { fechaLocal } from '@/lib/fechaLocal';
import type { EventInput } from '@fullcalendar/core';

const PREFIJO_EVENTO_AUSENCIA = 'ausencia-';

/** Rango inicial: el día que el calendario muestra al abrir (`timeGridDay`), en ISO. */
function rangoDelDia(ahora: Date): { desde: string; hasta: string } {
  const inicio = new Date(ahora.getFullYear(), ahora.getMonth(), ahora.getDate());
  const fin = new Date(inicio);
  fin.setDate(fin.getDate() + 1);
  return { desde: inicio.toISOString(), hasta: fin.toISOString() };
}

export function AgendaPage() {
  const navigate = useNavigate();

  /**
   * Organización dueña del directorio: sale del claim `tenantId` de la sesión, que es la autoridad
   * del tenant, y **nunca** se rellena con un valor por defecto (plan sección 2, guardarraíl 4).
   */
  const organizacionId = useAuthStore((state) => state.user?.tenantId ?? '');
  const sesionRole = useAuthStore((state) => state.user?.role);
  const sesionMedicoId = useAuthStore((state) => state.user?.medicoId);

  // Quién puede qué lo decide el contrato del backend, no la pantalla (`permisosDeCita.ts`):
  // ADMIN y RECEPCIONISTA agendan, cancelan y reprograman; el MEDICO solo registra atención —y
  // solo sobre su agenda—; ADMIN además mantiene las ausencias desde el calendario (H18).
  const permisos = permisosDeCita(sesionRole);
  const soloLectura = !permisos.puedeAgendar && !permisos.puedeRegistrarAusencias;

  const directorio = useDirectorioDeLaAgenda(organizacionId);

  /**
   * La agenda del contrato es POR médico: un MEDICO lee la suya —el backend rechaza la de otro— y
   * los roles administrativos la de cada médico del directorio, que es lo que compone la vista de
   * toda la clínica.
   */
  const medicoIds = useMemo(() => {
    if (sesionRole === 'MEDICO') return sesionMedicoId ? [sesionMedicoId] : [];
    return directorio.doctors.map((medico) => medico.id);
  }, [sesionRole, sesionMedicoId, directorio.doctors]);

  // Nueva Cita: un MEDICO solo puede ofrecerse a sí mismo —`CitaService.exigirAgendaPropia`
  // rechaza el alta en agenda ajena—, así que el selector de "Médico" del modal ni siquiera debe
  // listar a sus colegas. El directorio trae también las bajas para nombrarlas en citas ya
  // existentes (igual que `MedicosPage.consultoriosDisponibles`), pero el alta no debe ofrecer un
  // médico que ya no atiende.
  const medicosParaAgendar = useMemo(() => {
    const activos = directorio.doctors.filter((medico) => medico.activo);
    if (sesionRole !== 'MEDICO') return activos;
    return activos.filter((medico) => medico.id === sesionMedicoId);
  }, [sesionRole, sesionMedicoId, directorio.doctors]);

  // Mismo criterio: el alta no debe ofrecer un consultorio cerrado.
  const consultoriosParaAgendar = useMemo(
    () => directorio.clinicRooms.filter((consultorio) => consultorio.activo),
    [directorio.clinicRooms],
  );

  // Tramo visible del calendario. El backend exige `desde` y `hasta`, así que la agenda se pide por
  // el rango que el calendario está mostrando y se vuelve a pedir al navegar de mes o de semana.
  const [rango, setRango] = useState(() => rangoDelDia(new Date()));
  const manejarCambioDeRango = (desde: string, hasta: string) => {
    setRango((previo) => (previo.desde === desde && previo.hasta === hasta ? previo : { desde, hasta }));
  };

  const agenda = useCitasDeLaAgenda({
    organizacionId,
    medicoIds,
    desde: rango.desde,
    hasta: rango.hasta,
  });

  const citas = agenda.citas;
  const isLoading = directorio.isLoading || agenda.isLoading;

  // El banner de la página (más abajo) queda tapado por el overlay del modal mientras uno está
  // abierto, así que el motivo de un error se repite aquí para que cada modal lo muestre donde el
  // usuario sí lo puede leer.
  const errorDeAgenda = agenda.aviso?.variante === 'error' ? agenda.aviso.mensaje : null;

  const { doctors, patients, clinicRooms } = directorio;

  // Refresco manual (botón "Actualizar"): el directorio se relee y las agendas se invalidan.
  const handleRefresh = () => {
    directorio.recargar();
    agenda.refrescar();
  };

  const [motivos, setMotivos] = useState<MotivoCita[]>(MOTIVOS_INICIALES);

  // Filtros
  const [selectedDoctorId, setSelectedDoctorId] = useState<string>('all');
  const [selectedStatus, setSelectedStatus] = useState<string>('all');
  const [searchPatient, setSearchPatient] = useState<string>('all');

  // Modal Nueva Cita: el rango sugerido viene de la celda del calendario que se clicó.
  const [rangoSugerido, setRangoSugerido] = useState<{ inicio: string; fin: string } | null>(null);
  const [formKey, setFormKey] = useState(0);

  // Modal de detalle: la cita sobre la que se dio clic en el calendario.
  const [citaSeleccionada, setCitaSeleccionada] = useState<Cita | null>(null);

  // Modal de reprogramación (H22): la cita cuyo horario se está moviendo.
  const [citaAReprogramar, setCitaAReprogramar] = useState<Cita | null>(null);

  // Modal de ausencia (H18, solo ADMIN): `null` cerrado, `existente: null` es alta, con valor es
  // edición. Las ausencias viven en un registro en memoria fuera de React (`ausenciasMedico.ts`),
  // así que este contador fuerza a recalcular los banners del calendario después de guardarlas.
  const [ausenciaModal, setAusenciaModal] = useState<{
    existente: AusenciaMedico | null;
    fechaSugerida?: string;
  } | null>(null);
  const [ausenciasVersion, setAusenciasVersion] = useState(0);

  // Ficha del paciente (ADMIN y RECEPCIONISTA, ver permisosDeCita.ts): se abre aquí mismo, sin
  // navegar a `/pacientes`, para que el botón de la cita sea un vistazo/edición rápida y no saque
  // a la persona de la agenda. ADMIN solo consulta; RECEPCIONISTA sí puede guardar cambios, porque
  // el backend ya le permite escribir la ficha (`SecurityConfig`, `puedeGestionar` en
  // `PacientesPage`).
  const [fichaPaciente, setFichaPaciente] = useState<{ paciente: Paciente; soloLectura: boolean } | null>(
    null,
  );

  // Filtrado de citas
  const filteredAppointments = useMemo(() => {
    return citas.filter((apt) => {
      const matchDoc = selectedDoctorId === 'all' || apt.medicoId === selectedDoctorId;
      const matchStatus = selectedStatus === 'all' || apt.estado === selectedStatus;
      const matchPatient = searchPatient === 'all' || apt.pacienteId === searchPatient;
      return matchDoc && matchStatus && matchPatient;
    });
  }, [citas, selectedDoctorId, selectedStatus, searchPatient]);

  const eventos = useMemo<EventInput[]>(() => {
    // La cita trae `pacienteId`; el nombre sale del directorio de pacientes ya cargado.
    const pacientesPorId = new Map(patients.map((paciente) => [paciente.id, paciente]));

    return filteredAppointments.map((apt) => {
      const inicio = new Date(apt.fechaHora);
      const fin = new Date(inicio.getTime() + apt.duracionMin * 60000);
      const nombreDelPaciente = pacientesPorId.get(apt.pacienteId)?.nombre ?? SIN_PACIENTE;
      return {
        id: apt.id,
        title: `${nombreDelPaciente}${apt.motivo ? ` · ${apt.motivo}` : ''}`,
        start: inicio.toISOString(),
        end: fin.toISOString(),
        backgroundColor: apt.estado === 'CANCELADA' ? '#94A3B8' : colorDeMotivo(apt.motivo || 'Consulta general'),
        textColor: '#ffffff',
        // El estado se ve en el calendario, no solo al abrir el detalle: las citas que ya no están
        // vivas se atenúan y las que no ocurrieron se tachan.
        classNames: claseDeEstado(apt.estado),
      };
    });
  }, [filteredAppointments, patients]);

  // Ausencias de todos los médicos, como banner en la fila "Todo el día": sin esto, nadie se
  // entera de que un médico está ausente salvo yendo a buscarlo al panel de Horarios.
  // `ausenciasVersion` no se lee dentro del callback: solo fuerza a recalcular cuando cambia el
  // registro en memoria de ausencias, que vive fuera de React y por eso no dispara esto por sí
  // mismo.
  const eventosAusencias = useMemo(
    () => eventosDeAusencias(doctors),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [doctors, ausenciasVersion],
  );

  const abrirNuevaCita = (inicio: string, fin: string) => {
    setRangoSugerido({ inicio, fin });
    setFormKey((k) => k + 1);
  };

  const handleAgregarMotivo = (nombre: string) => {
    setMotivos((prev) => [...prev, { id: `mot-${Date.now()}`, nombre }]);
  };

  // Un clic en una cita abre su detalle; un clic en el banner de una ausencia abre su edición,
  // pero solo para ADMIN —el único rol que las gestiona (H18)—, para que recepción/médico lo vean
  // como la señal informativa que es, no como un botón.
  const handleClicEvento = (eventId: string) => {
    if (eventId.startsWith(PREFIJO_EVENTO_AUSENCIA)) {
      if (!permisos.puedeRegistrarAusencias) return;
      const ausencia = buscarAusenciaPorId(eventId.slice(PREFIJO_EVENTO_AUSENCIA.length));
      if (ausencia) setAusenciaModal({ existente: ausencia });
      return;
    }
    const cita = citas.find((apt) => apt.id === eventId);
    if (cita) setCitaSeleccionada(cita);
  };

  // ADMIN sigue usando el clic en una celda vacía para registrar una ausencia (H18); el resto del
  // personal que puede agendar abre "Nueva Cita".
  const manejarSeleccionDeRango = (inicioIso: string, finIso: string) => {
    if (permisos.puedeRegistrarAusencias) {
      setAusenciaModal({ existente: null, fechaSugerida: fechaLocal(new Date(inicioIso)) });
      return;
    }
    if (permisos.puedeAgendar) abrirNuevaCita(inicioIso, finIso);
  };

  const cerrarAusenciaModal = () => setAusenciaModal(null);
  const guardarAusencia = () => {
    setAusenciasVersion((v) => v + 1);
    setAusenciaModal(null);
  };

  return (
    <div className="space-y-6">
      {/* ─────────────────────────────────────────
          CABECERA DE PÁGINA
          ───────────────────────────────────────── */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold font-heading text-[#0B1C30] tracking-tight">
            Agenda Médica y Control de Citas
          </h1>
          <p className="text-xs text-[#64748B] mt-1">Programación de consultas.</p>
        </div>

        <Button
          variant="outline"
          size="sm"
          onClick={handleRefresh}
          isLoading={isLoading}
          leftIcon={<RefreshCw className="w-3.5 h-3.5" />}
        >
          Actualizar
        </Button>
      </div>

      {agenda.aviso && (
        <Alert
          variant={agenda.aviso.variante}
          title={agenda.aviso.variante === 'error' ? 'No se pudo completar la operación' : 'Notificación'}
        >
          {agenda.aviso.mensaje}
        </Alert>
      )}

      {/* ─────────────────────────────────────────
          MÉTRICAS
          ───────────────────────────────────────── */}
      <AgendaMetricas
        citas={citas}
        doctors={doctors}
        patients={patients}
        clinicRooms={clinicRooms}
        esAdmin={sesionRole === 'ADMIN'}
      />

      {/* ─────────────────────────────────────────
          FILTROS
          ───────────────────────────────────────── */}
      <AgendaFiltros
        patients={patients}
        doctors={doctors}
        mostrarFiltroDeMedico={sesionRole !== 'MEDICO'}
        searchPatient={searchPatient}
        onSearchPatientChange={setSearchPatient}
        selectedDoctorId={selectedDoctorId}
        onSelectedDoctorIdChange={setSelectedDoctorId}
        selectedStatus={selectedStatus}
        onSelectedStatusChange={setSelectedStatus}
        onLimpiar={() => {
          setSelectedDoctorId('all');
          setSelectedStatus('all');
          setSearchPatient('all');
        }}
      />

      {/* ─────────────────────────────────────────
          BARRA LATERAL + CALENDARIO
          ───────────────────────────────────────── */}
      <div className="grid grid-cols-1 lg:grid-cols-[260px_1fr] gap-4 items-start">
        <AgendaSidebar
          motivos={motivos}
          onAgregarMotivo={handleAgregarMotivo}
          onNuevaCita={() =>
            abrirNuevaCita(
              new Date().toISOString(),
              new Date(Date.now() + 30 * 60000).toISOString(),
            )
          }
          puedeAgendar={permisos.puedeAgendar}
          onRegistrarAusencia={
            permisos.puedeRegistrarAusencias ? () => setAusenciaModal({ existente: null }) : undefined
          }
        />

        <Card>
          <CardContent className="p-4">
            <AgendaCalendario
              eventos={[...eventos, ...eventosAusencias]}
              onSeleccionarRango={manejarSeleccionDeRango}
              onClicEvento={handleClicEvento}
              onCambioDeRango={manejarCambioDeRango}
              soloLectura={soloLectura}
            />
          </CardContent>
        </Card>
      </div>

      {rangoSugerido && permisos.puedeAgendar && (
        <NuevaCitaModal
          key={formKey}
          onClose={() => setRangoSugerido(null)}
          inicioSugerido={rangoSugerido.inicio}
          pacientes={patients}
          medicos={medicosParaAgendar}
          consultorios={consultoriosParaAgendar}
          citas={citas}
          motivos={motivos}
          error={errorDeAgenda}
          onSubmit={async (payload) => {
            if (await agenda.crearCita(payload)) setRangoSugerido(null);
          }}
        />
      )}

      {citaSeleccionada && (
        <DetalleCitaModal
          cita={citaSeleccionada}
          nombres={resolverNombresDeCita(citaSeleccionada, {
            pacientes: patients,
            medicos: doctors,
            consultorios: clinicRooms,
          })}
          permisos={permisos}
          canceladaPorDeLaSesion={canceladaPorDelRol(sesionRole)}
          error={errorDeAgenda}
          onClose={() => setCitaSeleccionada(null)}
          onConfirmar={(cita) => {
            void agenda.cambiarEstado(cita.id, 'CONFIRMADA').then(
              (ok) => ok && setCitaSeleccionada(null),
            );
          }}
          onCancelar={(cita, motivo) => {
            void agenda.cancelarCita(cita.id, motivo).then((ok) => ok && setCitaSeleccionada(null));
          }}
          onMarcarAtendida={(cita) => {
            void agenda.cambiarEstado(cita.id, 'ATENDIDA').then(
              (ok) => ok && setCitaSeleccionada(null),
            );
          }}
          onMarcarNoAsistio={(cita) => {
            void agenda.cambiarEstado(cita.id, 'NO_ASISTIO').then(
              (ok) => ok && setCitaSeleccionada(null),
            );
          }}
          onReprogramar={(cita) => {
            setCitaSeleccionada(null);
            setCitaAReprogramar(cita);
          }}
          onVerExpediente={(cita) => {
            setCitaSeleccionada(null);
            // Solo MEDICO entra al expediente clínico (el backend le niega la lectura de notas a
            // los otros dos roles, ver permisosDeCita.ts): esa sí es una pantalla aparte.
            // ADMIN y RECEPCIONISTA ven la ficha general del paciente aquí mismo, sin navegar: a
            // ADMIN solo se le muestra (la norma no exige que la edite para consultarla), y
            // RECEPCIONISTA conserva su permiso normal de escritura.
            if (sesionRole === 'MEDICO') {
              navigate(`/expediente?pacienteId=${cita.pacienteId}`);
              return;
            }
            const paciente = patients.find((p) => p.id === cita.pacienteId);
            if (paciente) {
              setFichaPaciente({ paciente, soloLectura: sesionRole === 'ADMIN' });
            }
          }}
        />
      )}

      {citaAReprogramar && (
        <ReprogramarCitaModal
          cita={citaAReprogramar}
          nombres={resolverNombresDeCita(citaAReprogramar, {
            pacientes: patients,
            medicos: doctors,
            consultorios: clinicRooms,
          })}
          citas={citas}
          error={errorDeAgenda}
          onClose={() => setCitaAReprogramar(null)}
          onSubmit={async (payload) => {
            if (await agenda.reprogramarCita(citaAReprogramar.id, payload)) {
              setCitaAReprogramar(null);
            }
          }}
        />
      )}

      {ausenciaModal && (
        <AusenciaModal
          onClose={cerrarAusenciaModal}
          medicos={doctors}
          ausenciaExistente={ausenciaModal.existente}
          fechaSugerida={ausenciaModal.fechaSugerida}
          onGuardado={guardarAusencia}
        />
      )}

      {fichaPaciente && (
        <PacienteForm
          key={fichaPaciente.paciente.id}
          editingPaciente={fichaPaciente.paciente}
          soloLectura={fichaPaciente.soloLectura}
          onClose={() => setFichaPaciente(null)}
          onSubmit={async (payload) => {
            await pacientesService.actualizar(fichaPaciente.paciente.id, payload);
            setFichaPaciente(null);
            directorio.recargar();
          }}
        />
      )}
    </div>
  );
}

/** Clases de estado del evento: las citas vivas se pintan normales, el resto se atenúa. */
function claseDeEstado(estado: EstadoCita): string[] {
  switch (estado) {
    case 'CANCELADA':
      return ['cita-cancelada'];
    case 'ATENDIDA':
      return ['cita-atendida'];
    case 'NO_ASISTIO':
      return ['cita-no-asistio'];
    case 'REAGENDADA':
      return ['cita-reagendada'];
    default:
      return [];
  }
}
