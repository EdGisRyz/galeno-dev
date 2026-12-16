import type { ChangeEvent } from 'react';
import { Input } from '@/components/ui';
import type { SignosVitales } from './signosVitales';

export interface SignosVitalesFormProps {
  valor: SignosVitales;
  onCambiar: (valor: SignosVitales) => void;
}

/** Signos vitales: todos opcionales (NOM-004 los pide "según se requiera"), sin validación de
 *  rango — el backend tampoco la impone, y fijar un rango clínico aquí sería inventar una regla. */
export function SignosVitalesForm({ valor, onCambiar }: SignosVitalesFormProps) {
  const campo = (clave: keyof SignosVitales) => (e: ChangeEvent<HTMLInputElement>) =>
    onCambiar({ ...valor, [clave]: e.target.value });

  return (
    <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
      <Input
        label="Talla (cm)"
        type="number"
        inputMode="decimal"
        value={valor.tallaCm}
        onChange={campo('tallaCm')}
      />
      <Input
        label="Peso (kg)"
        type="number"
        inputMode="decimal"
        value={valor.pesoKg}
        onChange={campo('pesoKg')}
      />
      <Input
        label="Temp. (°C)"
        type="number"
        inputMode="decimal"
        value={valor.temperaturaC}
        onChange={campo('temperaturaC')}
      />
      <Input
        label="FC (lpm)"
        type="number"
        inputMode="numeric"
        value={valor.frecuenciaCardiaca}
        onChange={campo('frecuenciaCardiaca')}
      />
      <Input
        label="TA sistólica"
        type="number"
        inputMode="numeric"
        value={valor.taSistolica}
        onChange={campo('taSistolica')}
      />
      <Input
        label="TA diastólica"
        type="number"
        inputMode="numeric"
        value={valor.taDiastolica}
        onChange={campo('taDiastolica')}
      />
      <Input
        label="FR (rpm)"
        type="number"
        inputMode="numeric"
        value={valor.frecuenciaRespiratoria}
        onChange={campo('frecuenciaRespiratoria')}
      />
    </div>
  );
}
