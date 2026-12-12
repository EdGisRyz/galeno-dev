import { Badge, Button, Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui';
import { Ban, Download } from 'lucide-react';
import type { Medico } from '@/features/medicos/medicos.types';
import type { Prescription } from '@/types/futuro.types';

export interface TablaDePrescripcionesProps {
  prescripciones: Prescription[];
  cargando: boolean;
  puedeRegistrar: boolean;
  /** Sin organización no hay encabezado para la receta impresa, así que no se ofrece. */
  hayOrganizacion: boolean;
  medicosPorId: Map<string, Medico>;
  suspendiendoId: string | null;
  onDescargarReceta: (prescripcion: Prescription) => void;
  onSuspender: (prescripcion: Prescription) => void;
}

/** Tabla de prescripciones de demostración, con la receta impresa y la suspensión. */
export function TablaDePrescripciones({
  prescripciones,
  cargando,
  puedeRegistrar,
  hayOrganizacion,
  medicosPorId,
  suspendiendoId,
  onDescargarReceta,
  onSuspender,
}: TablaDePrescripcionesProps) {
  return (
    <Table>
      <TableHeader>
        <TableRow>
          <TableHead>Medicamento</TableHead>
          <TableHead>Dosis</TableHead>
          <TableHead>Frecuencia / Duración</TableHead>
          <TableHead>Médico</TableHead>
          <TableHead>Estado</TableHead>
          <TableHead className="text-right">Acciones</TableHead>
        </TableRow>
      </TableHeader>
      <TableBody>
        {cargando ? (
          <TableRow>
            <TableCell colSpan={6} className="text-center py-8 text-[#94A3B8]">
              Cargando prescripciones...
            </TableCell>
          </TableRow>
        ) : prescripciones.length > 0 ? (
          prescripciones.map((prescripcion) => (
            <TableRow key={prescripcion.id}>
              <TableCell>
                <span className="text-xs font-semibold text-[#0B1C30] block">
                  {prescripcion.medicamento}
                </span>
                {prescripcion.nombre_comercial && (
                  <span className="text-[11px] text-[#64748B]">
                    {prescripcion.nombre_comercial}
                  </span>
                )}
              </TableCell>
              <TableCell>
                <span className="text-xs text-[#41484D]">
                  {prescripcion.dosis}
                  {prescripcion.via_administracion ? ` · ${prescripcion.via_administracion}` : ''}
                </span>
              </TableCell>
              <TableCell>
                <span className="text-xs text-[#41484D]">
                  {prescripcion.frecuencia} · {prescripcion.duracion}
                </span>
              </TableCell>
              <TableCell>
                <span className="text-xs text-[#41484D]">
                  {medicosPorId.get(prescripcion.medico_id)?.nombre || 'No identificado'}
                </span>
              </TableCell>
              <TableCell>
                <Badge variant={prescripcion.activo ? 'success' : 'default'} showDot>
                  {prescripcion.activo ? 'Activa' : 'Suspendida'}
                </Badge>
              </TableCell>
              <TableCell className="text-right">
                <div className="inline-flex items-center gap-1.5">
                  <Button
                    variant="outline"
                    size="sm"
                    onClick={() => onDescargarReceta(prescripcion)}
                    disabled={!hayOrganizacion}
                    leftIcon={<Download className="w-3.5 h-3.5" />}
                  >
                    Receta
                  </Button>
                  {puedeRegistrar && prescripcion.activo && (
                    <Button
                      variant="outline"
                      size="sm"
                      isLoading={suspendiendoId === prescripcion.id}
                      onClick={() => onSuspender(prescripcion)}
                      leftIcon={<Ban className="w-3.5 h-3.5" />}
                    >
                      Suspender
                    </Button>
                  )}
                </div>
              </TableCell>
            </TableRow>
          ))
        ) : (
          <TableRow>
            <TableCell colSpan={6} className="text-center py-8 text-[#94A3B8]">
              Este paciente todavía no tiene prescripciones registradas.
            </TableCell>
          </TableRow>
        )}
      </TableBody>
    </Table>
  );
}
