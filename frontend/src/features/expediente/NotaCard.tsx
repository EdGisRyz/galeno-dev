import { Badge, Button, Card, CardContent } from '@/components/ui';
import { Lock, MessageSquarePlus } from 'lucide-react';
import { esBorrador, esNotaDeOtroMedico } from './expediente.types';
import type { NotaConsulta } from './expediente.types';

export interface NotaCardProps {
  nota: NotaConsulta;
  /** Correcciones de esta nota, ordenadas por el servidor; vacío si no es la original. */
  correcciones: NotaConsulta[];
  puedeRegistrar: boolean;
  /** Médico de la sesión; null cuando no la hay, y entonces no se filtra por autoría. */
  medicoDeLaSesion: string | null;
  /** Nota cuyo cierre está en curso, para no habilitar dos veces el mismo botón. */
  cerrandoId: string | null;
  onCerrar: (nota: NotaConsulta) => void;
  onCorregir: (nota: NotaConsulta) => void;
}

const fechaLarga = (iso: string) => new Date(iso).toLocaleString('es-MX');

/**
 * Acciones que el contrato admite sobre una nota, y solo esas.
 *
 * - El borrador se cierra (idempotente: repetirlo no es un error); se edita desde la pestaña
 *   Consulta, eligiendo su cita en el selector, no desde el historial.
 * - La cerrada no se reescribe: su enmienda es una corrección. El backend la acepta sobre cualquier
 *   nota cerrada de la cadena —la original o una corrección previa—, así que el botón se ofrece en
 *   las dos, no solo en la original.
 */
function AccionesDeNota({
  nota,
  puedeRegistrar,
  medicoDeLaSesion,
  cerrandoId,
  onCerrar,
  onCorregir,
}: Pick<
  NotaCardProps,
  'nota' | 'puedeRegistrar' | 'medicoDeLaSesion' | 'cerrandoId' | 'onCerrar' | 'onCorregir'
>) {
  const borrador = esBorrador(nota);
  // No se ofrece una acción que el backend rechaza con 403; él sigue siendo la autoridad.
  const puedeEscribir = puedeRegistrar && !esNotaDeOtroMedico(nota, medicoDeLaSesion);

  return (
    <div className="flex items-center gap-2">
      <Badge variant={borrador ? 'success' : 'default'} showDot>
        {borrador ? 'Borrador' : 'Cerrada'}
      </Badge>

      {puedeEscribir && borrador && (
        <Button
          variant="outline"
          size="sm"
          isLoading={cerrandoId === nota.id}
          onClick={() => onCerrar(nota)}
          leftIcon={<Lock className="w-3.5 h-3.5" />}
        >
          Cerrar nota
        </Button>
      )}

      {puedeEscribir && !borrador && (
        <Button
          variant="outline"
          size="sm"
          onClick={() => onCorregir(nota)}
          leftIcon={<MessageSquarePlus className="w-3.5 h-3.5" />}
        >
          Corregir
        </Button>
      )}
    </div>
  );
}

/** Resumen del diagnóstico y el tratamiento de la nota; `null` en toda corrección. */
function ResumenClinico({ nota }: { nota: NotaConsulta }) {
  if (nota.diagnosticoTexto === null && nota.tratamiento === null) return null;

  return (
    <div className="pt-2 space-y-1">
      {nota.diagnosticoTexto && (
        <p className="text-xs text-[#41484D]">
          <span className="font-semibold text-[#0B1C30]">Diagnóstico: </span>
          {nota.diagnosticoTexto}
          {nota.diagnosticoCie10 && (
            <span className="text-[#64748B]">
              {' '}
              (CIE-10 {nota.diagnosticoCie10}
              {nota.diagnosticoCie10Descripcion ? `: ${nota.diagnosticoCie10Descripcion}` : ''})
            </span>
          )}
        </p>
      )}
      {nota.tratamiento && (
        <p className="text-xs text-[#41484D]">
          <span className="font-semibold text-[#0B1C30]">Tratamiento: </span>
          {nota.tratamiento}
        </p>
      )}
    </div>
  );
}

/** Una nota de consulta del contrato: `contenido` libre, `cerradaEn` y `correccionDe`. */
export function NotaCard({
  nota,
  correcciones,
  puedeRegistrar,
  medicoDeLaSesion,
  cerrandoId,
  onCerrar,
  onCorregir,
}: NotaCardProps) {
  return (
    <Card>
      <CardContent className="p-5 space-y-3">
        <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-2">
          <div>
            <span className="text-xs text-[#64748B] block">{fechaLarga(nota.createdAt)}</span>
            <span className="text-[11px] text-[#0A4D68] font-semibold">{nota.autorNombre}</span>
          </div>

          <AccionesDeNota
            nota={nota}
            puedeRegistrar={puedeRegistrar}
            medicoDeLaSesion={medicoDeLaSesion}
            cerrandoId={cerrandoId}
            onCerrar={onCerrar}
            onCorregir={onCorregir}
          />
        </div>

        <p className="text-sm text-[#41484D] whitespace-pre-wrap">{nota.contenido}</p>
        <ResumenClinico nota={nota} />

        {correcciones.length > 0 && (
          <div className="pt-3 border-t border-[#F1F5F9] space-y-3">
            <p className="text-[11px] font-bold uppercase tracking-wider text-[#B45309]">
              Correcciones
            </p>
            {correcciones.map((correccion) => (
              <div key={correccion.id} className="rounded-lg border border-[#FDE68A] p-3 space-y-2">
                <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-2">
                  <span className="text-[11px] text-[#64748B]">
                    {fechaLarga(correccion.createdAt)} · {correccion.autorNombre}
                  </span>
                  <AccionesDeNota
                    nota={correccion}
                    puedeRegistrar={puedeRegistrar}
                    medicoDeLaSesion={medicoDeLaSesion}
                    cerrandoId={cerrandoId}
                    onCerrar={onCerrar}
                    onCorregir={onCorregir}
                  />
                </div>
                <p className="text-sm text-[#41484D] whitespace-pre-wrap">{correccion.contenido}</p>
              </div>
            ))}
          </div>
        )}
      </CardContent>
    </Card>
  );
}
