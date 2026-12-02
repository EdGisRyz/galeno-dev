// Fecha y hora *locales* de un ISO o de `Date`. `fecha_hora` y `toISOString()` siempre viajan en
// UTC: recortar esos strings a mano (`iso.slice(0, 10)`, `iso.slice(11, 16)`) lee el día o la
// hora de otro huso horario en cuanto el offset local no es cero (p. ej. México, UTC-6). Dos citas
// a la misma hora dejaban de "chocar" en el cálculo de disponibilidad exactamente por esto.

function pad(n: number): string {
  return n.toString().padStart(2, '0');
}

/** "YYYY-MM-DD" en la fecha local de `d`. */
export function fechaLocal(d: Date): string {
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

/** "HH:mm" en la hora local de `d`. */
export function horaLocal(d: Date): string {
  return `${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

/** Fecha y hora locales de un ISO, en un solo paso. */
export function fechaYHoraLocal(iso: string): { fecha: string; hora: string } {
  const d = new Date(iso);
  return { fecha: fechaLocal(d), hora: horaLocal(d) };
}
