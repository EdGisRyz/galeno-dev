import type { NotaConsulta } from './expediente.types';

export interface NotasAgrupadas {
  /** Notas originales, en el orden en que las devolvió el servidor. */
  originales: NotaConsulta[];
  /** Correcciones de una nota, también en el orden del servidor. */
  correccionesDe: (id: string) => NotaConsulta[];
}

/**
 * Separa las correcciones de sus originales.
 *
 * La corrección es una fila aparte que no repite la cita: entra por su original y conserva el
 * vínculo en `correccionDe`. Quien ordena es el servidor; aquí solo se agrupa para pintar.
 */
export function agruparNotas(notas: NotaConsulta[]): NotasAgrupadas {
  const porOriginal = new Map<string, NotaConsulta[]>();
  for (const nota of notas) {
    if (nota.correccionDe === null) continue;
    const lista = porOriginal.get(nota.correccionDe) ?? [];
    lista.push(nota);
    porOriginal.set(nota.correccionDe, lista);
  }

  const idsDeOriginales = new Set(
    notas.filter((nota) => nota.correccionDe === null).map((nota) => nota.id),
  );

  return {
    // Una corrección cuyo original quedó fuera del tramo se pinta sola: perderla en silencio sería
    // peor que mostrarla sin su original a la vista.
    originales: notas.filter(
      (nota) => nota.correccionDe === null || !idsDeOriginales.has(nota.correccionDe),
    ),
    correccionesDe: (id: string) => porOriginal.get(id) ?? [],
  };
}
