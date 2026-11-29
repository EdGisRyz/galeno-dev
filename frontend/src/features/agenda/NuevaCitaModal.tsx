import { useState } from 'react';
import { Button, Input, Select, Modal } from '@/components/ui';
import { CalendarPlus } from 'lucide-react';
import type { Paciente } from '@/features/pacientes/pacientes.types';
import type { Medico } from '@/features/medicos/medicos.types';
import type { Consultorio } from '@/features/consultorios/consultorios.types';
import type { MotivoCita } from './motivosCita';

/** Cuerpo que consume `POST /citas` (ver `AgendaPage`/`mockAdapter`). */
export interface NuevaCitaPayload {
  paciente_id: string;
  medico_id: string;
  consultorio_id: string;
  fecha_hora: string;
  duracion_min: number;
  motivo: string;
}

function aHoraYFecha(iso: string): { fecha: string; hora: string } {
  const d = new Date(iso);
  const pad = (n: number) => n.toString().padStart(2, '0');
  return {
    fecha: `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`,
    hora: `${pad(d.getHours())}:${pad(d.getMinutes())}`,
  };
}

function sumarMinutos(hora: string, minutos: number): string {
  const [h, m] = hora.split(':').map(Number);
  const total = (h * 60 + m + minutos + 24 * 60) % (24 * 60);
  const pad = (n: number) => n.toString().padStart(2, '0');
  return `${pad(Math.floor(total / 60))}:${pad(total % 60)}`;
}

function diferenciaMinutos(horaInicio: string, horaFin: string): number {
  const [hi, mi] = horaInicio.split(':').map(Number);
  const [hf, mf] = horaFin.split(':').map(Number);
  const diff = hf * 60 + mf - (hi * 60 + mi);
  return diff > 0 ? diff : diff + 24 * 60;
}

export interface NuevaCitaModalProps {
  onClose: () => void;
  /** Rango de la celda o selección donde el usuario dio clic en el calendario. */
  inicioSugerido: string;
  finSugerido: string;
  pacientes: Paciente[];
  medicos: Medico[];
  consultorios: Consultorio[];
  motivos: MotivoCita[];
  onSubmit: (payload: NuevaCitaPayload) => Promise<void>;
  /** Un MEDICO solo agenda para sí mismo: el selector llega ya fijo en su propio id. */
  medicoBloqueado?: boolean;
}

/**
 * Modal de alta de cita.
 *
 * El llamador (`AgendaPage`) solo lo monta mientras debe estar abierto, con una `key` que cambia
 * en cada apertura: arranca limpio con la hora que se clicó en el calendario, sin necesitar un
 * efecto que lo reinicie.
 */
export function NuevaCitaModal({
  onClose,
  inicioSugerido,
  finSugerido,
  pacientes,
  medicos,
  consultorios,
  motivos,
  onSubmit,
  medicoBloqueado = false,
}: NuevaCitaModalProps) {
  const sugerido = aHoraYFecha(inicioSugerido);
  const duracionSugerida = Math.max(diferenciaMinutos(sugerido.hora, aHoraYFecha(finSugerido).hora), 15);

  const [pacienteId, setPacienteId] = useState(pacientes[0]?.id ?? '');
  const [medicoId, setMedicoId] = useState(medicos[0]?.id ?? '');
  const [consultorioId, setConsultorioId] = useState(consultorios[0]?.id ?? '');
  const [motivoId, setMotivoId] = useState(motivos[0]?.id ?? '');
  const [fecha, setFecha] = useState(sugerido.fecha);
  const [horaInicio, setHoraInicio] = useState(sugerido.hora);
  const [horaFin, setHoraFin] = useState(sumarMinutos(sugerido.hora, duracionSugerida));
  const [notas, setNotas] = useState('');
  const [isSubmitting, setIsSubmitting] = useState(false);

  const cambiarHoraInicio = (valor: string) => {
    setHoraInicio(valor);
    setHoraFin(sumarMinutos(valor, 30));
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!pacienteId || !medicoId || !consultorioId || !motivoId) return;

    const motivo = motivos.find((m) => m.id === motivoId);
    const payload: NuevaCitaPayload = {
      paciente_id: pacienteId,
      medico_id: medicoId,
      consultorio_id: consultorioId,
      fecha_hora: new Date(`${fecha}T${horaInicio}:00`).toISOString(),
      duracion_min: diferenciaMinutos(horaInicio, horaFin),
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
      description="Selecciona paciente, médico, consultorio y el motivo de la consulta."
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

        <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
          <Select
            label="Médico"
            value={medicoId}
            onChange={(e) => setMedicoId(e.target.value)}
            options={medicos.map((m) => ({ value: m.id, label: `${m.nombre} (${m.especialidad || 'Gral.'})` }))}
            disabled={medicoBloqueado}
            helperText={medicoBloqueado ? 'Solo puedes agendar citas para ti mismo.' : undefined}
            required
          />
          <Select
            label="Consultorio"
            value={consultorioId}
            onChange={(e) => setConsultorioId(e.target.value)}
            options={consultorios.map((c) => ({ value: c.id, label: c.nombre }))}
            required
          />
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
          <Input
            label="Fecha de la cita"
            type="date"
            value={fecha}
            onChange={(e) => setFecha(e.target.value)}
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

        <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
          <Input
            label="Hora de inicio"
            type="time"
            value={horaInicio}
            onChange={(e) => cambiarHoraInicio(e.target.value)}
            required
          />
          <Input
            label="Hora de fin"
            type="time"
            value={horaFin}
            onChange={(e) => setHoraFin(e.target.value)}
            helperText="Se calcula automáticamente (+30 min); puedes ajustarla."
            required
          />
        </div>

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

        <div className="flex justify-end gap-2 pt-4 border-t border-[#F1F5F9]">
          <Button type="button" variant="outline" onClick={onClose}>
            Cancelar
          </Button>
          <Button
            type="submit"
            variant="primary"
            isLoading={isSubmitting}
            leftIcon={<CalendarPlus className="w-4 h-4 text-[#88BDDC]" />}
          >
            Guardar Cita
          </Button>
        </div>
      </form>
    </Modal>
  );
}
