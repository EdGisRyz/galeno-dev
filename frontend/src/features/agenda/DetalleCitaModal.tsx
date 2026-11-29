import { Badge, Button, Modal } from '@/components/ui';
import { CheckCircle2, Clock, FileText, User, XCircle } from 'lucide-react';
import type { Cita } from '@/features/citas/citas.types';

export interface DetalleCitaModalProps {
  cita: Cita;
  onClose: () => void;
  onConfirmar: (cita: Cita) => void;
  onCancelar: (cita: Cita) => void;
  /** ADMIN solo consulta la agenda: no confirma ni cancela citas. */
  soloLectura?: boolean;
}

/** Detalle de una cita ya agendada: lo que antes era la fila de la tabla, ahora como ficha del
 *  evento del calendario que se clickeó. */
export function DetalleCitaModal({
  cita,
  onClose,
  onConfirmar,
  onCancelar,
  soloLectura = false,
}: DetalleCitaModalProps) {
  const horario = new Date(cita.fecha_hora).toLocaleTimeString([], {
    hour: '2-digit',
    minute: '2-digit',
  });

  return (
    <Modal isOpen onClose={onClose} title="Detalle de la cita" maxWidth="sm">
      <div className="space-y-4">
        <div className="flex items-center justify-between">
          <span className="font-semibold text-sm text-[#0B1C30]">
            {cita.paciente?.nombre || 'Paciente no registrado'}
          </span>
          <Badge variant={cita.estado} />
        </div>

        <dl className="space-y-2 text-xs text-[#41484D]">
          <div className="flex items-center gap-2">
            <Clock className="w-3.5 h-3.5 text-[#64748B]" />
            <span>
              {horario} · {cita.duracion_min} minutos
            </span>
          </div>
          <div className="flex items-center gap-2">
            <User className="w-3.5 h-3.5 text-[#64748B]" />
            <span>
              {cita.medico?.nombre || 'Médico asignado'} — {cita.consultorio?.nombre || 'Consultorio'}
            </span>
          </div>
          {cita.motivo && <p className="text-[#64748B]">{cita.motivo}</p>}
        </dl>

        <div className="flex flex-wrap justify-end gap-2 pt-4 border-t border-[#F1F5F9]">
          {!soloLectura && cita.estado === 'SIN_CONFIRMAR' && (
            <Button
              variant="outline"
              size="sm"
              className="bg-[#ECFDF5] text-[#047857] border-[#A7F3D0] hover:bg-[#d1fae5]"
              onClick={() => onConfirmar(cita)}
              leftIcon={<CheckCircle2 className="w-3.5 h-3.5" />}
            >
              Confirmar
            </Button>
          )}
          {!soloLectura && cita.estado !== 'CANCELADA' && (
            <Button
              variant="outline"
              size="sm"
              className="bg-[#FFF1F2] text-[#BE123C] border-[#FECDD3] hover:bg-[#ffe4e6]"
              onClick={() => onCancelar(cita)}
              leftIcon={<XCircle className="w-3.5 h-3.5" />}
            >
              Cancelar cita
            </Button>
          )}
          <Button
            variant="primary"
            size="sm"
            onClick={() =>
              alert(`Abriendo Expediente Clínico NOM-004 de: ${cita.paciente?.nombre || 'Paciente'}`)
            }
            leftIcon={<FileText className="w-3.5 h-3.5 text-[#88BDDC]" />}
          >
            Expediente
          </Button>
        </div>
      </div>
    </Modal>
  );
}
