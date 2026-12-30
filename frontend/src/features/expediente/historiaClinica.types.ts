// Tipos TypeScript de los antecedentes del paciente: el contrato real de `HistoriaClinicaController`.
//
// Una fila por paciente (no por nota): nace en la primera edición que haga un médico, así que antes
// de esa edición los tres antecedentes, el autor y la fecha viajan en `null` — no es un 404, el
// paciente existe.

export interface HistoriaClinica {
  pacienteId: string;
  antecedentesHeredofamiliares: string | null;
  antecedentesPersonalesPatologicos: string | null;
  /** Incluye las alergias: el contrato no las separa en un campo propio. */
  antecedentesPersonalesNoPatologicos: string | null;
  /** Cuenta que firmó la última edición; `null` si todavía no se ha editado. */
  autorId: string | null;
  actualizadaEn: string | null;
}

/** Cuerpo de `PUT /pacientes/{pacienteId}/historia-clinica`: los tres antecedentes, cada uno opcional. */
export interface HistoriaClinicaRequest {
  antecedentesHeredofamiliares: string | null;
  antecedentesPersonalesPatologicos: string | null;
  antecedentesPersonalesNoPatologicos: string | null;
}
