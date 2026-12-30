import { useState } from 'react';
import { Alert, Badge, Button, Modal } from '@/components/ui';
import { CalendarClock, CheckCircle2, Clock, FileText, UserCheck, User, UserX, XCircle } from 'lucide-react';
import type { Cita, CanceladaPor } from '@/features/citas/citas.types';
import { ETIQUETA_DE_CANCELADA_POR, type PermisosDeCita } from './permisosDeCita';
import type { NombresDeCita } from './nombresDeCita';

/** Estados en los que la cita todavía admite acciones (H24): una cita cancelada, reagendada,
 *  atendida o de la que el paciente no se presentó ya quedó resuelta. */
const ESTADOS_ABIERTOS = new Set(['SIN_CONFIRMAR', 'CONFIRMADA']);

export interface DetalleCitaModalProps {
  cita: Cita;
  /** Nombres resueltos contra el directorio: la cita solo trae los identificadores. */
  nombres: NombresDeCita;
  permisos: PermisosDeCita;
  /** Categoría con la que el backend registrará la cancelación: la deriva del rol del token, no
   *  del cuerpo de la petición, así que la pantalla solo la anuncia. */
  canceladaPorDeLaSesion: CanceladaPor;
  /** Motivo del último intento fallido, si lo hay: el modal sigue abierto en ese caso y es el único
   *  lugar donde el usuario puede leerlo (el banner de la página queda tapado por este overlay). */
  error?: string | null;
  onClose: () => void;
  onConfirmar: (cita: Cita) => void;
  /** H23: la cancelación pide motivo. La fecha y la categoría de quien cancela las pone el
   *  servidor (`POST /citas/{id}/cancelar`). */
  onCancelar: (cita: Cita, motivo: string) => void;
  onMarcarAtendida: (cita: Cita) => void;
  onMarcarNoAsistio: (cita: Cita) => void;
  /** H22: abre el selector de un horario nuevo para esta misma cita. */
  onReprogramar: (cita: Cita) => void;
  /** Navega al expediente clínico del paciente de esta cita: la navegación vive en la página que
   *  monta el modal, no aquí, igual que el resto de las acciones. */
  onVerExpediente: (cita: Cita) => void;
}

/** Detalle de una cita ya agendada: lo que antes era la fila de la tabla, ahora como ficha del
 *  evento del calendario que se clickeó. */
export function DetalleCitaModal({
  cita,
  nombres,
  permisos,
  canceladaPorDeLaSesion,
  error,
  onClose,
  onConfirmar,
  onCancelar,
  onMarcarAtendida,
  onMarcarNoAsistio,
  onReprogramar,
  onVerExpediente,
}: DetalleCitaModalProps) {
  const [cancelando, setCancelando] = useState(false);
  const [motivoCancelacion, setMotivoCancelacion] = useState('');

  const horario = new Date(cita.fechaHora).toLocaleTimeString([], {
    hour: '2-digit',
    minute: '2-digit',
  });
  const estaAbierta = ESTADOS_ABIERTOS.has(cita.estado);
  // No se puede marcar como "atendida" o "no asistió" una cita que todavía no ocurre; tampoco
  // tiene sentido "confirmar" una que ya pasó. Es la misma regla que aplica el backend, que además
  // rechaza ATENDIDA en el futuro con un 409 que la pantalla muestra tal cual.
  const yaPaso = new Date(cita.fechaHora) <= new Date();

  const confirmarCancelacion = () => {
    if (!motivoCancelacion.trim()) return;
    onCancelar(cita, motivoCancelacion.trim());
  };

  return (
    <Modal isOpen onClose={onClose} title="Detalle de la cita" maxWidth="sm">
      <div className="space-y-4">
        <div className="flex items-center justify-between">
          <span className="font-semibold text-sm text-[#0B1C30]">{nombres.paciente}</span>
          <Badge variant={cita.estado} />
        </div>

        <dl className="space-y-2 text-xs text-[#41484D]">
          <div className="flex items-center gap-2">
            <Clock className="w-3.5 h-3.5 text-[#64748B]" />
            <span>
              {horario} · {cita.duracionMin} minutos
            </span>
          </div>
          <div className="flex items-center gap-2">
            <User className="w-3.5 h-3.5 text-[#64748B]" />
            <span>
              {nombres.medico} — {nombres.consultorio}
            </span>
          </div>
          {cita.motivo && <p className="text-[#64748B]">{cita.motivo}</p>}
        </dl>

        {cita.estado === 'CANCELADA' && (
          <Alert variant="error" title="Cita cancelada">
            <div className="space-y-1">
              {cita.motivoCancelacion && <p>{cita.motivoCancelacion}</p>}
              {cita.canceladaPor && (
                <p className="opacity-80">
                  Cancelada por {ETIQUETA_DE_CANCELADA_POR[cita.canceladaPor]}
                  {cita.canceladaEn
                    ? ` el ${new Date(cita.canceladaEn).toLocaleDateString()}`
                    : ''}
                  .
                </p>
              )}
            </div>
          </Alert>
        )}

        {error && (
          <Alert variant="error" title="No se pudo completar la operación">
            {error}
          </Alert>
        )}

        {permisos.puedeCancelar && cancelando ? (
          <Alert variant="error" title="Cancelar cita">
            <div className="space-y-2 mt-1">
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
              <p className="text-[11px] text-[#9F1239]">
                Quedará registrada como cancelada por {ETIQUETA_DE_CANCELADA_POR[canceladaPorDeLaSesion]}.
              </p>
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
            {estaAbierta && (
              <>
                {permisos.puedeConfirmar && !yaPaso && cita.estado === 'SIN_CONFIRMAR' && (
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
                {permisos.puedeCambiarEstado && yaPaso && (
                  <>
                    {/* El backend acepta ATENDIDA desde CONFIRMADA siempre, y desde SIN_CONFIRMAR
                        solo para el MEDICO (revisión de la decisión 9, 2026-12-15): si recepción
                        nunca confirmó, el médico igual puede registrar que atendió. */}
                    {(cita.estado === 'CONFIRMADA'
                      || (cita.estado === 'SIN_CONFIRMAR' && permisos.puedeAtenderSinConfirmar)) && (
                      <Button
                        variant="outline"
                        size="sm"
                        className="bg-[#EFF4FF] text-[#0A4D68] border-[#BBD8F5] hover:bg-[#E5EEFF]"
                        onClick={() => onMarcarAtendida(cita)}
                        leftIcon={<UserCheck className="w-3.5 h-3.5" />}
                      >
                        Atendida
                      </Button>
                    )}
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
                {permisos.puedeReprogramar && (
                  <Button
                    variant="outline"
                    size="sm"
                    onClick={() => onReprogramar(cita)}
                    leftIcon={<CalendarClock className="w-3.5 h-3.5" />}
                  >
                    Reprogramar
                  </Button>
                )}
                {permisos.puedeCancelar && (
                  <Button
                    variant="outline"
                    size="sm"
                    className="bg-[#FFF1F2] text-[#BE123C] border-[#FECDD3] hover:bg-[#ffe4e6]"
                    onClick={() => setCancelando(true)}
                    leftIcon={<XCircle className="w-3.5 h-3.5" />}
                  >
                    Cancelar cita
                  </Button>
                )}
              </>
            )}
            <Button
              variant="primary"
              size="sm"
              onClick={() => onVerExpediente(cita)}
              leftIcon={<FileText className="w-3.5 h-3.5 text-[#88BDDC]" />}
            >
              {permisos.puedeVerExpedienteClinico ? 'Expediente' : 'Ficha del paciente'}
            </Button>
          </div>
        )}
      </div>
    </Modal>
  );
}
