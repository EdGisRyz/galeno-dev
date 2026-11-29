// Catálogo de «motivos de cita»: es un agrupador visual para colorear la agenda (H5, sigue
// siendo una vista de demostración). No existe un contrato de backend para esto todavía, así que
// vive solo en el estado del componente, nunca detrás de `api.get/post` — inventar una ruta
// simulada para un concepto que el esquema no declara sería el mismo problema que señaló la
// revisión técnica (datos de prueba que se leen como producto terminado).

/** Paleta fija: evita que dos motivos con nombres parecidos salgan con el mismo color. */
const PALETA_MOTIVOS = [
  '#0A4D68',
  '#088395',
  '#06B6D4',
  '#4F46E5',
  '#059669',
  '#D97706',
  '#7C3AED',
  '#BE185D',
] as const;

export interface MotivoCita {
  id: string;
  nombre: string;
}

export const MOTIVOS_INICIALES: MotivoCita[] = [
  { id: 'mot-control-nino-sano', nombre: 'Control de niño sano' },
  { id: 'mot-consulta-general', nombre: 'Consulta general' },
  { id: 'mot-seguimiento', nombre: 'Seguimiento' },
  { id: 'mot-urgencia', nombre: 'Urgencia' },
];

/**
 * Color determinista a partir del nombre del motivo: el mismo texto siempre cae en el mismo color,
 * tanto en el punto de la lista como en el evento del calendario, sin guardar un campo de color
 * aparte que se pueda desincronizar.
 */
export function colorDeMotivo(nombre: string): string {
  let hash = 0;
  for (let i = 0; i < nombre.length; i += 1) {
    hash = (hash * 31 + nombre.charCodeAt(i)) >>> 0;
  }
  return PALETA_MOTIVOS[hash % PALETA_MOTIVOS.length];
}
