import { useState } from 'react';
import { Alert, Button, Input, Modal } from '@/components/ui';
import type { PrescripcionDemoPayload } from './expedienteDemo.service';

const TEXTAREA_CLASS =
  'block w-full rounded-lg border border-[#CBD5E1] bg-white p-3 text-sm text-[#0B1C30] placeholder:text-[#94A3B8] focus:outline-none focus:border-[#088395] focus:ring-3 focus:ring-[#06B6D4]/15';

export interface PrescripcionFormModalProps {
  pacienteId: string;
  pacienteNombre: string;
  medicoId: string | null;
  enviando: boolean;
  error: string | null;
  onCancelar: () => void;
  onGuardar: (payload: PrescripcionDemoPayload) => void;
}

/** Alta de prescripción — **demostración**: sin backend, servida por el mock de desarrollo. */
export function PrescripcionFormModal({
  pacienteId,
  pacienteNombre,
  medicoId,
  enviando,
  error,
  onCancelar,
  onGuardar,
}: PrescripcionFormModalProps) {
  const [medicamento, setMedicamento] = useState('');
  const [nombreComercial, setNombreComercial] = useState('');
  const [dosis, setDosis] = useState('');
  const [viaAdministracion, setViaAdministracion] = useState('');
  const [frecuencia, setFrecuencia] = useState('');
  const [duracion, setDuracion] = useState('');
  const [instrucciones, setInstrucciones] = useState('');

  const puedeGuardar =
    medicamento.trim() !== '' && dosis.trim() !== '' && frecuencia.trim() !== '' && duracion.trim() !== '';

  return (
    <Modal
      isOpen
      onClose={onCancelar}
      title="Nueva prescripción"
      description={`Paciente: ${pacienteNombre}. Vista de demostración: sin backend.`}
      maxWidth="md"
    >
      <form
        className="space-y-4"
        onSubmit={(e) => {
          e.preventDefault();
          if (!puedeGuardar) return;
          onGuardar({
            paciente_id: pacienteId,
            medico_id: medicoId,
            medicamento,
            nombre_comercial: nombreComercial || null,
            dosis,
            via_administracion: viaAdministracion || null,
            frecuencia,
            duracion,
            instrucciones: instrucciones || null,
          });
        }}
      >
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
          <Input
            label="Medicamento"
            value={medicamento}
            onChange={(e) => setMedicamento(e.target.value)}
            required
          />
          <Input
            label="Nombre comercial"
            value={nombreComercial}
            onChange={(e) => setNombreComercial(e.target.value)}
          />
          <Input
            label="Dosis"
            placeholder="500 mg"
            value={dosis}
            onChange={(e) => setDosis(e.target.value)}
            required
          />
          <Input
            label="Vía de administración"
            placeholder="Oral"
            value={viaAdministracion}
            onChange={(e) => setViaAdministracion(e.target.value)}
          />
          <Input
            label="Frecuencia"
            placeholder="Cada 8 horas"
            value={frecuencia}
            onChange={(e) => setFrecuencia(e.target.value)}
            required
          />
          <Input
            label="Duración"
            placeholder="3 días"
            value={duracion}
            onChange={(e) => setDuracion(e.target.value)}
            required
          />
        </div>
        <div>
          <label
            htmlFor="instrucciones-de-la-receta"
            className="block text-xs font-semibold text-[#0B1C30] uppercase tracking-wider mb-1.5"
          >
            Instrucciones
          </label>
          <textarea
            id="instrucciones-de-la-receta"
            rows={2}
            className={TEXTAREA_CLASS}
            value={instrucciones}
            onChange={(e) => setInstrucciones(e.target.value)}
          />
        </div>

        {error && (
          <Alert variant="error" title="No se pudo registrar la prescripción">
            {error}
          </Alert>
        )}

        <div className="flex justify-end gap-2 pt-4 border-t border-[#F1F5F9]">
          <Button type="button" variant="outline" onClick={onCancelar}>
            Cancelar
          </Button>
          <Button type="submit" variant="primary" isLoading={enviando} disabled={!puedeGuardar}>
            Registrar prescripción
          </Button>
        </div>
      </form>
    </Modal>
  );
}
