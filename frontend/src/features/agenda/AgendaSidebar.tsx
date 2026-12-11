import { useState } from 'react';
import { Button, Card, CardContent, Input } from '@/components/ui';
import { CalendarOff, Plus } from 'lucide-react';
import { colorDeMotivo, type MotivoCita } from './motivosCita';

export interface AgendaSidebarProps {
  motivos: MotivoCita[];
  onAgregarMotivo: (nombre: string) => void;
  onNuevaCita: () => void;
  /** Alta de cita: ADMIN y RECEPCIONISTA (ver `permisosDeCita.ts`). */
  puedeAgendar?: boolean;
  /** Solo ADMIN (H18): registra una ausencia sin salir de Agenda. */
  onRegistrarAusencia?: () => void;
}

/**
 * Columna lateral de la agenda: atajo de alta y catálogo de motivos de cita (con su color, el
 * mismo que pinta el calendario).
 */
export function AgendaSidebar({
  motivos,
  onAgregarMotivo,
  onNuevaCita,
  puedeAgendar = true,
  onRegistrarAusencia,
}: AgendaSidebarProps) {
  const [agregandoMotivo, setAgregandoMotivo] = useState(false);
  const [nombreMotivo, setNombreMotivo] = useState('');

  const confirmarMotivo = () => {
    const nombre = nombreMotivo.trim();
    if (!nombre) return;
    onAgregarMotivo(nombre);
    setNombreMotivo('');
    setAgregandoMotivo(false);
  };

  return (
    <div className="space-y-4">
      {puedeAgendar && (
        <Button variant="primary" className="w-full" onClick={onNuevaCita} leftIcon={<Plus className="w-4 h-4 text-[#88BDDC]" />}>
          Nueva Cita
        </Button>
      )}

      {onRegistrarAusencia && (
        <div className="space-y-1.5">
          <Button
            variant="outline"
            className="w-full"
            onClick={onRegistrarAusencia}
            leftIcon={<CalendarOff className="w-4 h-4" />}
          >
            Registrar Ausencia
          </Button>
          {puedeAgendar && (
            <p className="text-[11px] text-[#94A3B8] px-1 text-center">
              Una ausencia bloquea los huecos del médico en el calendario.
            </p>
          )}
        </div>
      )}

      {!puedeAgendar && !onRegistrarAusencia && (
        <div className="px-3 py-2.5 rounded-xl bg-[#F1F5F9] text-[#64748B] text-xs text-center">
          Modo de solo lectura: el alta de citas es de recepción y administración.
        </div>
      )}

      <Card>
        <CardContent className="p-4 space-y-3">
          <p className="text-[11px] font-bold uppercase tracking-wider text-[#64748B]">
            Motivos de Cita
          </p>

          <ul className="space-y-2">
            {motivos.map((motivo) => (
              <li key={motivo.id} className="flex items-center gap-2 text-xs text-[#41484D]">
                <span
                  className="w-2.5 h-2.5 rounded-full shrink-0"
                  style={{ backgroundColor: colorDeMotivo(motivo.nombre) }}
                  aria-hidden="true"
                />
                <span className="truncate">{motivo.nombre}</span>
              </li>
            ))}
          </ul>

          {puedeAgendar &&
            (agregandoMotivo ? (
              <div className="space-y-2">
                <Input
                  aria-label="Nombre del motivo"
                  placeholder="Ej. Revisión postoperatoria"
                  value={nombreMotivo}
                  onChange={(e) => setNombreMotivo(e.target.value)}
                  maxLength={60}
                  autoFocus
                />
                <div className="flex gap-2">
                  <Button variant="outline" size="sm" className="flex-1" onClick={() => setAgregandoMotivo(false)}>
                    Cancelar
                  </Button>
                  <Button variant="primary" size="sm" className="flex-1" onClick={confirmarMotivo}>
                    Guardar
                  </Button>
                </div>
              </div>
            ) : (
              <Button
                variant="outline"
                className="w-full bg-[#FFFBEB] text-[#B45309] border-[#FDE68A] hover:bg-[#FEF3C7]"
                onClick={() => setAgregandoMotivo(true)}
                leftIcon={<Plus className="w-3.5 h-3.5" />}
              >
                Agregar Motivo
              </Button>
            ))}
        </CardContent>
      </Card>
    </div>
  );
}
