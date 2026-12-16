import { useEffect, useRef } from 'react';
import { Alert, Button } from '@/components/ui';
import { mensajeDelBackend } from '@/lib/apiError';
import { descargarExpedientePdf } from '@/lib/pdf/expedientePdf';
import type { Organizacion } from '@/features/organizaciones/organizaciones.types';
import type { Paciente } from '@/features/pacientes/pacientes.types';
import { useNotasDelPaciente } from './expediente.queries';
import { useHistoriaClinica } from './historiaClinica.queries';
import type { RangoDeFechas } from './rangosDeFecha';

export interface ExportarExpedienteProps {
  paciente: Paciente;
  organizacion: Organizacion;
  rango: RangoDeFechas;
  /** Se llama al terminar (documento descargado o error mostrado) para cerrar esta preparación. */
  onTerminar: () => void;
}

const MENSAJE_ERROR_PDF =
  'No fue posible preparar el expediente. Revisa la conexión con el servicio e inténtalo de nuevo.';

/**
 * Preparación perezosa del expediente en PDF.
 *
 * El documento imprime las notas del contrato real, con sus signos vitales, diagnóstico y
 * tratamiento ya incluidos en cada una, y los antecedentes del paciente cuando ya se registraron:
 * montarlo solo cuando se pide evita una lectura del historial completo en cada selección de
 * paciente. La historia clínica suele llegar ya en caché —la pestaña Consulta la pide primero—, así
 * que pedirla aquí rara vez dispara una petición nueva.
 */
export function ExportarExpediente({
  paciente,
  organizacion,
  rango,
  onTerminar,
}: ExportarExpedienteProps) {
  const notas = useNotasDelPaciente(paciente.id, rango.desde, rango.hasta);
  const historiaClinica = useHistoriaClinica(paciente.id);
  const emitido = useRef(false);

  const error = notas.error ?? historiaClinica.error;

  useEffect(() => {
    if (!notas.data || !historiaClinica.data || emitido.current) return;
    emitido.current = true;

    descargarExpedientePdf({
      organizacion,
      paciente,
      notas: notas.data,
      historiaClinica: historiaClinica.data,
    });

    onTerminar();
  }, [notas.data, historiaClinica.data, organizacion, paciente, onTerminar]);

  if (error) {
    return (
      <Alert variant="error" title="No se pudo preparar el expediente">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <span>{mensajeDelBackend(error, MENSAJE_ERROR_PDF)}</span>
          <Button variant="outline" size="sm" onClick={onTerminar}>
            Cerrar
          </Button>
        </div>
      </Alert>
    );
  }

  return (
    <span role="status" aria-live="polite" className="text-xs text-[#64748B]">
      Preparando el expediente...
    </span>
  );
}
