import type { ReactNode } from 'react';
import { Alert } from '@/components/ui';

/**
 * Aviso de la vista de demostración.
 *
 * CIE-10, diagnósticos y prescripciones no tienen backend: se sirven del mock de desarrollo y no
 * son fuente de información clínica. El aviso vive en cada una de esas pestañas —y no en la
 * pantalla— porque la nota de consulta sí es el contrato real: mezclar los dos orígenes en un solo
 * cartel era lo que hacía ilegible qué parte del expediente es de verdad.
 */
export function AvisoDeDemostracion({ children }: { children: ReactNode }) {
  return (
    <Alert variant="info" title="Vista de demostración">
      {children}
    </Alert>
  );
}
