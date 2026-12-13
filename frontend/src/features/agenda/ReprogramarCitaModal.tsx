import { useState } from 'react';
import { Alert, Button, Input, Modal, Select } from '@/components/ui';
import { CalendarClock } from 'lucide-react';
import type { Cita, ReprogramacionDeCitaRequest } from '@/features/citas/citas.types';
import { useHorarios } from '@/features/medicos/medicos.queries';
import { listarAusencias } from '@/features/medicos/ausenciasMedico';
import { fechaLocal, fechaYHoraLocal } from '@/lib/fechaLocal';
import type { NombresDeCita } from './nombresDeCita';
import { calcularDisponibilidad, type SlotDisponible } from './disponibilidadMedico';

export interface ReprogramarCitaModalProps {
  cita: Cita;
  /** Nombres resueltos contra el directorio: la cita solo trae los identificadores. */
  nombres: NombresDeCita;
  citas: Cita[];
  /** Motivo del último intento fallido, si lo hay: el modal sigue abierto en ese caso y es el único
   *  lugar donde el usuario puede leerlo (el banner de la página queda tapado por este overlay). */
  error?: string | null;
  onClose: () => void;
  /** Cuerpo de `POST /citas/{id}/reprogramar`: el backend copia paciente, médico y motivo del
   *  origen y hereda la duración del bloque de horario de la fecha nueva. */
  onSubmit: (payload: ReprogramacionDeCitaRequest) => Promise<void>;
}

/**
 * H22: elige un horario nuevo para una cita ya agendada, dentro de los mismos huecos libres que
 * ofrece Nueva Cita (horario real del médico, menos sus ausencias y sus otras citas) — la propia
 * cita que se está moviendo se excluye de "ocupado", o su propio horario se vería como un choque
 * consigo misma.
 */
export function ReprogramarCitaModal({
  cita,
  nombres,
  citas,
  error,
  onClose,
  onSubmit,
}: ReprogramarCitaModalProps) {
  const sugerido = fechaYHoraLocal(cita.fechaHora);
  const hoy = fechaLocal(new Date());

  const [fecha, setFecha] = useState(sugerido.fecha < hoy ? hoy : sugerido.fecha);
  const [slotElegidoManualmente, setSlotElegidoManualmente] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  const horariosQuery = useHorarios(cita.medicoId);
  const ausencias = listarAusencias(cita.medicoId);
  const otrasCitas = citas.filter((c) => c.id !== cita.id);

  const slotsDisponibles = calcularDisponibilidad({
    horarios: horariosQuery.data ?? [],
    ausencias,
    citas: otrasCitas,
    medicoId: cita.medicoId,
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
        fechaHora: new Date(`${fecha}T${slotElegido.inicio}:00`).toISOString(),
        consultorioId: slotElegido.consultorioId,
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
      description={`${nombres.paciente} con ${nombres.medico}: elige el nuevo horario.`}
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

        {error && (
          <Alert variant="error" title="No se pudo reprogramar la cita">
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
            leftIcon={<CalendarClock className="w-4 h-4 text-[#88BDDC]" />}
          >
            Reprogramar
          </Button>
        </div>
      </form>
    </Modal>
  );
}
