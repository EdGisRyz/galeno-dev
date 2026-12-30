import { useState } from 'react';
import { Input } from '@/components/ui';
import { Search } from 'lucide-react';
import { useBuscarCie10 } from './cie10.queries';

export interface Cie10BuscadorProps {
  /** Código ya elegido, para mostrar su descripción en vez del término de búsqueda. */
  codigoSeleccionado: string | null;
  descripcionSeleccionada: string | null;
  onSeleccionar: (codigo: string | null, descripcion: string | null) => void;
}

/**
 * Autocompletado del catálogo CIE-10 sobre `GET /cie10/buscar`.
 *
 * El código es opcional en la nota —no toda consulta cierra en un diagnóstico codificable—, así
 * que un botón limpia la selección sin obligar a borrar letra por letra. Sin componente de
 * combobox genérico en `@/components/ui`: una lista simple basta para este único uso.
 */
export function Cie10Buscador({
  codigoSeleccionado,
  descripcionSeleccionada,
  onSeleccionar,
}: Cie10BuscadorProps) {
  const [termino, setTermino] = useState('');
  const [abierto, setAbierto] = useState(false);

  const busqueda = useBuscarCie10(termino);
  const resultados = busqueda.data ?? [];

  if (codigoSeleccionado) {
    return (
      <div>
        <label className="block text-xs font-semibold text-[#0B1C30] uppercase tracking-wider mb-1.5">
          Código CIE-10
        </label>
        <div className="flex items-center justify-between gap-2 rounded-lg border border-[#CBD5E1] bg-[#F8FAFC] px-3.5 h-[38px] text-sm">
          <span className="text-[#0B1C30]">
            <span className="font-mono font-semibold text-[#0A4D68]">{codigoSeleccionado}</span>
            {descripcionSeleccionada && ` · ${descripcionSeleccionada}`}
          </span>
          <button
            type="button"
            className="text-xs text-[#64748B] hover:text-[#0B1C30] shrink-0"
            onClick={() => onSeleccionar(null, null)}
          >
            Quitar
          </button>
        </div>
      </div>
    );
  }

  return (
    <div className="relative">
      <Input
        label="Código CIE-10"
        placeholder="Buscar por código o descripción..."
        value={termino}
        leftIcon={<Search className="w-4 h-4" />}
        onChange={(e) => {
          setTermino(e.target.value);
          setAbierto(true);
        }}
        onFocus={() => setAbierto(true)}
        onBlur={() => setTimeout(() => setAbierto(false), 150)}
      />

      {abierto && termino.trim().length >= 2 && (
        <div className="absolute z-10 mt-1 w-full max-h-56 overflow-y-auto rounded-lg border border-[#E2E8F0] bg-white shadow-lg">
          {busqueda.isLoading ? (
            <p className="px-3.5 py-2.5 text-xs text-[#94A3B8]">Buscando...</p>
          ) : resultados.length > 0 ? (
            resultados.map((item) => (
              <button
                key={item.codigo}
                type="button"
                className="block w-full text-left px-3.5 py-2 text-xs hover:bg-[#F8FAFC]"
                onMouseDown={(e) => {
                  e.preventDefault();
                  onSeleccionar(item.codigo, item.descripcion);
                  setTermino('');
                  setAbierto(false);
                }}
              >
                <span className="font-mono font-semibold text-[#0A4D68]">{item.codigo}</span>{' '}
                <span className="text-[#41484D]">{item.descripcion}</span>
              </button>
            ))
          ) : (
            <p className="px-3.5 py-2.5 text-xs text-[#94A3B8]">Sin resultados.</p>
          )}
        </div>
      )}
    </div>
  );
}
