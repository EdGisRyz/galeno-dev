import { useEffect, useState } from 'react';
import { Alert, Button, Input, Select } from '@/components/ui';
import { CalendarOff, CalendarX2 } from 'lucide-react';
import { api } from '@/lib/axios';
import { fechaLocal } from '@/lib/fechaLocal';
import type { Cita } from '@/features/citas/citas.types';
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

function formularioVacio() {
  const hoy = fechaLocal(new Date());
  return { fechaInicio: hoy, fechaFin: hoy, motivo: MOTIVOS_DE_AUSENCIA[0].value, motivoOtro: '' };
}

/** `true` si el rango `[inicio, fin]` de la ausencia (fechas, sin hora) incluye la fecha de `iso`. */
function citaDentroDelRango(iso: string, fechaInicio: string, fechaFin: string): boolean {
  const fecha = fechaLocal(new Date(iso));
  return fecha >= fechaInicio && fecha <= fechaFin;
}

export interface AusenciasPanelProps {
  medico: Medico;
}

/**
 * Ausencias del médico (H18): fechas en las que no estará disponible, para que recepción no
 * programe citas en esos periodos. Es de ADMIN —a diferencia de los horarios, que el propio
 * médico también puede gestionar—, porque es quien decide altas de personal.
 *
 * Citas es un mock sin contrato real (igual que el resto de la Agenda), así que la advertencia de
 * "ya hay citas en este periodo" lee del mismo `/citas` que consume `AgendaPage`, filtrado del
 * lado del cliente: no bloquea el registro, solo avisa, tal como pide el criterio de aceptación.
 */
export function AusenciasPanel({ medico }: AusenciasPanelProps) {
  const [ausencias, setAusencias] = useState<AusenciaMedico[]>(() => listarAusencias(medico.id));
  const [citas, setCitas] = useState<Cita[]>([]);
  const [form, setForm] = useState(formularioVacio);
  const [formError, setFormError] = useState<string | null>(null);

  useEffect(() => {
    let cancelado = false;
    api
      .get<Cita[]>('/citas')
      .then((res) => {
        if (!cancelado) setCitas(res.data);
      })
      .catch(() => {
        // Es solo la advertencia de solapamiento: si no se puede consultar, el registro de la
        // ausencia sigue funcionando, simplemente sin ese aviso.
      });
    return () => {
      cancelado = true;
    };
  }, []);

  const citasEnElRango = citas.filter(
    (c) =>
      c.medico_id === medico.id &&
      c.estado !== 'CANCELADA' &&
      citaDentroDelRango(c.fecha_hora, form.fechaInicio, form.fechaFin),
  );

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
