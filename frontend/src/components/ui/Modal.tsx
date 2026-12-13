import React, { useEffect } from 'react';
import { X } from 'lucide-react';
import { cn } from '@/lib/utils';

export interface ModalProps {
  isOpen: boolean;
  onClose: () => void;
  title?: string;
  description?: string;
  children: React.ReactNode;
  className?: string;
  maxWidth?: 'sm' | 'md' | 'lg' | 'xl' | '2xl';
  /**
   * Dibuja el diálogo por encima de otro modal que ya esté abierto.
   *
   * <p>Todos los modales viven en la misma capa, así que con dos abiertos gana el que aparece
   * después en el documento. Un diálogo de confirmación que se abre **desde dentro** de otro
   * modal queda debajo y resulta invisible: el usuario ve el fondo oscurecido pero no el aviso.
   * Esta bandera le da la capa superior sin cambiar el orden de montaje.</p>
   */
  nivelSuperior?: boolean;
}

export function Modal({
  isOpen,
  onClose,
  title,
  description,
  children,
  className,
  maxWidth = 'md',
  nivelSuperior = false,
}: ModalProps) {
  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    if (isOpen) {
      document.body.style.overflow = 'hidden';
      window.addEventListener('keydown', handleKeyDown);
    }
    return () => {
      document.body.style.overflow = 'unset';
      window.removeEventListener('keydown', handleKeyDown);
    };
  }, [isOpen, onClose]);

  if (!isOpen) return null;

  const maxWidths = {
    sm: 'max-w-sm',
    md: 'max-w-md',
    lg: 'max-w-lg',
    xl: 'max-w-xl',
    '2xl': 'max-w-2xl',
  };

  return (
    // El scroll vive en este contenedor de bloque, no en el que centra: un flex con
    // `items-center` y `overflow-y-auto` a la vez dibuja de más arriba hacia abajo, así que un
    // diálogo más alto que la pantalla deja su cabecera por encima del área visible sin forma de
    // desplazarse hasta ella. Separar el scroll (aquí) del centrado (abajo) evita ese recorte.
    <div className={`fixed inset-0 ${nivelSuperior ? 'z-[60]' : 'z-50'} overflow-y-auto`}>
      {/* Backdrop */}
      <div
        className="fixed inset-0 bg-slate-900/60 backdrop-blur-xs transition-opacity animate-in fade-in"
        onClick={onClose}
        aria-hidden="true"
      />

      <div className="flex min-h-full items-center justify-center p-4 sm:p-6">
        {/* Modal Dialog Box: alto acotado a la ventana y columna con la cabecera fija, para que un
            formulario largo desplace su propio contenido sin arrastrar el título fuera de vista. */}
        <div
          role="dialog"
          aria-modal="true"
          className={cn(
            'relative w-full max-h-[90vh] flex flex-col bg-white rounded-2xl shadow-2xl border border-gray-100 overflow-hidden z-10 transition-all transform animate-in fade-in zoom-in-95',
            maxWidths[maxWidth],
            className
          )}
        >
          <div className="shrink-0 flex items-center justify-between px-6 pt-5 pb-4 border-b border-gray-100">
            <div>
              {title && <h3 className="text-lg font-semibold text-gray-900 leading-6">{title}</h3>}
              {description && <p className="text-xs text-gray-500 mt-1">{description}</p>}
            </div>
            <button
              onClick={onClose}
              className="rounded-lg p-1.5 text-gray-400 hover:text-gray-600 hover:bg-gray-100 transition-colors cursor-pointer"
              aria-label="Cerrar modal"
            >
              <X className="w-5 h-5" />
            </button>
          </div>

          <div className="p-6 overflow-y-auto">{children}</div>
        </div>
      </div>
    </div>
  );
}
