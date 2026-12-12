// Ventanas de lectura del expediente.
//
// El contrato del historial exige `desde` y `hasta` en toda petición
// (`GET /pacientes/{pacienteId}/notas`), así que la pantalla tiene que decidir el tramo: no hay una
// lectura «completa». Y la agenda del médico, única fuente de las citas atendidas desde las que se
// escribe, también exige rango.
//
// Las dos ventanas se calculan **una vez por montaje** (en la página, con `useMemo`) y se reparten
// como propiedad: si se recalcularan en cada render, el ISO cambiaría unos milisegundos, la clave
// de la consulta sería otra y la pestaña volvería a pedir el expediente en cada tecla.

export interface RangoDeFechas {
  /** Extremo inferior, inclusive. */
  desde: string;
  /** Extremo superior, exclusivo. */
  hasta: string;
}

const DIA_MS = 86_400_000;

/** Cinco años de historial: la nota más vieja que la pantalla pretende mostrar sin paginar. */
const HISTORIAL_MS = 5 * 365 * DIA_MS;

/** Noventa días hacia atrás: la atención se documenta al terminarla, no meses después. */
const ATENCION_MS = 90 * DIA_MS;

/** El `hasta` es mañana y no «ahora»: la nota que se acaba de escribir tiene que entrar en el
 *  rango semiabierto, y su `createdAt` es el instante presente. */
const MARGEN_MS = DIA_MS;

/** Historial del paciente: [hace cinco años, mañana). */
export function rangoDelHistorial(ahora: Date = new Date()): RangoDeFechas {
  return {
    desde: new Date(ahora.getTime() - HISTORIAL_MS).toISOString(),
    hasta: new Date(ahora.getTime() + MARGEN_MS).toISOString(),
  };
}

/** Citas que pueden documentarse: [hace noventa días, mañana). */
export function rangoDeLaAtencion(ahora: Date = new Date()): RangoDeFechas {
  return {
    desde: new Date(ahora.getTime() - ATENCION_MS).toISOString(),
    hasta: new Date(ahora.getTime() + MARGEN_MS).toISOString(),
  };
}
