import { useState } from 'react';
import { Alert, Badge, Button, Modal, Select } from '@/components/ui';
import { CalendarClock, CheckCircle2, Clock, FileText, UserCheck, User, UserX, XCircle } from 'lucide-react';
import type { Cita, CanceladaPor } from '@/features/citas/citas.types';

/** Estados en los que la cita todavía admite acciones (H24): una cita cancelada, reagendada,
 *  atendida o de la que el paciente no se presentó ya quedó resuelta. */
const ESTADOS_ABIERTOS = new Set(['SIN_CONFIRMAR', 'CONFIRMADA']);

const OPCIONES_QUIEN_CANCELA: { value: CanceladaPor; label: string }[] = [
  { value: 'PACIENTE', label: 'El paciente' },
  { value: 'MEDICO', label: 'El médico' },
  { value: 'ADMIN', label: 'La clínica' },
];

export interface DetalleCitaModalProps {
  cita: Cita;
  onClose: () => void;
  onConfirmar: (cita: Cita) => void;
  /** H23: la cancelación pide motivo y quién la solicitó —la mayoría de las veces es el paciente
   *  llamando a recepción, no quien opera el sistema—, y ambos se anexan al registro de la cita. */
  onCancelar: (cita: Cita, motivo: string, canceladaPor: CanceladaPor) => void;
  onMarcarAtendida: (cita: Cita) => void;
  onMarcarNoAsistio: (cita: Cita) => void;
  /** H22: abre el selector de un horario nuevo para esta misma cita. */
  onReprogramar: (cita: Cita) => void;
  /** ADMIN solo consulta la agenda: no confirma, cancela ni cambia el estado de una cita. */
  soloLectura?: boolean;
}

/** Detalle de una cita ya agendada: lo que antes era la fila de la tabla, ahora como ficha del
 *  evento del calendario que se clickeó. */
export function DetalleCitaModal({
  cita,
  onClose,
  onConfirmar,
  onCancelar,
  onMarcarAtendida,
  onMarcarNoAsistio,
  onReprogramar,
  soloLectura = false,
}: DetalleCitaModalProps) {
  const [cancelando, setCancelando] = useState(false);
  const [motivoCancelacion, setMotivoCancelacion] = useState('');
  // El caso más común: el paciente llama a pedir la cancelación y recepción solo la registra.
  const [quienCancela, setQuienCancela] = useState<CanceladaPor>('PACIENTE');

  const horario = new Date(cita.fecha_hora).toLocaleTimeString([], {
    hour: '2-digit',
    minute: '2-digit',
  });
  const estaAbierta = ESTADOS_ABIERTOS.has(cita.estado);
  // No se puede marcar como "atendida" o "no asistió" una cita que todavía no ocurre; tampoco
  // tiene sentido "confirmar" una que ya pasó.
  const yaPaso = new Date(cita.fecha_hora) <= new Date();

  const confirmarCancelacion = () => {
    if (!motivoCancelacion.trim()) return;
    onCancelar(cita, motivoCancelacion.trim(), quienCancela);
  };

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

        {!soloLectura && cancelando ? (
          <Alert variant="error" title="Cancelar cita">
            <div className="space-y-2 mt-1">
              <Select
                label="¿Quién solicita la cancelación?"
                value={quienCancela}
                onChange={(e) => setQuienCancela(e.target.value as CanceladaPor)}
                options={OPCIONES_QUIEN_CANCELA}
              />
              <label className="block text-xs font-semibold text-[#9F1239]">
                Motivo de la cancelación
              </label>
              <textarea
                rows={2}
                autoFocus
                className="block w-full rounded-lg border border-[#FECDD3] bg-white p-2 text-xs text-[#0B1C30] placeholder:text-[#94A3B8] focus:outline-none focus:border-[#E11D48] focus:ring-3 focus:ring-[#E11D48]/15"
                placeholder="Ej. El paciente solicitó cancelar por teléfono."
                value={motivoCancelacion}
                onChange={(e) => setMotivoCancelacion(e.target.value)}
              />
              <div className="flex justify-end gap-2">
                <Button type="button" variant="outline" size="sm" onClick={() => setCancelando(false)}>
                  Regresar
                </Button>
                <Button
                  type="button"
                  variant="danger"
                  size="sm"
                  disabled={!motivoCancelacion.trim()}
                  onClick={confirmarCancelacion}
                >
                  Confirmar cancelación
                </Button>
              </div>
            </div>
          </Alert>
        ) : (
          <div className="flex flex-wrap justify-end gap-2 pt-4 border-t border-[#F1F5F9]">
            {!soloLectura && estaAbierta && (
              <>
                {!yaPaso && cita.estado === 'SIN_CONFIRMAR' && (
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
                {yaPaso && (
                  <>
                    <Button
                      variant="outline"
                      size="sm"
                      className="bg-[#EFF4FF] text-[#0A4D68] border-[#BBD8F5] hover:bg-[#E5EEFF]"
                      onClick={() => onMarcarAtendida(cita)}
                      leftIcon={<UserCheck className="w-3.5 h-3.5" />}
                    >
                      Atendida
                    </Button>
                    <Button
                      variant="outline"
                      size="sm"
                      className="bg-[#F5F3FF] text-[#6D28D9] border-[#DDD6FE] hover:bg-[#ede9fe]"
                      onClick={() => onMarcarNoAsistio(cita)}
                      leftIcon={<UserX className="w-3.5 h-3.5" />}
                    >
                      No asistió
                    </Button>
                  </>
                )}
                <Button
                  variant="outline"
                  size="sm"
                  onClick={() => onReprogramar(cita)}
                  leftIcon={<CalendarClock className="w-3.5 h-3.5" />}
                >
                  Reprogramar
                </Button>
                <Button
                  variant="outline"
                  size="sm"
                  className="bg-[#FFF1F2] text-[#BE123C] border-[#FECDD3] hover:bg-[#ffe4e6]"
                  onClick={() => setCancelando(true)}
                  leftIcon={<XCircle className="w-3.5 h-3.5" />}
                >
                  Cancelar cita
                </Button>
              </>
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
        )}
      </div>
    </Modal>
  );
}
