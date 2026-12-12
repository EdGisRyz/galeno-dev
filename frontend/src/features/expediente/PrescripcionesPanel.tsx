import { useState } from 'react';
import { Alert, Button } from '@/components/ui';
import { Plus, RefreshCw } from 'lucide-react';
import { mensajeDelBackend } from '@/lib/apiError';
import { descargarRecetaPdf } from '@/lib/pdf/expedientePdf';
import type { Medico } from '@/features/medicos/medicos.types';
import type { Organizacion } from '@/features/organizaciones/organizaciones.types';
import type { Paciente } from '@/features/pacientes/pacientes.types';
import type { Prescription } from '@/types/futuro.types';
import { AvisoDeDemostracion } from './AvisoDeDemostracion';
import {
  useCrearPrescripcionDemo,
  useDiagnosticosDemo,
  usePrescripcionesDemo,
  useSuspenderPrescripcionDemo,
} from './expedienteDemo.queries';
import type { PrescripcionDemoPayload } from './expedienteDemo.service';
import { PrescripcionFormModal } from './PrescripcionFormModal';
import { TablaDePrescripciones } from './TablaDePrescripciones';

const MENSAJE_ERROR_DEMO =
  'No fue posible obtener las prescripciones de demostración. Revisa la conexión con el servicio e inténtalo de nuevo.';

export interface PrescripcionesPanelProps {
  paciente: Paciente;
  puedeRegistrar: boolean;
  medicoId: string | null;
  organizacion: Organizacion | null;
  medicosPorId: Map<string, Medico>;
}

/**
 * Pestaña de prescripciones y recetas — **demostración**.
 *
 * Comparte la naturaleza del resto de la demo: no hay contrato, los datos salen del mock y el
 * aviso lo dice. Su consulta es independiente de la nota real y de los diagnósticos.
 */
export function PrescripcionesPanel({
  paciente,
  puedeRegistrar,
  medicoId,
  organizacion,
  medicosPorId,
}: PrescripcionesPanelProps) {
  const prescripciones = usePrescripcionesDemo(paciente.id);
  // La receta impresa incluye el diagnóstico de la consulta: es la misma lectura cacheada que usa
  // su pestaña, así que no añade una petición al abrir esta.
  const diagnosticos = useDiagnosticosDemo(paciente.id);
  const crear = useCrearPrescripcionDemo(paciente.id);
  const suspender = useSuspenderPrescripcionDemo(paciente.id);

  const [creando, setCreando] = useState(false);
  const [errorDeGuardado, setErrorDeGuardado] = useState<string | null>(null);
  const [aviso, setAviso] = useState<string | null>(null);

  const guardar = async (payload: PrescripcionDemoPayload) => {
    setErrorDeGuardado(null);
    try {
      await crear.mutateAsync(payload);
      setCreando(false);
      setAviso('Prescripción registrada correctamente.');
    } catch (err) {
      setErrorDeGuardado(mensajeDelBackend(err, MENSAJE_ERROR_DEMO));
    }
  };

  const suspenderPrescripcion = async (prescripcion: Prescription) => {
    setErrorDeGuardado(null);
    try {
      await suspender.mutateAsync(prescripcion.id);
      setAviso('Prescripción suspendida.');
    } catch (err) {
      setErrorDeGuardado(mensajeDelBackend(err, MENSAJE_ERROR_DEMO));
    }
  };

  const descargarReceta = (prescripcion: Prescription) => {
    if (!organizacion) return;
    descargarRecetaPdf({
      organizacion,
      medico: medicosPorId.get(prescripcion.medico_id),
      paciente,
      prescripcion,
      diagnosticos: diagnosticos.data ?? [],
    });
  };

  const lista = prescripciones.data ?? [];

  return (
    <div className="space-y-3">
      <AvisoDeDemostracion>
        Las prescripciones y sus recetas son datos de prueba: el backend todavía no las expone. La
        pestaña de notas de consulta sí trabaja con el expediente real.
      </AvisoDeDemostracion>

      {aviso && (
        <Alert variant="success" title="Notificación">
          {aviso}
        </Alert>
      )}

      {errorDeGuardado && (
        <Alert variant="error" title="No se pudo completar la acción">
          {errorDeGuardado}
        </Alert>
      )}

      {puedeRegistrar && (
        <div className="flex justify-end">
          <Button
            variant="primary"
            size="sm"
            onClick={() => {
              setErrorDeGuardado(null);
              setCreando(true);
            }}
            leftIcon={<Plus className="w-4 h-4 text-[#88BDDC]" />}
          >
            Nueva prescripción
          </Button>
        </div>
      )}

      {prescripciones.isError ? (
        <Alert variant="error" title="No se pudieron cargar las prescripciones">
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
            <span>{mensajeDelBackend(prescripciones.error, MENSAJE_ERROR_DEMO)}</span>
            <Button
              variant="outline"
              size="sm"
              onClick={() => prescripciones.refetch()}
              leftIcon={<RefreshCw className="w-3.5 h-3.5" />}
            >
              Reintentar
            </Button>
          </div>
        </Alert>
      ) : (
        <TablaDePrescripciones
          prescripciones={lista}
          cargando={prescripciones.isLoading}
          puedeRegistrar={puedeRegistrar}
          hayOrganizacion={organizacion !== null}
          medicosPorId={medicosPorId}
          suspendiendoId={suspender.isPending ? (suspender.variables ?? null) : null}
          onDescargarReceta={descargarReceta}
          onSuspender={suspenderPrescripcion}
        />
      )}

      {creando && (
        <PrescripcionFormModal
          pacienteId={paciente.id}
          pacienteNombre={paciente.nombre}
          medicoId={medicoId}
          enviando={crear.isPending}
          error={errorDeGuardado}
          onCancelar={() => {
            setCreando(false);
            setErrorDeGuardado(null);
          }}
          onGuardar={guardar}
        />
      )}
    </div>
  );
}
