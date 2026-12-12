import type { ReactNode } from 'react';
import { Alert, Button } from '@/components/ui';
import { Loader2, RefreshCw } from 'lucide-react';
import { mensajeDelBackend } from '@/lib/apiError';

const MENSAJE_ERROR_CARGA =
  'No fue posible obtener las notas de este paciente. Revisa la conexión con el servicio e inténtalo de nuevo.';

export interface EstadoDeLasNotasProps {
  cargando: boolean;
  hayError: boolean;
  error: unknown;
  vacio: boolean;
  onReintentar: () => void;
  /** La lista, que solo se pinta cuando hay notas y la lectura salió bien. */
  children: ReactNode;
}

/**
 * Carga, error y vacío de la lista de notas.
 *
 * El rechazo se explica con el mensaje del backend y un reintento explícito: confundir «no hay
 * notas» con «no se pudieron leer» deja a quien consulta sin saber si el expediente está en blanco.
 */
export function EstadoDeLasNotas({
  cargando,
  hayError,
  error,
  vacio,
  onReintentar,
  children,
}: EstadoDeLasNotasProps) {
  if (hayError) {
    return (
      <Alert variant="error" title="No se pudo cargar el expediente de notas">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <span>{mensajeDelBackend(error, MENSAJE_ERROR_CARGA)}</span>
          <Button
            variant="outline"
            size="sm"
            onClick={onReintentar}
            leftIcon={<RefreshCw className="w-3.5 h-3.5" />}
          >
            Reintentar
          </Button>
        </div>
      </Alert>
    );
  }

  if (cargando) {
    return (
      <div className="flex items-center justify-center py-8">
        <span
          role="status"
          aria-live="polite"
          className="inline-flex items-center gap-2 text-[#64748B] text-sm"
        >
          <Loader2 className="w-4 h-4 animate-spin" />
          Cargando notas de consulta...
        </span>
      </div>
    );
  }

  if (vacio) {
    return (
      <p className="text-sm text-[#94A3B8] text-center py-8">
        Este paciente todavía no tiene notas de consulta registradas.
      </p>
    );
  }

  return <>{children}</>;
}
