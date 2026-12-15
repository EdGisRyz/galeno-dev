import { useEffect, useRef } from 'react';
import { Alert, Button } from '@/components/ui';
import { mensajeDelBackend } from '@/lib/apiError';
import { descargarExpedientePdf } from '@/lib/pdf/expedientePdf';
import type { Organizacion } from '@/features/organizaciones/organizaciones.types';
import type { Paciente } from '@/features/pacientes/pacientes.types';
import { useNotasDelPaciente } from './expediente.queries';
import type { RangoDeFechas } from './rangosDeFecha';

export interface ExportarExpedienteProps {
  paciente: Paciente;
  organizacion: Organizacion;
  /** Nombre visible de quien firmó cada nota, por `autorId`. */
  nombreDelAutor: (autorId: string) => string;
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
 * tratamiento ya incluidos en cada una: montarlo solo cuando se pide evita una lectura del
 * historial completo en cada selección de paciente.
 */
export function ExportarExpediente({
  paciente,
  organizacion,
  nombreDelAutor,
  rango,
  onTerminar,
}: ExportarExpedienteProps) {
  const notas = useNotasDelPaciente(paciente.id, rango.desde, rango.hasta);
  const emitido = useRef(false);

  const error = notas.error;

  useEffect(() => {
    if (!notas.data || emitido.current) return;
    emitido.current = true;

    descargarExpedientePdf({
      organizacion,
      paciente,
      notas: notas.data,
      autoresPorId: new Map(
        notas.data.map((nota) => [nota.autorId, nombreDelAutor(nota.autorId)]),
      ),
    });

    onTerminar();
  }, [notas.data, organizacion, paciente, nombreDelAutor, onTerminar]);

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
