import { useMemo, useState } from 'react';
import { Alert, Input } from '@/components/ui';
import { Search } from 'lucide-react';
import { mensajeDelBackend } from '@/lib/apiError';
import { useCerrarNota, useCorregirNota, useNotasDelPaciente } from './expediente.queries';
import type { NotaConsulta } from './expediente.types';
import type { RangoDeFechas } from './rangosDeFecha';
import { agruparNotas } from './agruparNotas';
import { NotaCard } from './NotaCard';
import { EstadoDeLasNotas } from './EstadoDeLasNotas';
import { CorreccionModal } from './CorreccionModal';

const MENSAJE_ERROR_CIERRE =
  'No fue posible cerrar la nota. Revisa la conexión con el servicio e inténtalo de nuevo.';
const MENSAJE_ERROR_CORRECCION =
  'No fue posible guardar la corrección. Revisa la conexión con el servicio e inténtalo de nuevo.';

/** Una nota coincide con el término si aparece en su contenido, su diagnóstico, su tratamiento o
 *  el año de su alta: el buscador es puramente de cliente, sobre lo que ya se cargó del tramo. */
function coincide(nota: NotaConsulta, termino: string): boolean {
  const año = new Date(nota.createdAt).getFullYear().toString();
  const campos = [nota.contenido, nota.diagnosticoTexto, nota.tratamiento, año];
  return campos.some((campo) => campo?.toLowerCase().includes(termino));
}

export interface ConsultasAnterioresTabProps {
  pacienteId: string;
  pacienteNombre: string;
  puedeRegistrar: boolean;
  /** Médico de la sesión; null cuando no la hay, y entonces no se filtra por autoría. */
  medicoDeLaSesion: string | null;
  rango: RangoDeFechas;
}

/** Historial de notas del paciente, con corrección de la original cerrada y un buscador simple. */
export function ConsultasAnterioresTab({
  pacienteId,
  pacienteNombre,
  puedeRegistrar,
  medicoDeLaSesion,
  rango,
}: ConsultasAnterioresTabProps) {
  const historial = useNotasDelPaciente(pacienteId, rango.desde, rango.hasta);
  const cerrar = useCerrarNota();
  const corregir = useCorregirNota();

  const [termino, setTermino] = useState('');
  const [corrigiendo, setCorrigiendo] = useState<NotaConsulta | null>(null);
  const [errorDeAccion, setErrorDeAccion] = useState<string | null>(null);
  const [errorDeCierre, setErrorDeCierre] = useState<string | null>(null);
  const [aviso, setAviso] = useState<string | null>(null);

  const terminoLimpio = termino.trim().toLowerCase();
  const notasFiltradas = useMemo(() => {
    const notas = historial.data ?? [];
    return terminoLimpio === '' ? notas : notas.filter((nota) => coincide(nota, terminoLimpio));
  }, [historial.data, terminoLimpio]);

  const { originales, correccionesDe } = useMemo(() => agruparNotas(notasFiltradas), [notasFiltradas]);

  const cerrarNota = async (nota: NotaConsulta) => {
    setErrorDeCierre(null);
    try {
      await cerrar.mutateAsync(nota.id);
      setAviso('Nota cerrada.');
    } catch (err) {
      setErrorDeCierre(mensajeDelBackend(err, MENSAJE_ERROR_CIERRE));
    }
  };

  const guardarCorreccion = async (contenido: string) => {
    if (!corrigiendo) return;
    setErrorDeAccion(null);
    try {
      await corregir.mutateAsync({ id: corrigiendo.id, payload: { contenido } });
      setAviso('Corrección registrada correctamente.');
      setCorrigiendo(null);
    } catch (err) {
      setErrorDeAccion(mensajeDelBackend(err, MENSAJE_ERROR_CORRECCION));
    }
  };

  const cerrandoId = cerrar.isPending ? (cerrar.variables ?? null) : null;

  return (
    <div className="space-y-3">
      <Input
        placeholder="Buscar por diagnóstico, tratamiento, contenido o año..."
        value={termino}
        onChange={(e) => setTermino(e.target.value)}
        leftIcon={<Search className="w-4 h-4" />}
      />

      {aviso && (
        <Alert variant="success" title="Notificación">
          {aviso}
        </Alert>
      )}

      {errorDeCierre && (
        <Alert variant="error" title="No se pudo cerrar la nota">
          {errorDeCierre}
        </Alert>
      )}

      <EstadoDeLasNotas
        cargando={historial.isLoading}
        hayError={historial.isError}
        error={historial.error}
        vacio={originales.length === 0}
        onReintentar={() => historial.refetch()}
      >
        {originales.map((nota) => (
          <NotaCard
            key={nota.id}
            nota={nota}
            correcciones={correccionesDe(nota.id)}
            puedeRegistrar={puedeRegistrar}
            medicoDeLaSesion={medicoDeLaSesion}
            cerrandoId={cerrandoId}
            onCerrar={cerrarNota}
            onCorregir={setCorrigiendo}
          />
        ))}
      </EstadoDeLasNotas>

      {corrigiendo && (
        <CorreccionModal
          pacienteNombre={pacienteNombre}
          enviando={corregir.isPending}
          error={errorDeAccion}
          onCancelar={() => {
            setCorrigiendo(null);
            setErrorDeAccion(null);
          }}
          onGuardar={guardarCorreccion}
        />
      )}
    </div>
  );
}
