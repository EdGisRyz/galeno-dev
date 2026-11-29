import { useEffect, useMemo, useState } from 'react';
import { api } from '@/lib/axios';
import { resumenDeErrorHttp } from '@/lib/apiError';
import { Alert, Button, Card, CardContent } from '@/components/ui';
import type { Cita, EstadoCita } from '@/features/citas/citas.types';
import type { Consultorio } from '@/features/consultorios/consultorios.types';
import type { Medico } from '@/features/medicos/medicos.types';
import type { Paciente } from '@/features/pacientes/pacientes.types';
import { useAuthStore } from '@/store/auth.store';
import { RefreshCw } from 'lucide-react';
import { AgendaSidebar } from './AgendaSidebar';
import { AgendaCalendario } from './AgendaCalendario';
import { AgendaMetricas } from './AgendaMetricas';
import { AgendaFiltros } from './AgendaFiltros';
import { NuevaCitaModal, type NuevaCitaPayload } from './NuevaCitaModal';
import { DetalleCitaModal } from './DetalleCitaModal';
import { colorDeMotivo, MOTIVOS_INICIALES, type MotivoCita } from './motivosCita';
import type { EventInput } from '@fullcalendar/core';

// `duracionConsultaMin` no existe en `MedicoResponse`: es un atajo mock-only (ver mockData.ts)
// para sugerir la duración de la cita al elegir médico, mientras Citas no tenga contrato real.
type MedicoConDuracionSugerida = Medico & { duracionConsultaMin?: number };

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

  const [appointments, setAppointments] = useState<Cita[]>([]);
  const [doctors, setDoctors] = useState<MedicoConDuracionSugerida[]>([]);
  const [patients, setPatients] = useState<Paciente[]>([]);
  const [clinicRooms, setClinicRooms] = useState<Consultorio[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [motivos, setMotivos] = useState<MotivoCita[]>(MOTIVOS_INICIALES);

  // Filtros
  const [selectedDoctorId, setSelectedDoctorId] = useState<string>('all');
  const [selectedStatus, setSelectedStatus] = useState<string>('all');
  const [searchPatient, setSearchPatient] = useState<string>('all');

  // Modal Nueva Cita: el rango sugerido viene de la celda del calendario que se clicó.
  const [rangoSugerido, setRangoSugerido] = useState<{ inicio: string; fin: string } | null>(null);
  const [formKey, setFormKey] = useState(0);
  const [alertNotice, setAlertNotice] = useState<string | null>(null);

  // Modal de detalle: la cita sobre la que se dio clic en el calendario.
  const [citaSeleccionada, setCitaSeleccionada] = useState<Cita | null>(null);

  // Cargar datos
  const loadData = (rutaPacientes: string | null) => {
    return Promise.all([
      api.get<Cita[]>('/citas'),
      api.get<MedicoConDuracionSugerida[]>('/medicos'),
      // Sin organización de la sesión no se pide el directorio: no se inventa un tenant ni se
      // llama a la colección plana, que el backend ya no expone.
      rutaPacientes ? api.get<Paciente[]>(rutaPacientes) : null,
      api.get<Consultorio[]>('/consultorios'),
    ])
      .then(([aptRes, docRes, patRes, roomRes]) => {
        setAppointments(aptRes.data);
        setDoctors(docRes.data);
        setPatients(patRes ? patRes.data : []);
        setClinicRooms(roomRes.data);
      })
      .catch((err) => {
        console.error('Error al cargar agenda médica:', resumenDeErrorHttp(err));
      })
      .finally(() => {
        setIsLoading(false);
      });
  };

  // Refresco manual (botón "Actualizar"): aquí sí mostramos el loader de inmediato
  const handleRefresh = () => {
    setIsLoading(true);
    loadData(rutaPacientes);
  };

  useEffect(() => {
    loadData(rutaPacientes);
  }, [rutaPacientes]);

  // Actualizar estado de cita (ej. Confirmar o Cancelar)
  const handleUpdateStatus = async (aptId: string, newStatus: EstadoCita) => {
    try {
      await api.patch(`/citas/${aptId}/estado`, { estado: newStatus, cancelada_por: 'ADMIN' });
      setAppointments((prev) =>
        prev.map((a) => (a.id === aptId ? { ...a, estado: newStatus } : a)),
      );
      setCitaSeleccionada(null);
      setAlertNotice(`Cita actualizada exitosamente a estado: ${newStatus}`);
      setTimeout(() => setAlertNotice(null), 3500);
    } catch (err) {
      console.error('Error al actualizar cita:', resumenDeErrorHttp(err));
    }
  };

  // Crear nueva cita desde el modal (alta por clic en el calendario)
  const handleCreateAppointment = async (payload: NuevaCitaPayload) => {
    try {
      const res = await api.post<Cita>('/citas', payload);
      setAppointments((prev) => [res.data, ...prev]);
      setRangoSugerido(null);
      setAlertNotice('¡Nueva cita médica agendada correctamente!');
      setTimeout(() => setAlertNotice(null), 3500);
    } catch (err) {
      console.error('Error al crear cita:', resumenDeErrorHttp(err));
    }
  };

  const abrirNuevaCita = (inicio: string, fin: string) => {
    setRangoSugerido({ inicio, fin });
    setFormKey((k) => k + 1);
  };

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

  const handleAgregarMotivo = (nombre: string) => {
    setMotivos((prev) => [...prev, { id: `mot-${Date.now()}`, nombre }]);
  };

  const handleClicEvento = (citaId: string) => {
    const cita = citasVisibles.find((apt) => apt.id === citaId);
    if (cita) setCitaSeleccionada(cita);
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
        />

        <Card>
          <CardContent className="p-4">
            <AgendaCalendario
              eventos={eventos}
              onSeleccionarRango={abrirNuevaCita}
              onClicEvento={handleClicEvento}
              soloLectura={esAdmin}
            />
          </CardContent>
        </Card>
      </div>

      {rangoSugerido && !esAdmin && (
        <NuevaCitaModal
          key={formKey}
          onClose={() => setRangoSugerido(null)}
          inicioSugerido={rangoSugerido.inicio}
          finSugerido={rangoSugerido.fin}
          pacientes={patients}
          medicos={esMedico ? doctors.filter((d) => d.id === sesionMedicoId) : doctors}
          consultorios={clinicRooms}
          motivos={motivos}
          onSubmit={handleCreateAppointment}
          medicoBloqueado={esMedico}
        />
      )}

      {citaSeleccionada && (
        <DetalleCitaModal
          cita={citaSeleccionada}
          onClose={() => setCitaSeleccionada(null)}
          onConfirmar={(cita) => handleUpdateStatus(cita.id, 'CONFIRMADA')}
          onCancelar={(cita) => handleUpdateStatus(cita.id, 'CANCELADA')}
          soloLectura={esAdmin}
        />
      )}
    </div>
  );
}
