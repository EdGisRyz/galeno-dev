import { useState } from 'react';
import { Alert, Button, Input, Modal, Select } from '@/components/ui';
import { CalendarClock } from 'lucide-react';
import type { Cita } from '@/features/citas/citas.types';
import { useHorarios } from '@/features/medicos/medicos.queries';
import { listarAusencias } from '@/features/medicos/ausenciasMedico';
import { fechaLocal, fechaYHoraLocal } from '@/lib/fechaLocal';
import { calcularDisponibilidad, type SlotDisponible } from './disponibilidadMedico';

export interface NuevoHorarioCita {
  fechaHoraIso: string;
  consultorioId: string;
  duracionMin: number;
}

export interface ReprogramarCitaModalProps {
  cita: Cita;
  citas: Cita[];
  onClose: () => void;
  onSubmit: (nuevoHorario: NuevoHorarioCita) => Promise<void>;
}

/**
 * H22: elige un horario nuevo para una cita ya agendada, dentro de los mismos huecos libres que
 * ofrece Nueva Cita (horario real del médico, menos sus ausencias y sus otras citas) — la propia
 * cita que se está moviendo se excluye de "ocupado", o su propio horario se vería como un choque
 * consigo misma.
 */
export function ReprogramarCitaModal({ cita, citas, onClose, onSubmit }: ReprogramarCitaModalProps) {
  const sugerido = fechaYHoraLocal(cita.fecha_hora);
  const hoy = fechaLocal(new Date());

  const [fecha, setFecha] = useState(sugerido.fecha < hoy ? hoy : sugerido.fecha);
  const [slotElegidoManualmente, setSlotElegidoManualmente] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  const horariosQuery = useHorarios(cita.medico_id);
  const ausencias = listarAusencias(cita.medico_id);
  const otrasCitas = citas.filter((c) => c.id !== cita.id);

  const slotsDisponibles = calcularDisponibilidad({
    horarios: horariosQuery.data ?? [],
    ausencias,
    citas: otrasCitas,
    medicoId: cita.medico_id,
    fecha,
  });

  const slotPorDefecto =
    slotsDisponibles.find((s) => s.inicio === sugerido.hora)?.inicio ?? slotsDisponibles[0]?.inicio ?? '';
  const slotSeleccionadoId =
    slotElegidoManualmente && slotsDisponibles.some((s) => s.inicio === slotElegidoManualmente)
      ? slotElegidoManualmente
      : slotPorDefecto;
  const slotElegido: SlotDisponible | undefined = slotsDisponibles.find((s) => s.inicio === slotSeleccionadoId);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!slotElegido) return;

    try {
      setIsSubmitting(true);
      await onSubmit({
        fechaHoraIso: new Date(`${fecha}T${slotElegido.inicio}:00`).toISOString(),
        consultorioId: slotElegido.consultorioId,
        duracionMin: slotElegido.duracionMin,
      });
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <Modal
      isOpen
      onClose={onClose}
      title="Reprogramar cita"
      description={`${cita.paciente?.nombre || 'Paciente'} con ${cita.medico?.nombre || 'el médico'}: elige el nuevo horario.`}
      maxWidth="sm"
    >
      <form onSubmit={handleSubmit} className="space-y-4">
        <Input
          label="Nueva fecha"
          type="date"
          min={hoy}
          value={fecha}
          onChange={(e) => {
            setFecha(e.target.value);
            setSlotElegidoManualmente(null);
          }}
          required
        />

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
              : 'El médico no tiene huecos libres para esta fecha. Prueba otra fecha.'}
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
            leftIcon={<CalendarClock className="w-4 h-4 text-[#88BDDC]" />}
          >
            Reprogramar
          </Button>
        </div>
      </form>
    </Modal>
  );
}
