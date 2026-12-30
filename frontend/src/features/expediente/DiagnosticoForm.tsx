import { Input } from '@/components/ui';
import { Cie10Buscador } from './Cie10Buscador';

export interface DiagnosticoFormValor {
  diagnosticoCie10: string | null;
  diagnosticoCie10Descripcion: string | null;
  diagnosticoTexto: string;
}

export interface DiagnosticoFormProps {
  valor: DiagnosticoFormValor;
  onCambiar: (valor: DiagnosticoFormValor) => void;
}

/**
 * Diagnóstico de la consulta: código CIE-10 opcional (no toda consulta cierra en uno codificable)
 * más el texto libre, que sí es obligatorio — es el contenido mínimo de toda nota de evolución
 * junto con `contenido` y `tratamiento` (plan sección "fuera de alcance": un solo diagnóstico por
 * nota, sin diagnóstico secundario).
 */
export function DiagnosticoForm({ valor, onCambiar }: DiagnosticoFormProps) {
  return (
    <div className="space-y-3">
      <Cie10Buscador
        codigoSeleccionado={valor.diagnosticoCie10}
        descripcionSeleccionada={valor.diagnosticoCie10Descripcion}
        onSeleccionar={(codigo, descripcion) =>
          onCambiar({ ...valor, diagnosticoCie10: codigo, diagnosticoCie10Descripcion: descripcion })
        }
      />
      <Input
        label="Diagnóstico"
        placeholder="Lumbalgia mecánica"
        value={valor.diagnosticoTexto}
        onChange={(e) => onCambiar({ ...valor, diagnosticoTexto: e.target.value })}
        required
      />
    </div>
  );
}
