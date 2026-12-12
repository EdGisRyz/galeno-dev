import { useState } from 'react';
import { Alert, Button, Modal, Select } from '@/components/ui';
import type { Cita } from '@/features/citas/citas.types';

const TEXTAREA_CLASS =
  'block w-full rounded-lg border border-[#CBD5E1] bg-white p-3 text-sm text-[#0B1C30] placeholder:text-[#94A3B8] focus:outline-none focus:border-[#088395] focus:ring-3 focus:ring-[#06B6D4]/15';

export interface NotaFormModalProps {
  /** El alta escribe en una cita atendida; la edición solo cambia el texto del borrador. */
  modo: 'alta' | 'edicion';
  pacienteNombre: string;
  contenidoInicial: string;
  citasAtendidas: Cita[];
  citaIdInicial: string | null;
  /** La cita es estado del panel: el hook del alta se enlaza a ella y debe verla antes de enviar. */
  onCambiarCita: (citaId: string) => void;
  enviando: boolean;
  /** Mensaje del backend tal cual (`ErrorResponse.mensaje`). */
  error: string | null;
  onCancelar: () => void;
  onGuardar: (contenido: string, citaId: string | null) => void;
}

const fechaDeLaCita = (iso: string) => new Date(iso).toLocaleString('es-MX');

/**
 * Editor de la nota de consulta: texto libre, sin secciones SOAP.
 *
 * En el alta la cita es un campo más —el contrato cuelga la nota de la cita atendida—, y se ofrece
 * la lista de las que la sesión ya tiene cargadas; con una sola, viene elegida. Al editar no se
 * toca: `PUT /notas/{id}` solo cambia el contenido.
 */
export function NotaFormModal({
  modo,
  pacienteNombre,
  contenidoInicial,
  citasAtendidas,
  citaIdInicial,
  onCambiarCita,
  enviando,
  error,
  onCancelar,
  onGuardar,
}: NotaFormModalProps) {
  const [contenido, setContenido] = useState(contenidoInicial);

  const esAlta = modo === 'alta';
  const puedeGuardar = contenido.trim() !== '' && (!esAlta || citaIdInicial !== null);

  return (
    <Modal
      isOpen
      onClose={onCancelar}
      title={esAlta ? 'Nueva nota' : 'Editar nota'}
      description={`Paciente: ${pacienteNombre}`}
      maxWidth="lg"
    >
      <form
        className="space-y-4"
        onSubmit={(e) => {
          e.preventDefault();
          if (!puedeGuardar) return;
          onGuardar(contenido, citaIdInicial);
        }}
      >
        {esAlta && (
          <Select
            label="Cita atendida"
            value={citaIdInicial ?? ''}
            onChange={(e) => onCambiarCita(e.target.value)}
            options={citasAtendidas.map((cita) => ({
              value: cita.id,
              label: fechaDeLaCita(cita.fechaHora),
            }))}
            placeholder="Selecciona la cita..."
            required
          />
        )}

        <div>
          <label
            htmlFor="contenido-de-la-consulta"
            className="block text-xs font-semibold text-[#0B1C30] uppercase tracking-wider mb-1.5"
          >
            Contenido de la consulta <span className="text-[#E11D48]">*</span>
          </label>
          <textarea
            id="contenido-de-la-consulta"
            rows={6}
            className={TEXTAREA_CLASS}
            placeholder="Motivo, hallazgos, indicaciones..."
            value={contenido}
            onChange={(e) => setContenido(e.target.value)}
            required
          />
        </div>

        {error && (
          <Alert variant="error" title="No se pudo guardar la nota">
            {error}
          </Alert>
        )}

        <div className="flex justify-end gap-2 pt-4 border-t border-[#F1F5F9]">
          <Button type="button" variant="outline" onClick={onCancelar}>
            Cancelar
          </Button>
          <Button type="submit" variant="primary" isLoading={enviando} disabled={!puedeGuardar}>
            {esAlta ? 'Registrar nota' : 'Guardar nota'}
          </Button>
        </div>
      </form>
    </Modal>
  );
}
