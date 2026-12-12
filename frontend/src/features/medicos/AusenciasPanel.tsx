import { useState } from 'react';
import { Alert, Button, Input, Select } from '@/components/ui';
import { CalendarOff, CalendarX2 } from 'lucide-react';
import { mensajeDelBackend } from '@/lib/apiError';
import { fechaLocal } from '@/lib/fechaLocal';
import { useAgendaDelMedico } from '@/features/citas/citas.queries';
import type { Medico } from './medicos.types';
import {
  crearAusencia,
  listarAusencias,
  MOTIVOS_DE_AUSENCIA,
  OTRO_MOTIVO_DE_AUSENCIA,
  type AusenciaMedico,
} from './ausenciasMedico';

const MENSAJE_RANGO_INVERTIDO = 'La fecha de fin debe ser igual o posterior a la de inicio.';
const MENSAJE_MOTIVO_REQUERIDO = 'Indica el motivo de la ausencia.';
const MENSAJE_SIN_MEDICO = 'No se consultó la agenda: falta el médico de la ausencia.';
const MENSAJE_RANGO_INVALIDO = 'No se consultó la agenda: el rango de fechas no es válido.';
const MENSAJE_AGENDA_ILEGIBLE = 'No fue posible consultar la agenda del médico.';

function formularioVacio() {
  const hoy = fechaLocal(new Date());
  return { fechaInicio: hoy, fechaFin: hoy, motivo: MOTIVOS_DE_AUSENCIA[0].value, motivoOtro: '' };
}

/**
 * Rango ISO de la agenda para la ausencia: `[inicio, fin + 1 día)`, porque el contrato exige los
 * dos extremos y su rango es semiabierto. `null` si falta un extremo o está invertido: ahí no hay
 * nada que pedir ni que el backend pueda responder.
 */
function rangoIso(fechaInicio: string, fechaFin: string): { desde: string; hasta: string } | null {
  if (!fechaInicio || !fechaFin || fechaFin < fechaInicio) return null;

  const inicio = new Date(`${fechaInicio}T00:00:00`);
  const fin = new Date(`${fechaFin}T00:00:00`);
  if (Number.isNaN(inicio.getTime()) || Number.isNaN(fin.getTime())) return null;
  fin.setDate(fin.getDate() + 1);

  return { desde: inicio.toISOString(), hasta: fin.toISOString() };
}

export interface AusenciasPanelProps {
  medico: Medico;
}

/**
 * Ausencias del médico: fechas en las que no estará disponible, para que recepción no programe
 * citas en esos periodos. Es de ADMIN porque es quien decide las altas de personal. Antes de
 * registrar avisa si ya hay citas: la agenda se pide por médico y rango, y un fallo se muestra.
 */
export function AusenciasPanel({ medico }: AusenciasPanelProps) {
  const [ausencias, setAusencias] = useState<AusenciaMedico[]>(() => listarAusencias(medico.id));
  const [form, setForm] = useState(formularioVacio);
  const [formError, setFormError] = useState<string | null>(null);

  // Aviso de solapamiento: el contrato solo expone la agenda POR médico, así que se pide el tramo
  // del formulario. Sin médico o con el rango invertido no se dispara ninguna petición.
  const medicoId = medico?.id || null;
  const rango = rangoIso(form.fechaInicio, form.fechaFin);
  const agenda = useAgendaDelMedico(medicoId, rango?.desde ?? null, rango?.hasta ?? null);

  // El backend ya acota el rango y el médico; solo quedan fuera las canceladas, que no ocupan
  // agenda aunque su inicio caiga dentro del periodo.
  const citasEnElRango = (agenda.data ?? []).filter((c) => c.estado !== 'CANCELADA');

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();

    const motivoFinal = form.motivo === OTRO_MOTIVO_DE_AUSENCIA ? form.motivoOtro.trim() : form.motivo;

    if (form.fechaFin < form.fechaInicio) {
      setFormError(MENSAJE_RANGO_INVERTIDO);
      return;
    }
    if (!motivoFinal) {
      setFormError(MENSAJE_MOTIVO_REQUERIDO);
      return;
    }

    setFormError(null);
    const nueva = crearAusencia(medico.id, {
      fechaInicio: form.fechaInicio,
      fechaFin: form.fechaFin,
      motivo: motivoFinal,
    });
    setAusencias((prev) => [...prev, nueva]);
    setForm(formularioVacio());
  };

  return (
    <div className="space-y-4 pt-4 border-t border-[#F1F5F9]">
      <p className="text-xs font-bold uppercase tracking-wider text-[#64748B]">
        Ausencias
      </p>

      {ausencias.length > 0 ? (
        <ul aria-label="Ausencias registradas" className="space-y-1.5">
          {ausencias.map((a) => (
            <li
              key={a.id}
              className="flex items-center gap-2 px-3 py-2 rounded-lg border border-[#E2E8F0] bg-[#F8FAFC] text-xs text-[#41484D]"
            >
              <CalendarOff className="w-3.5 h-3.5 text-[#64748B] shrink-0" />
              <span>
                <strong className="text-[#0B1C30]">
                  {a.fechaInicio === a.fechaFin ? a.fechaInicio : `${a.fechaInicio} – ${a.fechaFin}`}
                </strong>{' '}
                · {a.motivo}
              </span>
            </li>
          ))}
        </ul>
      ) : (
        <p className="text-xs text-[#94A3B8]">
          Este médico no tiene ausencias registradas.
        </p>
      )}

      <form onSubmit={handleSubmit} className="space-y-3">
        {formError && <Alert variant="error">{formError}</Alert>}

        {!medicoId && <Alert variant="info">{MENSAJE_SIN_MEDICO}</Alert>}
        {medicoId && !rango && <Alert variant="info">{MENSAJE_RANGO_INVALIDO}</Alert>}

        {agenda.isError && (
          <Alert variant="error" title="No se pudo comprobar si hay citas en el periodo">
            {mensajeDelBackend(agenda.error, MENSAJE_AGENDA_ILEGIBLE)}
          </Alert>
        )}

        {citasEnElRango.length > 0 && (
          <Alert variant="warning" title="Hay citas programadas en este periodo">
            {citasEnElRango.length === 1
              ? 'Hay 1 cita programada en este rango de fechas.'
              : `Hay ${citasEnElRango.length} citas programadas en este rango de fechas.`}{' '}
            Esta pantalla solo avisa: la ausencia se registra igual.
          </Alert>
        )}

        <div className="grid grid-cols-2 sm:grid-cols-3 gap-3 items-end">
          <Input
            label="Fecha de inicio"
            type="date"
            value={form.fechaInicio}
            onChange={(e) => setForm((f) => ({ ...f, fechaInicio: e.target.value }))}
            required
          />
          <Input
            label="Fecha de fin"
            type="date"
            value={form.fechaFin}
            onChange={(e) => setForm((f) => ({ ...f, fechaFin: e.target.value }))}
            required
          />
          <Select
            label="Motivo"
            value={form.motivo}
            onChange={(e) => setForm((f) => ({ ...f, motivo: e.target.value }))}
            options={MOTIVOS_DE_AUSENCIA}
          />
          {form.motivo === OTRO_MOTIVO_DE_AUSENCIA && (
            <div className="col-span-2 sm:col-span-3">
              <Input
                label="Especifica el motivo"
                placeholder="Ej. Trámite personal"
                value={form.motivoOtro}
                onChange={(e) => setForm((f) => ({ ...f, motivoOtro: e.target.value }))}
                required
              />
            </div>
          )}
        </div>

        <div className="flex justify-end">
          <Button type="submit" variant="primary" size="sm" leftIcon={<CalendarX2 className="w-3.5 h-3.5" />}>
            Registrar ausencia
          </Button>
        </div>
      </form>
    </div>
  );
}
