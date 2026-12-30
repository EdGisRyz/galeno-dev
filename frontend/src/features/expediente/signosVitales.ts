/** Signos vitales en edición: cadenas, no números, para que un campo a medio escribir ('36.') no
 *  se pierda por un `parseFloat` prematuro. Se convierten a número o `null` solo al enviar. */
export interface SignosVitales {
  tallaCm: string;
  pesoKg: string;
  temperaturaC: string;
  taSistolica: string;
  taDiastolica: string;
  frecuenciaCardiaca: string;
  frecuenciaRespiratoria: string;
}

export const SIGNOS_VITALES_VACIOS: SignosVitales = {
  tallaCm: '',
  pesoKg: '',
  temperaturaC: '',
  taSistolica: '',
  taDiastolica: '',
  frecuenciaCardiaca: '',
  frecuenciaRespiratoria: '',
};

/** Convierte el formulario a los campos del contrato: cadena vacía es `null`, no `NaN`. */
export function signosVitalesAPayload(valor: SignosVitales) {
  const num = (texto: string): number | null => (texto.trim() === '' ? null : Number(texto));
  return {
    tallaCm: num(valor.tallaCm),
    pesoKg: num(valor.pesoKg),
    temperaturaC: num(valor.temperaturaC),
    taSistolica: num(valor.taSistolica),
    taDiastolica: num(valor.taDiastolica),
    frecuenciaCardiaca: num(valor.frecuenciaCardiaca),
    frecuenciaRespiratoria: num(valor.frecuenciaRespiratoria),
  };
}

/** El sentido inverso, para precargar el formulario de edición con los números del contrato. */
export function signosVitalesDesdeNota(nota: {
  tallaCm: number | null;
  pesoKg: number | null;
  temperaturaC: number | null;
  taSistolica: number | null;
  taDiastolica: number | null;
  frecuenciaCardiaca: number | null;
  frecuenciaRespiratoria: number | null;
}): SignosVitales {
  const str = (valor: number | null): string => (valor === null ? '' : String(valor));
  return {
    tallaCm: str(nota.tallaCm),
    pesoKg: str(nota.pesoKg),
    temperaturaC: str(nota.temperaturaC),
    taSistolica: str(nota.taSistolica),
    taDiastolica: str(nota.taDiastolica),
    frecuenciaCardiaca: str(nota.frecuenciaCardiaca),
    frecuenciaRespiratoria: str(nota.frecuenciaRespiratoria),
  };
}
