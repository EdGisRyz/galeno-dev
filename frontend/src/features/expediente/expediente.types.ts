// Tipos TypeScript del dominio Expediente clínico.
//
// Conviven dos orígenes y no se mezclan. La nota de consulta es el contrato real del backend
// (`NotaConsultaController`), en camelCase como `Cita`, `Paciente` y `Medico`. `Diagnostico` sigue
// siendo el reflejo tipado de la tabla `diagnostico` del esquema V1: no tiene endpoint y solo la
// usa la vista de demostración de la página.

export type TipoDiagnostico = 'PRINCIPAL' | 'SECUNDARIO' | 'PRESUNTIVO';
export type EstadoDiagnostico = 'ACTIVO' | 'RESUELTO' | 'CRONICO';

export interface Diagnostico {
  id: string;
  cita_id?: string | null;
  organizacion_id?: string | null;
  paciente_id: string;
  nota_evolucion_id?: string | null;
  codigo_cie10: string;
  descripcion: string;
  descripcion_cie10?: string | null;
  tipo: TipoDiagnostico;
  estado: EstadoDiagnostico;
  fecha_diagnostico?: string | null;
  fecha_resolucion?: string | null;
  created_at: string;
}

/** `NotaConsultaResponse`, con sus ocho campos en el orden del contrato. */
export interface NotaConsulta {
  id: string;
  citaId: string;
  pacienteId: string;
  /** Médico que firmó la nota: es el único rol con escritura sobre el expediente. */
  autorId: string;
  /** Texto libre de la consulta; el contrato no impone secciones ni plantilla. */
  contenido: string;
  /** Instante del cierre, ISO-8601; `null` mientras la nota sea borrador. */
  cerradaEn: string | null;
  /** Nota que esta corrige; `null` si es la original. Una corrección es una fila aparte, nunca una
   *  edición de la nota cerrada. */
  correccionDe: string | null;
  createdAt: string;
}

/** Cuerpo de `POST /citas/{citaId}/notas` y de `PUT /notas/{id}`: el mismo DTO en el backend. */
export interface NotaConsultaRequest {
  contenido: string;
}

/** Cuerpo de `POST /notas/{id}/correcciones`: la corrección también es una nota nueva. */
export interface CorreccionNotaRequest {
  contenido: string;
}

/** El estado de la nota no es un campo del contrato: se deriva de `cerradaEn`. Una nota cerrada no
 *  se edita —la corrección es otra fila—, así que la pantalla necesita esta lectura antes de
 *  ofrecer el botón de edición. */
export function esBorrador(nota: NotaConsulta): boolean {
  return nota.cerradaEn === null;
}
