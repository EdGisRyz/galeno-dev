// Ausencias del médico (H18): no existe un contrato de backend para esto todavía —igual que
// Citas, del que depende la advertencia de solapamiento—, así que vive en un registro en memoria
// del lado del cliente, nunca detrás de un `api.get/post` simulado para un concepto que el
// esquema no declara (mismo criterio que `agenda/motivosCita.ts`).

export interface AusenciaMedico {
  id: string;
  medicoId: string;
  fechaInicio: string; // YYYY-MM-DD
  fechaFin: string; // YYYY-MM-DD
  motivo: string;
}

// Un `Map` a nivel de módulo, no un estado de componente: el panel de horarios desmonta su
// contenido al cerrarse (ver `HorarioEditor`), así que un `useState` perdería las ausencias
// capturadas en cuanto el usuario vuelve a abrir el panel. Sobrevive a eso, pero no a recargar la
// página — es justo el alcance de un mock de demostración.
const ausenciasPorMedico = new Map<string, AusenciaMedico[]>();

export function listarAusencias(medicoId: string): AusenciaMedico[] {
  return ausenciasPorMedico.get(medicoId) ?? [];
}

export function crearAusencia(
  medicoId: string,
  datos: Omit<AusenciaMedico, 'id' | 'medicoId'>,
): AusenciaMedico {
  const nueva: AusenciaMedico = { id: `aus-${Date.now()}`, medicoId, ...datos };
  ausenciasPorMedico.set(medicoId, [...listarAusencias(medicoId), nueva]);
  return nueva;
}

/** Busca una ausencia por id sin saber de antemano a qué médico pertenece (la Agenda solo
 *  conoce el id, que viaja en el evento del calendario). */
export function buscarAusenciaPorId(id: string): AusenciaMedico | undefined {
  for (const ausencias of ausenciasPorMedico.values()) {
    const encontrada = ausencias.find((a) => a.id === id);
    if (encontrada) return encontrada;
  }
  return undefined;
}

export function actualizarAusencia(
  id: string,
  datos: Omit<AusenciaMedico, 'id' | 'medicoId'>,
): void {
  const existente = buscarAusenciaPorId(id);
  if (!existente) return;
  ausenciasPorMedico.set(
    existente.medicoId,
    listarAusencias(existente.medicoId).map((a) => (a.id === id ? { ...a, ...datos } : a)),
  );
}

export function eliminarAusencia(id: string): void {
  const existente = buscarAusenciaPorId(id);
  if (!existente) return;
  ausenciasPorMedico.set(
    existente.medicoId,
    listarAusencias(existente.medicoId).filter((a) => a.id !== id),
  );
}

export const OTRO_MOTIVO_DE_AUSENCIA = 'OTRO';

export const MOTIVOS_DE_AUSENCIA = [
  { value: 'Vacaciones', label: 'Vacaciones' },
  { value: 'Incapacidad médica', label: 'Incapacidad médica' },
  { value: 'Permiso personal', label: 'Permiso personal' },
  { value: 'Capacitación o congreso', label: 'Capacitación o congreso' },
  { value: OTRO_MOTIVO_DE_AUSENCIA, label: 'Otro' },
];
