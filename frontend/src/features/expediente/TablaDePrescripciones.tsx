import { Badge, Button, Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui';
import { Ban, CheckCircle2 } from 'lucide-react';
import type { Prescripcion } from './prescripcion.types';

export interface TablaDePrescripcionesProps {
  prescripciones: Prescripcion[];
  cargando: boolean;
  puedeRegistrar: boolean;
  cambiandoEstadoId: string | null;
  onSuspender: (prescripcion: Prescripcion) => void;
  onReactivar: (prescripcion: Prescripcion) => void;
}

/** Receta de la nota: todas sus filas comparten el médico que la firmó, así que la tabla no repite
 *  esa columna por medicamento. La descarga de la receta no vive aquí: es un solo documento con
 *  todos los medicamentos activos, no uno por fila (ver el botón "Descargar receta" del llamador). */
export function TablaDePrescripciones({
  prescripciones,
  cargando,
  puedeRegistrar,
  cambiandoEstadoId,
  onSuspender,
  onReactivar,
}: TablaDePrescripcionesProps) {
  return (
    <Table>
      <TableHeader>
        <TableRow>
          <TableHead>Medicamento</TableHead>
          <TableHead>Dosis</TableHead>
          <TableHead>Frecuencia / Duración</TableHead>
          <TableHead>Estado</TableHead>
          <TableHead className="text-right">Acciones</TableHead>
        </TableRow>
      </TableHeader>
      <TableBody>
        {cargando ? (
          <TableRow>
            <TableCell colSpan={5} className="text-center py-8 text-[#94A3B8]">
              Cargando receta...
            </TableCell>
          </TableRow>
        ) : prescripciones.length > 0 ? (
          prescripciones.map((prescripcion) => (
            <TableRow key={prescripcion.id}>
              <TableCell>
                <span className="text-xs font-semibold text-[#0B1C30] block">
                  {prescripcion.medicamento}
                </span>
                {prescripcion.nombreComercial && (
                  <span className="text-[11px] text-[#64748B]">{prescripcion.nombreComercial}</span>
                )}
              </TableCell>
              <TableCell>
                <span className="text-xs text-[#41484D]">
                  {prescripcion.dosis}
                  {prescripcion.viaAdministracion ? ` · ${prescripcion.viaAdministracion}` : ''}
                </span>
              </TableCell>
              <TableCell>
                <span className="text-xs text-[#41484D]">
                  {prescripcion.frecuencia} · {prescripcion.duracion}
                </span>
              </TableCell>
              <TableCell>
                <Badge variant={prescripcion.activo ? 'success' : 'default'} showDot>
                  {prescripcion.activo ? 'Activo' : 'Suspendido'}
                </Badge>
              </TableCell>
              <TableCell className="text-right">
                <div className="inline-flex items-center gap-1.5">
                  {puedeRegistrar && prescripcion.activo && (
                    <Button
                      variant="outline"
                      size="sm"
                      isLoading={cambiandoEstadoId === prescripcion.id}
                      onClick={() => onSuspender(prescripcion)}
                      leftIcon={<Ban className="w-3.5 h-3.5" />}
                    >
                      Suspender
                    </Button>
                  )}
                  {puedeRegistrar && !prescripcion.activo && (
                    <Button
                      variant="outline"
                      size="sm"
                      isLoading={cambiandoEstadoId === prescripcion.id}
                      onClick={() => onReactivar(prescripcion)}
                      leftIcon={<CheckCircle2 className="w-3.5 h-3.5" />}
                    >
                      Reactivar
                    </Button>
                  )}
                </div>
              </TableCell>
            </TableRow>
          ))
        ) : (
          <TableRow>
            <TableCell colSpan={5} className="text-center py-8 text-[#94A3B8]">
              Esta nota todavía no tiene medicamentos en su receta.
            </TableCell>
          </TableRow>
        )}
      </TableBody>
    </Table>
  );
}
