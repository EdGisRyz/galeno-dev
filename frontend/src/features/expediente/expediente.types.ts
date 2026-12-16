// Tipos TypeScript de la nota de consulta: el contrato real del backend (`NotaConsultaController`),
// en camelCase como `Cita`, `Paciente` y `Medico`.

/** `NotaConsultaResponse`, con sus veinte campos en el orden del contrato. */
export interface NotaConsulta {
  id: string;
  citaId: string;
  pacienteId: string;
  /** Médico que firmó la nota: es el único rol con escritura sobre el expediente. */
  autorId: string;
  /** Nombre de quien firmó, ya resuelto por el backend: el cliente no tiene directorio propio para
   *  convertir `autorId` en un nombre. */
  autorNombre: string;
  /** Texto libre del padecimiento actual y la evolución; el contrato no impone secciones. */
  contenido: string;
  /** Talla en centímetros; `null` si esta nota no la registró. */
  tallaCm: number | null;
  /** Peso en kilogramos; `null` si esta nota no lo registró. */
  pesoKg: number | null;
  /** Temperatura corporal en grados Celsius; `null` si esta nota no la registró. */
  temperaturaC: number | null;
  /** Tensión arterial sistólica en mmHg; `null` si esta nota no la registró. */
  taSistolica: number | null;
  /** Tensión arterial diastólica en mmHg; `null` si esta nota no la registró. */
  taDiastolica: number | null;
  /** Frecuencia cardiaca en latidos por minuto; `null` si esta nota no la registró. */
  frecuenciaCardiaca: number | null;
  /** Frecuencia respiratoria en respiraciones por minuto; `null` si esta nota no la registró. */
  frecuenciaRespiratoria: number | null;
  /** Código CIE-10 del diagnóstico; `null` si no tiene o si es una corrección. */
  diagnosticoCie10: string | null;
  /** Descripción del código CIE-10; `null` si no tiene código o si es una corrección. */
  diagnosticoCie10Descripcion: string | null;
  /** Diagnóstico o problema clínico en texto libre; `null` si es una corrección. */
  diagnosticoTexto: string | null;
  /** Tratamiento e indicaciones; `null` si es una corrección. */
  tratamiento: string | null;
  /** Instante del cierre, ISO-8601; `null` mientras la nota sea borrador. */
  cerradaEn: string | null;
  /** Nota que esta corrige; `null` si es la original. Una corrección es una fila aparte, nunca una
   *  edición de la nota cerrada. */
  correccionDe: string | null;
  createdAt: string;
}

/** Cuerpo de `POST /citas/{citaId}/notas` y de `PUT /notas/{id}`: el mismo DTO en el backend.
 *  Los signos vitales y el código CIE-10 son opcionales; diagnóstico y tratamiento son obligatorios,
 *  el mismo contenido mínimo que `contenido`. */
export interface NotaConsultaRequest {
  contenido: string;
  tallaCm?: number | null;
  pesoKg?: number | null;
  temperaturaC?: number | null;
  taSistolica?: number | null;
  taDiastolica?: number | null;
  frecuenciaCardiaca?: number | null;
  frecuenciaRespiratoria?: number | null;
  diagnosticoCie10?: string | null;
  diagnosticoTexto: string;
  tratamiento: string;
}

/** Cuerpo de `POST /notas/{id}/correcciones`: la corrección solo enmienda el texto libre. */
export interface CorreccionNotaRequest {
  contenido: string;
}

/** El estado de la nota no es un campo del contrato: se deriva de `cerradaEn`. Una nota cerrada no
 *  se edita —la corrección es otra fila—, así que la pantalla necesita esta lectura antes de
 *  ofrecer el botón de edición. */
export function esBorrador(nota: NotaConsulta): boolean {
  return nota.cerradaEn === null;
}
