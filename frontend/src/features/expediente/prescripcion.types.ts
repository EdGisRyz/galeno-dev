/** Un medicamento de la receta de una nota, tal como lo devuelve el backend. */
export interface Prescripcion {
  id: string;
  notaConsultaId: string;
  medicamento: string;
  nombreComercial: string | null;
  dosis: string;
  viaAdministracion: string | null;
  frecuencia: string;
  duracion: string;
  instrucciones: string | null;
  activo: boolean;
  createdAt: string;
}

/** Alta de un medicamento. La nota y el médico se derivan en el backend de la ruta y del token. */
export interface PrescripcionRequest {
  medicamento: string;
  nombreComercial: string | null;
  dosis: string;
  viaAdministracion: string | null;
  frecuencia: string;
  duracion: string;
  instrucciones: string | null;
}
