import { useState } from 'react';
import { Alert, Button, Card, CardContent } from '@/components/ui';
import { ChevronDown, ChevronUp, Loader2 } from 'lucide-react';
import { mensajeDelBackend } from '@/lib/apiError';
import { useActualizarHistoriaClinica, useHistoriaClinica } from './historiaClinica.queries';

const TEXTAREA_CLASS =
  'block w-full rounded-lg border border-[#CBD5E1] bg-white p-3 text-sm text-[#0B1C30] placeholder:text-[#94A3B8] focus:outline-none focus:border-[#088395] focus:ring-3 focus:ring-[#06B6D4]/15';

const MENSAJE_ERROR_CARGA =
  'No fue posible obtener los antecedentes del paciente. Revisa la conexión con el servicio e inténtalo de nuevo.';
const MENSAJE_ERROR_GUARDADO =
  'No fue posible guardar los antecedentes. Revisa la conexión con el servicio e inténtalo de nuevo.';

interface Seccion {
  clave: 'antecedentesHeredofamiliares' | 'antecedentesPersonalesPatologicos' | 'antecedentesPersonalesNoPatologicos';
  titulo: string;
  placeholder: string;
}

const SECCIONES: Seccion[] = [
  {
    clave: 'antecedentesHeredofamiliares',
    titulo: 'Antecedentes heredofamiliares',
    placeholder: 'Enfermedades de padres, hermanos, abuelos...',
  },
  {
    clave: 'antecedentesPersonalesPatologicos',
    titulo: 'Antecedentes personales patológicos',
    placeholder: 'Cirugías, alergias, enfermedades crónicas...',
  },
  {
    clave: 'antecedentesPersonalesNoPatologicos',
    titulo: 'Antecedentes personales no patológicos',
    placeholder: 'Tabaquismo, alcoholismo, actividad física...',
  },
];

function SeccionDeAntecedente({
  seccion,
  valorGuardado,
  puedeRegistrar,
  enviando,
  onGuardar,
}: {
  seccion: Seccion;
  valorGuardado: string | null;
  puedeRegistrar: boolean;
  enviando: boolean;
  onGuardar: (clave: Seccion['clave'], texto: string) => void;
}) {
  const [abierta, setAbierta] = useState(false);
  const [texto, setTexto] = useState(valorGuardado ?? '');

  const cambioSinGuardar = texto !== (valorGuardado ?? '');

  return (
    <div className="border border-[#E2E8F0] rounded-lg overflow-hidden">
      <button
        type="button"
        className="flex w-full items-center justify-between gap-2 px-3.5 py-2.5 text-left bg-[#F8FAFC] hover:bg-[#F1F5F9]"
        onClick={() => {
          // Al abrir, el textarea vuelve a partir del valor vigente: si quedó cerrado desde la
          // última edición de otro médico, no se pisa su texto con uno más viejo.
          if (!abierta) setTexto(valorGuardado ?? '');
          setAbierta((v) => !v);
        }}
      >
        <span className="text-xs font-bold text-[#0B1C30]">{seccion.titulo}</span>
        {abierta ? (
          <ChevronUp className="w-3.5 h-3.5 text-[#64748B] shrink-0" />
        ) : (
          <ChevronDown className="w-3.5 h-3.5 text-[#64748B] shrink-0" />
        )}
      </button>

      {abierta && (
        <div className="p-3 space-y-2">
          <textarea
            rows={4}
            className={TEXTAREA_CLASS}
            placeholder={seccion.placeholder}
            value={texto}
            disabled={!puedeRegistrar}
            onChange={(e) => setTexto(e.target.value)}
          />
          {puedeRegistrar && (
            <div className="flex justify-end">
              <Button
                variant="outline"
                size="sm"
                isLoading={enviando}
                disabled={!cambioSinGuardar}
                onClick={() => onGuardar(seccion.clave, texto)}
              >
                Guardar
              </Button>
            </div>
          )}
        </div>
      )}

      {!abierta && (
        <p className="px-3.5 py-2 text-xs text-[#64748B] line-clamp-1">
          {valorGuardado || 'Sin registrar.'}
        </p>
      )}
    </div>
  );
}

export interface HistoriaClinicaPanelProps {
  pacienteId: string;
  puedeRegistrar: boolean;
}

/**
 * Antecedentes del paciente: 3 secciones colapsables, cada una con su propio guardado.
 *
 * Cualquier MEDICO de la organización puede editarla, sin restricción de autoría (mismo criterio
 * que la lectura y la escritura de la receta): por eso no hay distinción de "autor" en la UI, solo
 * el texto vigente.
 */
export function HistoriaClinicaPanel({ pacienteId, puedeRegistrar }: HistoriaClinicaPanelProps) {
  const historia = useHistoriaClinica(pacienteId);
  const actualizar = useActualizarHistoriaClinica(pacienteId);
  const [errorDeGuardado, setErrorDeGuardado] = useState<string | null>(null);

  const guardar = async (clave: Seccion['clave'], texto: string) => {
    if (!historia.data) return;
    setErrorDeGuardado(null);
    try {
      await actualizar.mutateAsync({
        antecedentesHeredofamiliares: historia.data.antecedentesHeredofamiliares,
        antecedentesPersonalesPatologicos: historia.data.antecedentesPersonalesPatologicos,
        antecedentesPersonalesNoPatologicos: historia.data.antecedentesPersonalesNoPatologicos,
        [clave]: texto.trim() === '' ? null : texto,
      });
    } catch (err) {
      setErrorDeGuardado(mensajeDelBackend(err, MENSAJE_ERROR_GUARDADO));
    }
  };

  return (
    <Card>
      <CardContent className="p-4 space-y-3">
        <h3 className="text-sm font-bold text-[#0B1C30]">Antecedentes</h3>

        {historia.isLoading && (
          <div className="flex items-center justify-center py-6">
            <Loader2 className="w-4 h-4 animate-spin text-[#64748B]" />
          </div>
        )}

        {historia.isError && (
          <Alert variant="error" title="No se pudieron cargar los antecedentes">
            <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
              <span>{mensajeDelBackend(historia.error, MENSAJE_ERROR_CARGA)}</span>
              <Button variant="outline" size="sm" onClick={() => historia.refetch()}>
                Reintentar
              </Button>
            </div>
          </Alert>
        )}

        {errorDeGuardado && (
          <Alert variant="error" title="No se pudo guardar">
            {errorDeGuardado}
          </Alert>
        )}

        {historia.data && (
          <div className="space-y-2">
            {SECCIONES.map((seccion) => (
              <SeccionDeAntecedente
                key={seccion.clave}
                seccion={seccion}
                valorGuardado={historia.data[seccion.clave]}
                puedeRegistrar={puedeRegistrar}
                enviando={actualizar.isPending}
                onGuardar={guardar}
              />
            ))}
          </div>
        )}
      </CardContent>
    </Card>
  );
}
