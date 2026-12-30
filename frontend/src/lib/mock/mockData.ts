import type { Usuario } from '@/features/usuarios/usuarios.types';
import type { Cita } from '@/features/citas/citas.types';
import type { Consultorio } from '@/features/consultorios/consultorios.types';
import type { Cie10Codigo } from '@/features/expediente/cie10.types';
import type { NotaConsulta } from '@/features/expediente/expediente.types';
import type { HistoriaClinica } from '@/features/expediente/historiaClinica.types';
import type { Prescripcion } from '@/features/expediente/prescripcion.types';
import type { HorarioMedico, Medico } from '@/features/medicos/medicos.types';
import type { Organizacion } from '@/features/organizaciones/organizaciones.types';
import type { Paciente } from '@/features/pacientes/pacientes.types';
import type { Pago } from '@/features/pagos/pagos.types';

export const mockOrganization: Organizacion = {
  id: 'org-001',
  nombre: 'Clínica Médica San Rafael',
  plan: 'CLINICA',
  activo: true,
  createdAt: new Date('2026-01-01').toISOString(),
};

export const mockUsers: Usuario[] = [
  {
    id: 'usr-admin-1',
    organizacionId: 'org-001',
    email: 'admin@sanrafael.com',
    rol: 'ADMIN',
    activo: true,
    createdAt: new Date('2026-01-01').toISOString(),
  },
  {
    id: 'usr-doc-1',
    organizacionId: 'org-001',
    medicoId: 'med-001',
    nombre: 'Dra. Elena Ruiz Morales',
    email: 'dra.elena@sanrafael.com',
    rol: 'MEDICO',
    activo: true,
    createdAt: new Date('2026-01-02').toISOString(),
  },
  {
    id: 'usr-doc-2',
    organizacionId: 'org-001',
    medicoId: 'med-002',
    nombre: 'Dr. Roberto Vargas Silva',
    email: 'dr.roberto@sanrafael.com',
    rol: 'MEDICO',
    activo: true,
    createdAt: new Date('2026-01-03').toISOString(),
  },
];

export const mockClinicRooms: Consultorio[] = [
  {
    id: 'room-101',
    organizacionId: 'org-001',
    nombre: 'Consultorio 101 - Medicina General',
    direccion: 'Planta Baja, Pasillo Central',
    telefono: '951-501-2001',
    activo: true,
    createdAt: new Date('2026-01-01').toISOString(),
  },
  {
    id: 'room-102',
    organizacionId: 'org-001',
    nombre: 'Consultorio 102 - Pediatría y Nutrición',
    direccion: 'Planta Alta, Módulo B',
    telefono: '951-501-2002',
    activo: true,
    createdAt: new Date('2026-01-01').toISOString(),
  },
];

// `duracionConsultaMin` no existe en `MedicoResponse`: la duración real vive por bloque en
// `HorarioMedico.duracionConsulta`. Se conserva aquí solo como atajo del mock: el alta de cita del
// contrato no envía la duración, así que el adaptador la hereda del bloque que contiene la hora (o
// de este valor si la fecha cae fuera de todo bloque).
export const mockDoctors: (Medico & { duracionConsultaMin?: number })[] = [
  {
    id: 'med-001',
    organizacionId: 'org-001',
    consultorioId: 'room-101',
    nombre: 'Dra. Elena Ruiz Morales',
    especialidad: 'Medicina General',
    cedula: 'CED-10928374',
    telefono: '951-111-2233',
    tarifaBase: 500,
    duracionConsultaMin: 30,
    activo: true,
  },
  {
    id: 'med-002',
    organizacionId: 'org-001',
    consultorioId: 'room-102',
    nombre: 'Dr. Roberto Vargas Silva',
    especialidad: 'Pediatría y Control Infantil',
    cedula: 'CED-55667788',
    telefono: '951-444-5566',
    tarifaBase: 700,
    duracionConsultaMin: 45,
    activo: true,
  },
];

export const mockDoctorSchedules: HorarioMedico[] = [
  // Dra. Elena atiende de lunes a viernes 09:00 a 14:00, y el jueves en el consultorio 102: el
  // caso que motivó el consultorio por bloque (cuatro días en un aula, uno en otra).
  ...[1, 2, 3, 5].map((dia) => ({
    id: `sch-elena-${dia}`,
    medicoId: 'med-001',
    consultorioId: 'room-101',
    consultorioNombre: 'Consultorio 101 - Medicina General',
    diaSemana: dia,
    horaInicio: '09:00:00',
    horaFin: '14:00:00',
    duracionConsulta: 30 as const,
  })),
  {
    id: 'sch-elena-4',
    medicoId: 'med-001',
    consultorioId: 'room-102',
    consultorioNombre: 'Consultorio 102 - Pediatría y Nutrición',
    diaSemana: 4,
    horaInicio: '09:00:00',
    horaFin: '14:00:00',
    duracionConsulta: 30 as const,
  },
  // Dr. Roberto (Lunes, Miércoles, Viernes 10:00 a 16:00)
  ...[1, 3, 5].map((dia) => ({
    id: `sch-roberto-${dia}`,
    medicoId: 'med-002',
    consultorioId: 'room-102',
    consultorioNombre: 'Consultorio 102 - Pediatría y Nutrición',
    diaSemana: dia,
    horaInicio: '10:00:00',
    horaFin: '16:00:00',
    duracionConsulta: 45 as const,
  })),
];

/**
 * Vínculos médico-consultorio del mock: refleja la tabla `medico_consultorio` del backend.
 *
 * El consultorio principal de cada médico figura asignado —el backend lo asigna al crear el
 * médico— y la Dra. Elena tiene además el 102, que es donde atiende el jueves.
 */
export const mockMedicoConsultorios: { medicoId: string; consultorioId: string }[] = [
  { medicoId: 'med-001', consultorioId: 'room-101' },
  { medicoId: 'med-001', consultorioId: 'room-102' },
  { medicoId: 'med-002', consultorioId: 'room-102' },
];

/**
 * Directorio simulado de pacientes.
 *
 * La ficha va en **campos planos** (S6), la misma forma que devuelve `PacienteResponse`: el
 * parentesco es su propio campo y no va embebido en el nombre del responsable, que es como estaba
 * cuando el backend todavía no lo declaraba.
 */
export const mockPatients: Paciente[] = [
  {
    id: 'pac-001',
    organizacionId: 'org-001',
    nombre: 'María del Carmen Sánchez Gómez',
    telefono: '951-234-5678',
    fechaNacimiento: '1988-05-14',
    sexo: 'F',
    email: 'carmen.sanchez@email.com',
    notas: 'Alergia conocida a la Penicilina.',
    activo: true,
    createdAt: new Date('2026-02-10').toISOString(),
    curp: 'SAGC880514MOCMRL09',
    ocupacion: 'Docente de Secundaria',
    domicilio: 'Calle Benito Juárez 402, Centro, Oaxaca, Oax.',
    nombreResponsable: 'Carlos Sánchez',
    telefonoResponsable: '951-987-6543',
    parentesco: 'Hermano',
  },
  {
    id: 'pac-002',
    organizacionId: 'org-001',
    nombre: 'Juan Carlos Pérez Hernández',
    telefono: '951-345-6789',
    fechaNacimiento: '1975-11-22',
    sexo: 'M',
    email: 'jcperez@email.com',
    notas: 'Hipertensión arterial controlada.',
    activo: true,
    createdAt: new Date('2026-02-15').toISOString(),
    curp: 'PEHJ751122HOCRN03',
    ocupacion: 'Contador Público',
    domicilio: 'Av. Las Palmas 120, Col. Reforma, Oaxaca, Oax.',
    nombreResponsable: 'Ana Laura Gómez',
    telefonoResponsable: '951-654-3210',
    parentesco: 'Esposa',
  },
  {
    id: 'pac-003',
    organizacionId: 'org-001',
    nombre: 'Mateo López Díaz',
    telefono: '951-456-7890',
    fechaNacimiento: '2020-03-08',
    sexo: 'M',
    email: 'mama.mateo@email.com',
    notas: 'Paciente pediátrico en esquema de vacunación.',
    activo: true,
    createdAt: new Date('2026-03-01').toISOString(),
    curp: 'LODM200308HOCPN01',
    ocupacion: 'Estudiante preescolar',
    domicilio: 'Privada Los Pinos 14, Santa Rosa Panzacola, Oaxaca.',
    nombreResponsable: 'Lorena Díaz Ruiz',
    telefonoResponsable: '951-456-7890',
    parentesco: 'Madre',
  },
];

export const mockAppointments: Cita[] = [
  {
    id: 'apt-001',
    organizacionId: 'org-001',
    pacienteId: 'pac-001',
    medicoId: 'med-001',
    consultorioId: 'room-101',
    fechaHora: new Date(new Date().setHours(10, 0, 0, 0)).toISOString(),
    duracionMin: 30,
    estado: 'CONFIRMADA',
    motivo: 'Seguimiento de control de presión y cefalea intermitente',
    motivoCancelacion: null,
    canceladaEn: null,
    canceladaPor: null,
    citaOrigenId: null,
    createdAt: new Date('2026-03-10').toISOString(),
  },
  {
    id: 'apt-002',
    organizacionId: 'org-001',
    pacienteId: 'pac-002',
    medicoId: 'med-001',
    consultorioId: 'room-101',
    fechaHora: new Date(new Date().setHours(11, 0, 0, 0)).toISOString(),
    duracionMin: 30,
    estado: 'SIN_CONFIRMAR',
    motivo: 'Revisión general y fatiga persistente',
    motivoCancelacion: null,
    canceladaEn: null,
    canceladaPor: null,
    citaOrigenId: null,
    createdAt: new Date('2026-03-11').toISOString(),
  },
  {
    id: 'apt-003',
    organizacionId: 'org-001',
    pacienteId: 'pac-003',
    medicoId: 'med-002',
    consultorioId: 'room-102',
    fechaHora: new Date(new Date().setHours(12, 0, 0, 0)).toISOString(),
    duracionMin: 45,
    estado: 'CONFIRMADA',
    motivo: 'Control de crecimiento de los 6 años y certificado médico',
    motivoCancelacion: null,
    canceladaEn: null,
    canceladaPor: null,
    citaOrigenId: null,
    createdAt: new Date('2026-03-12').toISOString(),
  },
];

export const mockPayments: Pago[] = [
  {
    id: 'pay-001',
    organizacion_id: 'org-001',
    cita_id: 'apt-001',
    monto: 500,
    metodo: 'EFECTIVO',
    concepto: 'Consulta General - Dra. Elena Ruiz',
    estado: 'PAGADO',
    pagado_en: new Date().toISOString(),
    created_at: new Date().toISOString(),
  },
  {
    id: 'pay-002',
    organizacion_id: 'org-001',
    cita_id: 'apt-002',
    monto: 500,
    metodo: 'TRANSFERENCIA',
    concepto: 'Consulta General - Dra. Elena Ruiz',
    estado: 'PENDIENTE',
    created_at: new Date().toISOString(),
  },
];

/**
 * Notas de consulta del mock, con la forma de `NotaConsultaResponse` y sus ocho campos en orden.
 *
 * Son las filas que la pestaña de notas del expediente lee por paciente y rango: sin ellas, en
 * `pnpm dev` con mocks la pantalla se vería vacía (o con su error de lectura). La original está
 * cerrada y su corrección es una fila aparte enlazada por `correccionDe`, que es como las devuelve
 * el backend: una corrección nunca reescribe la nota corregida. La última queda en borrador para
 * poder ejercitar la edición en desarrollo.
 *
 * La cita es solo el ancla de la nota y la agenda de esta fixture cubre únicamente la jornada de
 * hoy, así que las notas apuntan a esas citas. Escribir una nota **nueva** sí exige una cita
 * `ATENDIDA`, y esa regla la aplica el adaptador, no la fixture.
 */
const DIA_MS = 86_400_000;
const haceDias = (dias: number) => new Date(Date.now() - DIA_MS * dias).toISOString();

export const mockNotasConsulta: NotaConsulta[] = [
  {
    id: 'note-001',
    citaId: 'apt-001',
    pacienteId: 'pac-001',
    autorId: 'usr-doc-1',
    autorNombre: 'Dra. Elena Ruiz Morales',
    contenido:
      'Paciente femenina de 38 años con cefalea holocraneana de tres días de evolución, EVA 6/10. ' +
      'Signos vitales estables y exploración sin hallazgos de alarma.',
    tallaCm: 162,
    pesoKg: 61.5,
    temperaturaC: 36.6,
    taSistolica: 118,
    taDiastolica: 76,
    frecuenciaCardiaca: 78,
    frecuenciaRespiratoria: 16,
    diagnosticoCie10: 'G44.2',
    diagnosticoCie10Descripcion: 'Cefalea debida a tensión',
    diagnosticoTexto: 'Cefalea tensional primaria, secundaria a estrés laboral',
    tratamiento:
      'Paracetamol 500 mg vía oral cada 8 horas por tres días, hidratación abundante y reducción ' +
      'de pantallas.',
    cerradaEn: haceDias(5),
    correccionDe: null,
    createdAt: haceDias(5),
  },
  {
    id: 'note-002',
    citaId: 'apt-001',
    pacienteId: 'pac-001',
    autorId: 'usr-doc-1',
    autorNombre: 'Dra. Elena Ruiz Morales',
    contenido:
      'Corrección: el paracetamol se indica 500 mg cada 8 h sin exceder 3 g al día. Se agrega ' +
      'control en consulta si la cefalea persiste más de una semana.',
    tallaCm: null,
    pesoKg: null,
    temperaturaC: null,
    taSistolica: null,
    taDiastolica: null,
    frecuenciaCardiaca: null,
    frecuenciaRespiratoria: null,
    diagnosticoCie10: null,
    diagnosticoCie10Descripcion: null,
    diagnosticoTexto: null,
    tratamiento: null,
    cerradaEn: haceDias(4),
    correccionDe: 'note-001',
    createdAt: haceDias(4),
  },
  {
    id: 'note-003',
    citaId: 'apt-002',
    pacienteId: 'pac-002',
    autorId: 'usr-doc-1',
    autorNombre: 'Dra. Elena Ruiz Morales',
    contenido:
      'Revisión general por fatiga persistente. Se solicita biometría hemática y perfil tiroideo; ' +
      'se ajusta el tratamiento antihipertensivo en la próxima consulta.',
    tallaCm: 170,
    pesoKg: 82,
    temperaturaC: 36.8,
    taSistolica: 138,
    taDiastolica: 88,
    frecuenciaCardiaca: 82,
    frecuenciaRespiratoria: 18,
    diagnosticoCie10: 'I10',
    diagnosticoCie10Descripcion: 'Hipertensión esencial (primaria)',
    diagnosticoTexto: 'Hipertensión arterial sistémica, control subóptimo',
    tratamiento: 'Se mantiene antihipertensivo actual; control en dos semanas con laboratorios.',
    cerradaEn: haceDias(2),
    correccionDe: null,
    createdAt: haceDias(2),
  },
  {
    id: 'note-004',
    citaId: 'apt-003',
    pacienteId: 'pac-003',
    autorId: 'usr-doc-2',
    autorNombre: 'Dr. Roberto Vargas Silva',
    contenido:
      'Control de crecimiento de los 6 años. Peso y talla en percentil 50, esquema de vacunación ' +
      'completo. Se expide certificado médico escolar.',
    tallaCm: 118,
    pesoKg: 22,
    temperaturaC: null,
    taSistolica: null,
    taDiastolica: null,
    frecuenciaCardiaca: null,
    frecuenciaRespiratoria: null,
    diagnosticoCie10: 'Z00.0',
    diagnosticoCie10Descripcion: 'Examen médico general',
    diagnosticoTexto: 'Niño sano, control de crecimiento',
    tratamiento: 'Sin tratamiento farmacológico; próximo control en seis meses.',
    cerradaEn: null,
    correccionDe: null,
    createdAt: haceDias(1),
  },
];

/** Catálogo CIE-10 para `GET /cie10/buscar`: lo siembra la migración, aquí lo siembra el mock. */
export const mockCie10Catalog: Cie10Codigo[] = [
  { codigo: 'G44.2', descripcion: 'Cefalea debida a tensión' },
  { codigo: 'I10', descripcion: 'Hipertensión esencial (primaria)' },
  { codigo: 'E11.9', descripcion: 'Diabetes mellitus tipo 2 sin mención de complicación' },
  { codigo: 'J00', descripcion: 'Rinofaringitis aguda [resfriado común]' },
  { codigo: 'K29.7', descripcion: 'Gastritis, no especificada' },
  { codigo: 'J02.9', descripcion: 'Faringitis aguda, no especificada' },
  { codigo: 'Z00.0', descripcion: 'Examen médico general' },
];

/** Receta estructurada de `note-001`, para `GET /notas/{notaId}/prescripciones`. */
export const mockPrescripciones: Prescripcion[] = [
  {
    id: 'rx-001',
    notaConsultaId: 'note-001',
    medicamento: 'Paracetamol',
    nombreComercial: 'Tempra',
    dosis: '500 mg',
    viaAdministracion: 'Oral',
    frecuencia: 'Cada 8 horas',
    duracion: '3 días',
    instrucciones: 'Tomar después de los alimentos. Suspender al ceder el dolor.',
    activo: true,
    createdAt: haceDias(5),
  },
];

/** Antecedentes de `pac-001`, para `GET/PUT /pacientes/{pacienteId}/historia-clinica`. */
export const mockHistoriasClinicas: HistoriaClinica[] = [
  {
    pacienteId: 'pac-001',
    antecedentesHeredofamiliares: 'Madre con hipertensión arterial. Padre sano.',
    antecedentesPersonalesPatologicos: 'Sin cirugías previas. Alérgica a penicilina.',
    antecedentesPersonalesNoPatologicos: 'No fuma. Alcohol ocasional. Ejercicio dos veces por semana.',
    autorId: 'usr-doc-1',
    actualizadaEn: haceDias(5),
  },
];
