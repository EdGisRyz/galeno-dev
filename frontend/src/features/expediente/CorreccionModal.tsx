import { useState } from 'react';
import { Alert, Button, Modal } from '@/components/ui';

const TEXTAREA_CLASS =
  'block w-full rounded-lg border border-[#CBD5E1] bg-white p-3 text-sm text-[#0B1C30] placeholder:text-[#94A3B8] focus:outline-none focus:border-[#088395] focus:ring-3 focus:ring-[#06B6D4]/15';

export interface CorreccionModalProps {
  pacienteNombre: string;
  enviando: boolean;
  error: string | null;
  onCancelar: () => void;
  onGuardar: (contenido: string) => void;
}

/**
 * Corrección de una nota cerrada.
 *
 * No edita la original: `POST /notas/{id}/correcciones` crea una fila nueva enlazada por
 * `correccionDe`, y por eso aquí solo se pide el texto, sin reabrir lo ya cerrado.
 */
export function CorreccionModal({
  pacienteNombre,
  enviando,
  error,
  onCancelar,
  onGuardar,
}: CorreccionModalProps) {
  const [contenido, setContenido] = useState('');

  return (
    <Modal
      isOpen
      onClose={onCancelar}
      title="Agregar corrección"
      description={`Paciente: ${pacienteNombre}. La nota cerrada no se reescribe: la corrección es un registro nuevo enlazado a ella.`}
      maxWidth="sm"
    >
      <form
        className="space-y-4"
        onSubmit={(e) => {
          e.preventDefault();
          if (contenido.trim() === '') return;
          onGuardar(contenido);
        }}
      >
        <div>
          <label
            htmlFor="contenido-de-la-correccion"
            className="block text-xs font-semibold text-[#0B1C30] uppercase tracking-wider mb-1.5"
          >
            Contenido de la corrección <span className="text-[#E11D48]">*</span>
          </label>
          <textarea
            id="contenido-de-la-correccion"
            rows={4}
            className={TEXTAREA_CLASS}
            placeholder="Qué se enmienda y por qué..."
            value={contenido}
            onChange={(e) => setContenido(e.target.value)}
            required
          />
        </div>

        {error && (
          <Alert variant="error" title="No se pudo registrar la corrección">
            {error}
          </Alert>
        )}

        <div className="flex justify-end gap-2 pt-4 border-t border-[#F1F5F9]">
          <Button type="button" variant="outline" onClick={onCancelar}>
            Cancelar
          </Button>
          <Button type="submit" variant="primary" isLoading={enviando}>
            Agregar corrección
          </Button>
        </div>
      </form>
    </Modal>
  );
}
