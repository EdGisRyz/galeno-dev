import { useState } from 'react';
import { Button, Input, Select, Modal, Alert } from '@/components/ui';
import { CalendarPlus } from 'lucide-react';
import type { AltaDeCitaRequest, Cita } from '@/features/citas/citas.types';
import type { Paciente } from '@/features/pacientes/pacientes.types';
import type { Medico } from '@/features/medicos/medicos.types';
import type { Consultorio } from '@/features/consultorios/consultorios.types';
import { useHorarios } from '@/features/medicos/medicos.queries';
import { listarAusencias } from '@/features/medicos/ausenciasMedico';
import { fechaLocal, fechaYHoraLocal } from '@/lib/fechaLocal';
import type { MotivoCita } from './motivosCita';
import { calcularDisponibilidad } from './disponibilidadMedico';

const FILTRO_TODOS = 'all';

export interface NuevaCitaModalProps {
  onClose: () => void;
  /** Hora de la celda donde el usuario dio clic en el calendario: solo sugiere, el horario final
   *  sale de los huecos libres del médico (H19). */
  inicioSugerido: string;
  pacientes: Paciente[];
  medicos: Medico[];
  consultorios: Consultorio[];
  /** Citas ya agendadas: de ahí sale qué huecos del horario del médico siguen libres (H19). */
  citas: Cita[];
  motivos: MotivoCita[];
  /** Motivo del último intento fallido, si lo hay: el modal sigue abierto en ese caso y es el único
   *  lugar donde el usuario puede leerlo (el banner de la página queda tapado por este overlay). */
  error?: string | null;
  /** Cuerpo del alta del contrato: paciente, médico, consultorio, fecha y motivo. Sin duración ni
   *  estado: los dicta el backend (el bloque de horario y la columna). */
  onSubmit: (payload: AltaDeCitaRequest) => Promise<void>;
}

/**
 * Modal de alta de cita.
 *
 * El llamador (`AgendaPage`) solo lo monta mientras debe estar abierto, con una `key` que cambia
 * en cada apertura: arranca limpio con la hora que se clicó en el calendario, sin necesitar un
 * efecto que lo reinicie.
 *
 * H19/H20: el horario ya no se escribe a mano. Se elige entre los huecos libres del médico ese
 * día (`calcularDisponibilidad`, que cruza su horario real con sus ausencias y las citas ya
 * agendadas), así que no hay forma de capturar una cita fuera de su horario de atención ni
 * encimada con otra, y el consultorio sale del bloque del horario al que pertenece el hueco: no
 * se elige aparte.
 */
export function NuevaCitaModal({
  onClose,
  inicioSugerido,
  pacientes,
  medicos,
  consultorios,
  citas,
  motivos,
  error,
  onSubmit,
}: NuevaCitaModalProps) {
  const sugerido = fechaYHoraLocal(inicioSugerido);
  const hoy = fechaLocal(new Date());

  const [pacienteId, setPacienteId] = useState(pacientes[0]?.id ?? '');
  const [filtroEspecialidad, setFiltroEspecialidad] = useState(FILTRO_TODOS);
  const [filtroConsultorioId, setFiltroConsultorioId] = useState(FILTRO_TODOS);
  const [medicoId, setMedicoId] = useState(medicos[0]?.id ?? '');
  const [motivoId, setMotivoId] = useState(motivos[0]?.id ?? '');
  const [fecha, setFecha] = useState(sugerido.fecha < hoy ? hoy : sugerido.fecha);
  const [slotElegidoManualmente, setSlotElegidoManualmente] = useState<string | null>(null);
  const [notas, setNotas] = useState('');
  const [isSubmitting, setIsSubmitting] = useState(false);

  // H19: filtrar por especialidad o consultorio antes de elegir médico, para encontrar a quién
  // preguntarle disponibilidad sin saber de antemano su nombre.
  const especialidades = [...new Set(medicos.map((m) => m.especialidad).filter(Boolean))] as string[];
  const medicosFiltrados = medicos.filter(
    (m) =>
      (filtroEspecialidad === FILTRO_TODOS || m.especialidad === filtroEspecialidad) &&
      (filtroConsultorioId === FILTRO_TODOS || m.consultorioId === filtroConsultorioId),
  );

  const horariosQuery = useHorarios(medicoId || null);
  const ausencias = medicoId ? listarAusencias(medicoId) : [];
  const slotsDisponibles = medicoId
    ? calcularDisponibilidad({
        horarios: horariosQuery.data ?? [],
        ausencias,
        citas,
        medicoId,
        fecha,
      })
    : [];

  const slotPorDefecto =
    slotsDisponibles.find((s) => s.inicio === sugerido.hora)?.inicio ?? slotsDisponibles[0]?.inicio ?? '';
  const slotSeleccionadoId =
    slotElegidoManualmente && slotsDisponibles.some((s) => s.inicio === slotElegidoManualmente)
      ? slotElegidoManualmente
      : slotPorDefecto;
  const slotElegido = slotsDisponibles.find((s) => s.inicio === slotSeleccionadoId);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!pacienteId || !medicoId || !motivoId || !slotElegido) return;

    const motivo = motivos.find((m) => m.id === motivoId);
    const payload: AltaDeCitaRequest = {
      pacienteId,
      medicoId,
      consultorioId: slotElegido.consultorioId,
      fechaHora: new Date(`${fecha}T${slotElegido.inicio}:00`).toISOString(),
      motivo: notas ? `${motivo?.nombre ?? ''} — ${notas}` : motivo?.nombre ?? '',
    };

    try {
      setIsSubmitting(true);
      await onSubmit(payload);
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <Modal
      isOpen
      onClose={onClose}
      title="Nueva Cita"
      description="Selecciona paciente, médico, fecha y un horario de los que el médico tiene libres."
      maxWidth="lg"
    >
      <form onSubmit={handleSubmit} className="space-y-4">
        <Select
          label="Paciente"
          value={pacienteId}
          onChange={(e) => setPacienteId(e.target.value)}
          options={pacientes.map((p) => ({ value: p.id, label: p.nombre }))}
          required
        />

        {/* Filtrar y elegir entre colegas no aplica cuando el que agenda es el propio médico: solo
            puede ofrecerse a sí mismo (ver `AgendaPage.medicosParaAgendar`). */}
        {medicos.length > 1 && (
          <>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
              <Select
                label="Filtrar por especialidad"
                value={filtroEspecialidad}
                onChange={(e) => setFiltroEspecialidad(e.target.value)}
                options={[
                  { value: FILTRO_TODOS, label: 'Todas las especialidades' },
                  ...especialidades.map((e) => ({ value: e, label: e })),
                ]}
              />
              <Select
                label="Filtrar por consultorio"
                value={filtroConsultorioId}
                onChange={(e) => setFiltroConsultorioId(e.target.value)}
                options={[
                  { value: FILTRO_TODOS, label: 'Todos los consultorios' },
                  ...consultorios.map((c) => ({ value: c.id, label: c.nombre })),
                ]}
              />
            </div>

            <Select
              label="Médico"
              value={medicoId}
              onChange={(e) => setMedicoId(e.target.value)}
              options={medicosFiltrados.map((m) => ({ value: m.id, label: `${m.nombre} (${m.especialidad || 'Gral.'})` }))}
              required
            />
          </>
        )}

        <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
          <Input
          label="Fecha de la cita"
          type="date"
          min={hoy}
          value={fecha}
          onChange={(e) => {
            setFecha(e.target.value);
            setSlotElegidoManualmente(null);
          }}
          required
          />
          <Select
          label="Motivo de la cita"
          value={motivoId}
          onChange={(e) => setMotivoId(e.target.value)}
          options={motivos.map((m) => ({ value: m.id, label: m.nombre }))}
          required
          />
        </div>

        {slotsDisponibles.length > 0 ? (
          <Select
            label="Horario disponible"
            value={slotSeleccionadoId}
            onChange={(e) => setSlotElegidoManualmente(e.target.value)}
            options={slotsDisponibles.map((s) => ({
              value: s.inicio,
              label: `${s.inicio} – ${s.fin} · ${s.consultorioNombre}`,
            }))}
            required
          />
        ) : (
          <Alert variant="warning" title="Sin horarios disponibles">
            {horariosQuery.isLoading
              ? 'Consultando el horario del médico...'
              : 'Este médico no tiene huecos libres para la fecha elegida. Prueba otra fecha o revisa su horario de atención.'}
          </Alert>
        )}

        <div>
          <label className="block text-xs font-semibold text-[#0B1C30] uppercase tracking-wider mb-1.5">
            Notas adicionales
          </label>
          <textarea
            rows={2}
            className="block w-full rounded-lg border border-[#CBD5E1] bg-white p-3 text-sm text-[#0B1C30] placeholder:text-[#94A3B8] focus:outline-none focus:border-[#088395] focus:ring-3 focus:ring-[#06B6D4]/15"
            placeholder="Escriba cualquier nota adicional sobre la cita..."
            value={notas}
            onChange={(e) => setNotas(e.target.value)}
          />
        </div>

        {error && (
          <Alert variant="error" title="No se pudo agendar la cita">
            {error}
          </Alert>
        )}

        <div className="flex justify-end gap-2 pt-4 border-t border-[#F1F5F9]">
          <Button type="button" variant="outline" onClick={onClose}>
            Cancelar
          </Button>
          <Button
            type="submit"
            variant="primary"
            isLoading={isSubmitting}
            disabled={!slotElegido}
            leftIcon={<CalendarPlus className="w-4 h-4 text-[#88BDDC]" />}
          >
            Guardar Cita
          </Button>
        </div>
      </form>
    </Modal>
  );
}
