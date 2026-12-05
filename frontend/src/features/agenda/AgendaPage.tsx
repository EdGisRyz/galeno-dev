import { useMemo, useState } from 'react';
import { Alert, Button, Card, CardContent } from '@/components/ui';
import type { Cita } from '@/features/citas/citas.types';
import { useAuthStore } from '@/store/auth.store';
import { RefreshCw } from 'lucide-react';
import { AgendaSidebar } from './AgendaSidebar';
import { AgendaCalendario } from './AgendaCalendario';
import { AgendaMetricas } from './AgendaMetricas';
import { AgendaFiltros } from './AgendaFiltros';
import { NuevaCitaModal } from './NuevaCitaModal';
import { DetalleCitaModal } from './DetalleCitaModal';
import { ReprogramarCitaModal } from './ReprogramarCitaModal';
import { AusenciaModal } from './AusenciaModal';
import { useCitasAgenda } from './useCitasAgenda';
import { colorDeMotivo, MOTIVOS_INICIALES, type MotivoCita } from './motivosCita';
import { eventosDeAusencias } from './disponibilidadMedico';
import { buscarAusenciaPorId, type AusenciaMedico } from '@/features/medicos/ausenciasMedico';
import { fechaLocal } from '@/lib/fechaLocal';
import type { EventInput } from '@fullcalendar/core';

const PREFIJO_EVENTO_AUSENCIA = 'ausencia-';

export function AgendaPage() {
  /**
   * Organización dueña del directorio de pacientes: sale del claim `tenantId` de la sesión, que es
   * la autoridad del tenant, y **nunca** se rellena con un valor por defecto (plan sección 2,
   * guardarraíl 4).
   */
  const organizacionId = useAuthStore((state) => state.user?.tenantId ?? '');
  const sesionRole = useAuthStore((state) => state.user?.role);
  const sesionMedicoId = useAuthStore((state) => state.user?.medicoId);

  // ADMIN solo consulta la agenda de toda la clínica: ni agenda citas ni cambia su estado.
  // RECEPCIONISTA sí ve y agenda para cualquier médico (ya cubierto por `citasVisibles` abajo,
  // que solo recorta para MEDICO). MEDICO ve y agenda únicamente sus propias citas.
  const esAdmin = sesionRole === 'ADMIN';
  const esMedico = sesionRole === 'MEDICO';

  /**
   * La colección de pacientes cuelga de la organización dueña:
   * `GET /organizaciones/{id}/pacientes`. Sin ese claim no hay URL que pedir.
   */
  const rutaPacientes = organizacionId ? `/organizaciones/${organizacionId}/pacientes` : null;

  const {
    appointments,
    doctors,
    patients,
    clinicRooms,
    isLoading,
    alertNotice,
    handleRefresh,
    handleUpdateStatus,
    handleCreateAppointment,
    handleReprogramar,
  } = useCitasAgenda(rutaPacientes, esMedico);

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

  // Un médico solo ve su propia agenda; un administrador ve la de toda la clínica. El recorte se
  // hace aquí, antes de los filtros de la barra de búsqueda, para que ni las métricas ni el
  // calendario puedan asomar la cita de otro médico.
  const citasVisibles = useMemo(() => {
    if (sesionRole !== 'MEDICO') return appointments;
    return appointments.filter((apt) => apt.medico_id === sesionMedicoId);
  }, [appointments, sesionRole, sesionMedicoId]);

  // Filtrado de citas
  const filteredAppointments = useMemo(() => {
    return citasVisibles.filter((apt) => {
      const matchDoc = selectedDoctorId === 'all' || apt.medico_id === selectedDoctorId;
      const matchStatus = selectedStatus === 'all' || apt.estado === selectedStatus;
      const matchPatient = searchPatient === 'all' || apt.paciente_id === searchPatient;
      return matchDoc && matchStatus && matchPatient;
    });
  }, [citasVisibles, selectedDoctorId, selectedStatus, searchPatient]);

  const eventos = useMemo<EventInput[]>(
    () =>
      filteredAppointments.map((apt) => {
        const inicio = new Date(apt.fecha_hora);
        const fin = new Date(inicio.getTime() + apt.duracion_min * 60000);
        const cancelada = apt.estado === 'CANCELADA';
        return {
          id: apt.id,
          title: `${apt.paciente?.nombre || 'Paciente'}${apt.motivo ? ` · ${apt.motivo}` : ''}`,
          start: inicio.toISOString(),
          end: fin.toISOString(),
          backgroundColor: cancelada ? '#94A3B8' : colorDeMotivo(apt.motivo || 'Consulta general'),
          textColor: '#ffffff',
          classNames: cancelada ? ['cita-cancelada'] : [],
        };
      }),
    [filteredAppointments],
  );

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
      if (!esAdmin) return;
      const ausencia = buscarAusenciaPorId(eventId.slice(PREFIJO_EVENTO_AUSENCIA.length));
      if (ausencia) setAusenciaModal({ existente: ausencia });
      return;
    }
    const cita = citasVisibles.find((apt) => apt.id === eventId);
    if (cita) setCitaSeleccionada(cita);
  };

  // ADMIN no agenda citas: su clic en una celda vacía del calendario registra una ausencia en vez
  // de abrir "Nueva Cita".
  const manejarSeleccionDeRango = (inicioIso: string, finIso: string) => {
    if (esAdmin) {
      setAusenciaModal({ existente: null, fechaSugerida: fechaLocal(new Date(inicioIso)) });
      return;
    }
    abrirNuevaCita(inicioIso, finIso);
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

      {alertNotice && (
        <Alert variant="success" title="Notificación">
          {alertNotice}
        </Alert>
      )}

      {/* ─────────────────────────────────────────
          MÉTRICAS
          ───────────────────────────────────────── */}
      <AgendaMetricas
        citas={citasVisibles}
        doctors={doctors}
        patients={patients}
        clinicRooms={clinicRooms}
        esAdmin={esAdmin}
      />

      {/* ─────────────────────────────────────────
          FILTROS
          ───────────────────────────────────────── */}
      <AgendaFiltros
        patients={patients}
        doctors={doctors}
        mostrarFiltroDeMedico={!esMedico}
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
          onNuevaCita={() => abrirNuevaCita(new Date().toISOString(), new Date(Date.now() + 30 * 60000).toISOString())}
          puedeAgendar={!esAdmin}
          onRegistrarAusencia={esAdmin ? () => setAusenciaModal({ existente: null }) : undefined}
        />

        <Card>
          <CardContent className="p-4">
            <AgendaCalendario
              eventos={[...eventos, ...eventosAusencias]}
              onSeleccionarRango={manejarSeleccionDeRango}
              onClicEvento={handleClicEvento}
            />
          </CardContent>
        </Card>
      </div>

      {rangoSugerido && !esAdmin && (
        <NuevaCitaModal
          key={formKey}
          onClose={() => setRangoSugerido(null)}
          inicioSugerido={rangoSugerido.inicio}
          pacientes={patients}
          medicos={esMedico ? doctors.filter((d) => d.id === sesionMedicoId) : doctors}
          consultorios={clinicRooms}
          citas={citasVisibles}
          motivos={motivos}
          onSubmit={async (payload) => {
            if (await handleCreateAppointment(payload)) setRangoSugerido(null);
          }}
          medicoBloqueado={esMedico}
        />
      )}

      {citaSeleccionada && (
        <DetalleCitaModal
          cita={citaSeleccionada}
          onClose={() => setCitaSeleccionada(null)}
          onConfirmar={(cita) => {
            void handleUpdateStatus(cita.id, 'CONFIRMADA').then((ok) => ok && setCitaSeleccionada(null));
          }}
          onCancelar={(cita, motivo, canceladaPor) => {
            void handleUpdateStatus(cita.id, 'CANCELADA', motivo, canceladaPor).then(
              (ok) => ok && setCitaSeleccionada(null),
            );
          }}
          onMarcarAtendida={(cita) => {
            void handleUpdateStatus(cita.id, 'ATENDIDA').then((ok) => ok && setCitaSeleccionada(null));
          }}
          onMarcarNoAsistio={(cita) => {
            void handleUpdateStatus(cita.id, 'NO_ASISTIO').then((ok) => ok && setCitaSeleccionada(null));
          }}
          onReprogramar={(cita) => {
            setCitaSeleccionada(null);
            setCitaAReprogramar(cita);
          }}
          soloLectura={esAdmin}
        />
      )}

      {citaAReprogramar && (
        <ReprogramarCitaModal
          cita={citaAReprogramar}
          citas={citasVisibles}
          onClose={() => setCitaAReprogramar(null)}
          onSubmit={async (nuevoHorario) => {
            if (await handleReprogramar(citaAReprogramar, nuevoHorario)) setCitaAReprogramar(null);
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
    </div>
  );
}
