import { useMemo, useState } from 'react';
import { Alert, Button } from '@/components/ui';
import { Plus } from 'lucide-react';
import { mensajeDelBackend } from '@/lib/apiError';
import type { Cita } from '@/features/citas/citas.types';
import {
  useActualizarNota,
  useCerrarNota,
  useCorregirNota,
  useCrearNota,
  useNotasDelPaciente,
} from './expediente.queries';
import type { NotaConsulta } from './expediente.types';
import type { RangoDeFechas } from './rangosDeFecha';
import { agruparNotas } from './agruparNotas';
import { NotaCard } from './NotaCard';
import { EstadoDeLasNotas } from './EstadoDeLasNotas';
import { ModalesDeNota } from './ModalesDeNota';

const MENSAJE_ERROR_GUARDADO =
  'No fue posible guardar la nota. Revisa la conexión con el servicio e inténtalo de nuevo.';
const MENSAJE_ERROR_CIERRE =
  'No fue posible cerrar la nota. Revisa la conexión con el servicio e inténtalo de nuevo.';
const MENSAJE_SIN_CITA_ATENDIDA =
  'No hay una cita atendida de este paciente para documentar. Marca la atención en la agenda y vuelve a esta pantalla.';
const MENSAJE_ERROR_CITAS =
  'No fue posible consultar las citas atendidas de este paciente: sin ellas no se puede escribir la nota.';

export interface NotasPanelProps {
  pacienteId: string;
  pacienteNombre: string;
  puedeRegistrar: boolean;
  /** Citas ya atendidas del paciente: el ancla de `POST /citas/{citaId}/notas`. */
  citasAtendidas: Cita[];
  /** Tramo del historial, calculado por la página para que la clave no cambie por render. */
  rango: RangoDeFechas;
  nombreDelAutor: (autorId: string) => string;
  /** La lectura de la agenda falló: sin ella no hay cita donde escribir. */
  errorDeCitas?: boolean;
}

/**
 * Pestaña de la nota de consulta: la única parte del expediente con backend.
 *
 * Toda la escritura pasa por el servicio del contrato (`expediente.service.ts`): el alta por la
 * cita atendida, la edición solo del borrador, el cierre idempotente y la corrección como fila
 * nueva sobre la original cerrada. Un rechazo del backend se muestra con **su** mensaje, porque es
 * el que dice qué corregir; el texto propio de la pantalla queda para cuando no viene ninguno.
 */
export function NotasPanel({
  pacienteId,
  pacienteNombre,
  puedeRegistrar,
  citasAtendidas,
  rango,
  nombreDelAutor,
  errorDeCitas = false,
}: NotasPanelProps) {
  const historial = useNotasDelPaciente(pacienteId, rango.desde, rango.hasta);

  // La cita del alta es estado de la pantalla y no del hook: `useCrearNota` recibe el id elegido en
  // el formulario, que con una sola cita atendida viene preseleccionado.
  const [citaElegida, setCitaElegida] = useState<string | null>(null);
  const citaDelAlta = citaElegida ?? citasAtendidas[0]?.id ?? null;
  const crear = useCrearNota(citaDelAlta);

  const actualizar = useActualizarNota();
  const cerrar = useCerrarNota();
  const corregir = useCorregirNota();

  const [creando, setCreando] = useState(false);
  const [editando, setEditando] = useState<NotaConsulta | null>(null);
  const [corrigiendo, setCorrigiendo] = useState<NotaConsulta | null>(null);
  const [errorDeAccion, setErrorDeAccion] = useState<string | null>(null);
  const [errorDeCierre, setErrorDeCierre] = useState<string | null>(null);
  const [aviso, setAviso] = useState<string | null>(null);

  const { originales, correccionesDe } = useMemo(
    () => agruparNotas(historial.data ?? []),
    [historial.data],
  );

  const abrirAlta = () => {
    setErrorDeAccion(null);
    setCreando(true);
  };

  const abrirEdicion = (nota: NotaConsulta) => {
    setErrorDeAccion(null);
    setEditando(nota);
  };

  const abrirCorreccion = (nota: NotaConsulta) => {
    setErrorDeAccion(null);
    setCorrigiendo(nota);
  };

  const guardar = async (contenido: string) => {
    setErrorDeAccion(null);
    try {
      if (editando) {
        await actualizar.mutateAsync({ id: editando.id, payload: { contenido } });
        setAviso('Nota actualizada correctamente.');
        setEditando(null);
      } else {
        await crear.mutateAsync({ contenido });
        setAviso('Nota registrada correctamente.');
        setCreando(false);
      }
    } catch (err) {
      setErrorDeAccion(mensajeDelBackend(err, MENSAJE_ERROR_GUARDADO));
    }
  };

  /**
   * Cierre idempotente: el backend responde 200 también cuando la nota ya estaba cerrada, así que
   * un reintento no es un error y la pantalla no lo pinta como tal.
   */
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
      setErrorDeAccion(mensajeDelBackend(err, MENSAJE_ERROR_GUARDADO));
    }
  };

  const cerrandoId = cerrar.isPending ? (cerrar.variables ?? null) : null;

  return (
    <div className="space-y-3">
      <div className="flex items-center justify-between">
        <h3 className="text-sm font-bold text-[#0B1C30]">Notas de consulta</h3>
        {puedeRegistrar && (
          <Button
            variant="primary"
            size="sm"
            onClick={abrirAlta}
            disabled={citaDelAlta === null}
            leftIcon={<Plus className="w-4 h-4 text-[#88BDDC]" />}
          >
            Nueva nota
          </Button>
        )}
      </div>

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

      {errorDeCitas && (
        <Alert variant="warning" title="Sin citas atendidas disponibles">
          {MENSAJE_ERROR_CITAS}
        </Alert>
      )}

      {puedeRegistrar && !errorDeCitas && citaDelAlta === null && (
        <p className="text-xs text-[#B45309]">{MENSAJE_SIN_CITA_ATENDIDA}</p>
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
            cerrandoId={cerrandoId}
            nombreDelAutor={nombreDelAutor}
            onEditar={abrirEdicion}
            onCerrar={cerrarNota}
            onCorregir={abrirCorreccion}
          />
        ))}
      </EstadoDeLasNotas>

      <ModalesDeNota
        pacienteNombre={pacienteNombre}
        citasAtendidas={citasAtendidas}
        citaDelAlta={citaDelAlta}
        creando={creando}
        editando={editando}
        corrigiendo={corrigiendo}
        enviandoAlta={crear.isPending}
        enviandoEdicion={actualizar.isPending}
        enviandoCorreccion={corregir.isPending}
        error={errorDeAccion}
        onCambiarCita={setCitaElegida}
        onCancelar={() => {
          setCreando(false);
          setEditando(null);
          setCorrigiendo(null);
          setErrorDeAccion(null);
        }}
        onGuardar={guardar}
        onGuardarCorreccion={guardarCorreccion}
      />
    </div>
  );
}
