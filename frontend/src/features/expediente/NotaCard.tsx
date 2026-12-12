import { Badge, Button, Card, CardContent } from '@/components/ui';
import { Lock, MessageSquarePlus, Pencil } from 'lucide-react';
import { esBorrador } from './expediente.types';
import type { NotaConsulta } from './expediente.types';

export interface NotaCardProps {
  nota: NotaConsulta;
  /** Correcciones de esta nota, ordenadas por el servidor; vacío si no es la original. */
  correcciones: NotaConsulta[];
  puedeRegistrar: boolean;
  /** Nota cuyo cierre está en curso, para no habilitar dos veces el mismo botón. */
  cerrandoId: string | null;
  nombreDelAutor: (autorId: string) => string;
  onEditar: (nota: NotaConsulta) => void;
  onCerrar: (nota: NotaConsulta) => void;
  onCorregir: (nota: NotaConsulta) => void;
}

const fechaLarga = (iso: string) => new Date(iso).toLocaleString('es-MX');

/**
 * Acciones que el contrato admite sobre una nota, y solo esas.
 *
 * - El borrador se edita y se cierra (cerrar es idempotente: repetirlo no es un error).
 * - La cerrada no se reescribe: su enmienda es una corrección, que el backend solo acepta sobre la
 *   **original** cerrada. Corregir otra corrección responde 409, así que la pantalla no lo ofrece.
 */
function AccionesDeNota({
  nota,
  puedeRegistrar,
  cerrandoId,
  onEditar,
  onCerrar,
  onCorregir,
}: Pick<NotaCardProps, 'nota' | 'puedeRegistrar' | 'cerrandoId' | 'onEditar' | 'onCerrar' | 'onCorregir'>) {
  const borrador = esBorrador(nota);

  return (
    <div className="flex items-center gap-2">
      <Badge variant={borrador ? 'success' : 'default'} showDot>
        {borrador ? 'Borrador' : 'Cerrada'}
      </Badge>

      {puedeRegistrar && borrador && (
        <>
          <Button
            variant="outline"
            size="sm"
            onClick={() => onEditar(nota)}
            leftIcon={<Pencil className="w-3.5 h-3.5" />}
          >
            Editar
          </Button>
          <Button
            variant="outline"
            size="sm"
            isLoading={cerrandoId === nota.id}
            onClick={() => onCerrar(nota)}
            leftIcon={<Lock className="w-3.5 h-3.5" />}
          >
            Cerrar nota
          </Button>
        </>
      )}

      {puedeRegistrar && !borrador && nota.correccionDe === null && (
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

/** Una nota de consulta del contrato: `contenido` libre, `cerradaEn` y `correccionDe`. */
export function NotaCard({
  nota,
  correcciones,
  puedeRegistrar,
  cerrandoId,
  nombreDelAutor,
  onEditar,
  onCerrar,
  onCorregir,
}: NotaCardProps) {
  return (
    <Card>
      <CardContent className="p-5 space-y-3">
        <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-2">
          <div>
            <span className="text-xs text-[#64748B] block">{fechaLarga(nota.createdAt)}</span>
            <span className="text-[11px] text-[#0A4D68] font-semibold">
              {nombreDelAutor(nota.autorId)}
            </span>
          </div>

          <AccionesDeNota
            nota={nota}
            puedeRegistrar={puedeRegistrar}
            cerrandoId={cerrandoId}
            onEditar={onEditar}
            onCerrar={onCerrar}
            onCorregir={onCorregir}
          />
        </div>

        <p className="text-sm text-[#41484D] whitespace-pre-wrap">{nota.contenido}</p>

        {correcciones.length > 0 && (
          <div className="pt-3 border-t border-[#F1F5F9] space-y-3">
            <p className="text-[11px] font-bold uppercase tracking-wider text-[#B45309]">
              Correcciones
            </p>
            {correcciones.map((correccion) => (
              <div key={correccion.id} className="rounded-lg border border-[#FDE68A] p-3 space-y-2">
                <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-2">
                  <span className="text-[11px] text-[#64748B]">
                    {fechaLarga(correccion.createdAt)} · {nombreDelAutor(correccion.autorId)}
                  </span>
                  <AccionesDeNota
                    nota={correccion}
                    puedeRegistrar={puedeRegistrar}
                    cerrandoId={cerrandoId}
                    onEditar={onEditar}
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
