import type { Cita } from '@/features/citas/citas.types';
import type { NotaConsulta } from './expediente.types';
import { NotaFormModal } from './NotaFormModal';
import { CorreccionModal } from './CorreccionModal';

export interface ModalesDeNotaProps {
  pacienteNombre: string;
  citasAtendidas: Cita[];
  citaDelAlta: string | null;
  creando: boolean;
  editando: NotaConsulta | null;
  corrigiendo: NotaConsulta | null;
  enviandoAlta: boolean;
  enviandoEdicion: boolean;
  enviandoCorreccion: boolean;
  error: string | null;
  onCambiarCita: (citaId: string) => void;
  onCancelar: () => void;
  onGuardar: (contenido: string, citaId: string | null) => void;
  onGuardarCorreccion: (contenido: string) => void;
}

/** Los tres diálogos de escritura de la nota viven juntos: comparten el error de la acción en curso. */
export function ModalesDeNota({
  pacienteNombre,
  citasAtendidas,
  citaDelAlta,
  creando,
  editando,
  corrigiendo,
  enviandoAlta,
  enviandoEdicion,
  enviandoCorreccion,
  error,
  onCambiarCita,
  onCancelar,
  onGuardar,
  onGuardarCorreccion,
}: ModalesDeNotaProps) {
  return (
    <>
      {creando && (
        <NotaFormModal
          modo="alta"
          pacienteNombre={pacienteNombre}
          contenidoInicial=""
          citasAtendidas={citasAtendidas}
          citaIdInicial={citaDelAlta}
          onCambiarCita={onCambiarCita}
          enviando={enviandoAlta}
          error={error}
          onCancelar={onCancelar}
          onGuardar={onGuardar}
        />
      )}

      {editando && (
        <NotaFormModal
          modo="edicion"
          pacienteNombre={pacienteNombre}
          contenidoInicial={editando.contenido}
          citasAtendidas={citasAtendidas}
          citaIdInicial={editando.citaId}
          onCambiarCita={onCambiarCita}
          enviando={enviandoEdicion}
          error={error}
          onCancelar={onCancelar}
          onGuardar={onGuardar}
        />
      )}

      {corrigiendo && (
        <CorreccionModal
          pacienteNombre={pacienteNombre}
          enviando={enviandoCorreccion}
          error={error}
          onCancelar={onCancelar}
          onGuardar={onGuardarCorreccion}
        />
      )}
    </>
  );
}
