import { useState } from 'react';
import { Alert, Button, Input, Modal, Select } from '@/components/ui';
import { CalendarX2, Trash2 } from 'lucide-react';
import type { Medico } from '@/features/medicos/medicos.types';
import {
  actualizarAusencia,
  crearAusencia,
  eliminarAusencia,
  MOTIVOS_DE_AUSENCIA,
  OTRO_MOTIVO_DE_AUSENCIA,
  type AusenciaMedico,
} from '@/features/medicos/ausenciasMedico';

const MENSAJE_RANGO_INVERTIDO = 'La fecha de fin debe ser igual o posterior a la de inicio.';
const MENSAJE_MOTIVO_REQUERIDO = 'Indica el motivo de la ausencia.';
const MENSAJE_MEDICO_REQUERIDO = 'Elige a qué médico aplica la ausencia.';

function esMotivoDelCatalogo(motivo: string): boolean {
  return MOTIVOS_DE_AUSENCIA.some((m) => m.value === motivo);
}

export interface AusenciaModalProps {
  onClose: () => void;
  /** Médicos de la organización, para elegir a quién aplica una ausencia nueva. */
  medicos: Medico[];
  /** `null`/`undefined`: alta. Con valor: edición de esa ausencia (el médico ya no se puede
   *  cambiar por esta vía). */
  ausenciaExistente?: AusenciaMedico | null;
  /** Fecha del día en el que se dio clic en el calendario, para precargar el alta. */
  fechaSugerida?: string;
  /** La Agenda lee las ausencias de un registro en memoria (no reactivo): este callback le avisa
   *  que recalcule los banners del calendario después de guardar o eliminar. */
  onGuardado: () => void;
}

/**
 * Alta, edición y baja de una ausencia de médico, abierta desde el calendario de Agenda (H18).
 * Es la misma funcionalidad que `AusenciasPanel` (Médicos → Horarios), pero accesible sin salir
 * de Agenda: un admin puede registrar o corregir una ausencia mientras arma la agenda del día.
 */
export function AusenciaModal({
  onClose,
  medicos,
  ausenciaExistente,
  fechaSugerida,
  onGuardado,
}: AusenciaModalProps) {
  const esEdicion = Boolean(ausenciaExistente);
  const medicoDeLaAusencia = medicos.find((m) => m.id === ausenciaExistente?.medicoId);

  const [medicoId, setMedicoId] = useState(ausenciaExistente?.medicoId ?? medicos[0]?.id ?? '');
  const [fechaInicio, setFechaInicio] = useState(
    ausenciaExistente?.fechaInicio ?? fechaSugerida ?? '',
  );
  const [fechaFin, setFechaFin] = useState(ausenciaExistente?.fechaFin ?? fechaSugerida ?? '');
  const [motivo, setMotivo] = useState(
    ausenciaExistente && !esMotivoDelCatalogo(ausenciaExistente.motivo)
      ? OTRO_MOTIVO_DE_AUSENCIA
      : (ausenciaExistente?.motivo ?? MOTIVOS_DE_AUSENCIA[0].value),
  );
  const [motivoOtro, setMotivoOtro] = useState(
    ausenciaExistente && !esMotivoDelCatalogo(ausenciaExistente.motivo) ? ausenciaExistente.motivo : '',
  );
  const [formError, setFormError] = useState<string | null>(null);
  const [confirmandoEliminar, setConfirmandoEliminar] = useState(false);

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();

    const motivoFinal = motivo === OTRO_MOTIVO_DE_AUSENCIA ? motivoOtro.trim() : motivo;

    if (!esEdicion && !medicoId) {
      setFormError(MENSAJE_MEDICO_REQUERIDO);
      return;
    }
    if (!fechaInicio || !fechaFin || fechaFin < fechaInicio) {
      setFormError(MENSAJE_RANGO_INVERTIDO);
      return;
    }
    if (!motivoFinal) {
      setFormError(MENSAJE_MOTIVO_REQUERIDO);
      return;
    }

    setFormError(null);
    const datos = { fechaInicio, fechaFin, motivo: motivoFinal };
    if (ausenciaExistente) {
      actualizarAusencia(ausenciaExistente.id, datos);
    } else {
      crearAusencia(medicoId, datos);
    }
    onGuardado();
  };

  const handleEliminar = () => {
    if (!ausenciaExistente) return;
    eliminarAusencia(ausenciaExistente.id);
    onGuardado();
  };

  return (
    <Modal
      isOpen
      onClose={onClose}
      title={esEdicion ? 'Editar ausencia' : 'Registrar ausencia'}
      description="Días en los que el médico no estará disponible: recepción no verá huecos libres suyos en ese rango."
      maxWidth="sm"
    >
      <form onSubmit={handleSubmit} className="space-y-4">
        {formError && <Alert variant="error">{formError}</Alert>}

        {esEdicion ? (
          <p className="text-sm text-[#41484D]">
            Médico: <strong className="text-[#0B1C30]">{medicoDeLaAusencia?.nombre ?? '—'}</strong>
          </p>
        ) : (
          <Select
            label="Médico"
            value={medicoId}
            onChange={(e) => setMedicoId(e.target.value)}
            options={medicos.map((m) => ({ value: m.id, label: m.nombre }))}
            required
          />
        )}

        <div className="grid grid-cols-2 gap-3">
          <Input
            label="Fecha de inicio"
            type="date"
            value={fechaInicio}
            onChange={(e) => setFechaInicio(e.target.value)}
            required
          />
          <Input
            label="Fecha de fin"
            type="date"
            value={fechaFin}
            onChange={(e) => setFechaFin(e.target.value)}
            required
          />
        </div>

        <Select
          label="Motivo"
          value={motivo}
          onChange={(e) => setMotivo(e.target.value)}
          options={MOTIVOS_DE_AUSENCIA}
        />
        {motivo === OTRO_MOTIVO_DE_AUSENCIA && (
          <Input
            label="Especifica el motivo"
            placeholder="Ej. Trámite personal"
            value={motivoOtro}
            onChange={(e) => setMotivoOtro(e.target.value)}
            required
          />
        )}

        {confirmandoEliminar && (
          <Alert variant="error" title="¿Eliminar esta ausencia?">
            <div className="flex items-center justify-between gap-2 mt-2">
              <span>No se puede deshacer.</span>
              <div className="flex gap-2 shrink-0">
                <Button type="button" variant="outline" size="sm" onClick={() => setConfirmandoEliminar(false)}>
                  Cancelar
                </Button>
                <Button type="button" variant="danger" size="sm" onClick={handleEliminar}>
                  Sí, eliminar
                </Button>
              </div>
            </div>
          </Alert>
        )}

        <div className="flex justify-end gap-2 pt-4 border-t border-[#F1F5F9]">
          {esEdicion && (
            <Button
              type="button"
              variant="outline"
              className="mr-auto bg-[#FFF1F2] text-[#BE123C] border-[#FECDD3] hover:bg-[#ffe4e6]"
              onClick={() => setConfirmandoEliminar(true)}
              leftIcon={<Trash2 className="w-3.5 h-3.5" />}
            >
              Eliminar
            </Button>
          )}
          <Button type="button" variant="outline" onClick={onClose}>
            Cancelar
          </Button>
          <Button type="submit" variant="primary" leftIcon={<CalendarX2 className="w-4 h-4 text-[#88BDDC]" />}>
            {esEdicion ? 'Guardar cambios' : 'Registrar ausencia'}
          </Button>
        </div>
      </form>
    </Modal>
  );
}
