import { useEffect, useState } from 'react';
import { Alert, Button, Input, Modal, Select } from '@/components/ui';
import { Search } from 'lucide-react';
import { useCie10Demo } from './expedienteDemo.queries';
import type { DiagnosticoDemoPayload } from './expedienteDemo.service';
import type { EstadoDiagnostico, TipoDiagnostico } from './expediente.types';

const TEXTAREA_CLASS =
  'block w-full rounded-lg border border-[#CBD5E1] bg-white p-3 text-sm text-[#0B1C30] placeholder:text-[#94A3B8] focus:outline-none focus:border-[#088395] focus:ring-3 focus:ring-[#06B6D4]/15';

const TIPOS_DIAGNOSTICO: TipoDiagnostico[] = ['PRINCIPAL', 'SECUNDARIO', 'PRESUNTIVO'];
const ESTADOS_DIAGNOSTICO: EstadoDiagnostico[] = ['ACTIVO', 'RESUELTO', 'CRONICO'];

export interface DiagnosticoFormModalProps {
  pacienteId: string;
  pacienteNombre: string;
  enviando: boolean;
  error: string | null;
  onCancelar: () => void;
  onGuardar: (payload: DiagnosticoDemoPayload) => void;
}

/**
 * Alta de diagnóstico — **demostración**.
 *
 * Depende del catálogo CIE-10 simulado, que no tiene backend: el formulario se declara como vista
 * de demostración y no comparte datos con la nota de consulta.
 */
export function DiagnosticoFormModal({
  pacienteId,
  pacienteNombre,
  enviando,
  error,
  onCancelar,
  onGuardar,
}: DiagnosticoFormModalProps) {
  const [codigo, setCodigo] = useState('');
  const [descripcionCie10, setDescripcionCie10] = useState('');
  const [descripcion, setDescripcion] = useState('');
  const [tipo, setTipo] = useState<TipoDiagnostico>('PRINCIPAL');
  const [estado, setEstado] = useState<EstadoDiagnostico>('ACTIVO');
  const [fecha, setFecha] = useState(new Date().toISOString().slice(0, 10));
  const [termino, setTermino] = useState('');
  const [terminoEstable, setTerminoEstable] = useState('');

  // La búsqueda se estabiliza antes de pedirla: el catálogo simulado no necesita una petición por
  // pulsación y la lista de resultados se lee mejor sin parpadeos.
  useEffect(() => {
    const temporizador = setTimeout(() => setTerminoEstable(termino.trim()), 250);
    return () => clearTimeout(temporizador);
  }, [termino]);

  const catalogo = useCie10Demo(terminoEstable);
  const resultados = catalogo.data ?? [];

  const puedeGuardar = codigo !== '' && descripcion.trim() !== '';

  return (
    <Modal
      isOpen
      onClose={onCancelar}
      title="Nuevo diagnóstico"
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
            codigo_cie10: codigo,
            descripcion_cie10: descripcionCie10 || null,
            descripcion,
            tipo,
            estado,
            fecha_diagnostico: fecha || null,
          });
        }}
      >
        <div className="relative">
          <Input
            label="Buscar en catálogo CIE-10"
            placeholder="Código o descripción..."
            value={termino}
            onChange={(e) => setTermino(e.target.value)}
            leftIcon={<Search className="w-4 h-4" />}
          />
          {resultados.length > 0 && (
            <ul className="absolute z-10 mt-1 w-full max-h-48 overflow-y-auto rounded-lg border border-[#E2E8F0] bg-white shadow-lg">
              {resultados.map((r) => (
                <li key={r.codigo}>
                  <button
                    type="button"
                    className="w-full text-left px-3 py-2 text-xs hover:bg-[#F1F5F9]"
                    onClick={() => {
                      setCodigo(r.codigo);
                      setDescripcionCie10(r.descripcion);
                      setTermino('');
                    }}
                  >
                    <span className="font-mono font-semibold text-[#0A4D68]">{r.codigo}</span>{' '}
                    {r.descripcion}
                  </button>
                </li>
              ))}
            </ul>
          )}
        </div>

        {codigo && (
          <p className="text-xs text-[#64748B]">
            Seleccionado: <span className="font-mono text-[#0A4D68]">{codigo}</span>
            {descripcionCie10 && ` — ${descripcionCie10}`}
          </p>
        )}

        <div>
          <label
            htmlFor="descripcion-clinica"
            className="block text-xs font-semibold text-[#0B1C30] uppercase tracking-wider mb-1.5"
          >
            Descripción clínica <span className="text-[#E11D48]">*</span>
          </label>
          <textarea
            id="descripcion-clinica"
            rows={2}
            className={TEXTAREA_CLASS}
            value={descripcion}
            onChange={(e) => setDescripcion(e.target.value)}
            required
          />
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
          <Select
            label="Tipo"
            value={tipo}
            onChange={(e) => setTipo(e.target.value as TipoDiagnostico)}
            options={TIPOS_DIAGNOSTICO.map((t) => ({ value: t, label: t }))}
          />
          <Select
            label="Estado"
            value={estado}
            onChange={(e) => setEstado(e.target.value as EstadoDiagnostico)}
            options={ESTADOS_DIAGNOSTICO.map((e) => ({ value: e, label: e }))}
          />
          <Input
            label="Fecha"
            type="date"
            value={fecha}
            onChange={(e) => setFecha(e.target.value)}
          />
        </div>

        {error && (
          <Alert variant="error" title="No se pudo registrar el diagnóstico">
            {error}
          </Alert>
        )}

        <div className="flex justify-end gap-2 pt-4 border-t border-[#F1F5F9]">
          <Button type="button" variant="outline" onClick={onCancelar}>
            Cancelar
          </Button>
          <Button type="submit" variant="primary" isLoading={enviando} disabled={!puedeGuardar}>
            Registrar diagnóstico
          </Button>
        </div>
      </form>
    </Modal>
  );
}
