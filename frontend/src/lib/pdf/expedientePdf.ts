// Generación de PDF del expediente clínico y de recetas individuales.
//
// NOM-004-SSA3-2012 exige que cada nota, receta o modificación identifique al personal de salud
// que la generó (nombre, cédula profesional y especialidad): por eso todo documento aquí recibe
// el `Medico` autor y lo imprime, nunca solo un `medico_id` opaco. El resto de NOM-004 (datos del
// establecimiento, paciente, fecha) y el formato de impresión de la receta también se cubren aquí;
// NOM-024-SSA3-2012 (interoperabilidad entre sistemas) queda fuera: es una norma de arquitectura,
// no de contenido de un documento, y no está resuelta por generar un PDF.

import { jsPDF } from 'jspdf';
import type { Paciente } from '@/features/pacientes/pacientes.types';
import type { Medico } from '@/features/medicos/medicos.types';
import type { Organizacion } from '@/features/organizaciones/organizaciones.types';
import type { NotaConsulta } from '@/features/expediente/expediente.types';
import type { HistoriaClinica } from '@/features/expediente/historiaClinica.types';
import type { Prescripcion } from '@/features/expediente/prescripcion.types';
import type { SignosVitales } from '@/features/expediente/signosVitales';

const MARGEN = 14;
const ANCHO_UTIL = 210 - MARGEN * 2; // A4 en mm

const COLOR_PRIMARIO: [number, number, number] = [10, 77, 104]; // #0A4D68
const COLOR_ACENTO: [number, number, number] = [6, 182, 212]; // #06B6D4
const COLOR_ACENTO_CLARO: [number, number, number] = [136, 189, 220]; // #88BDDC
const COLOR_BORDE: [number, number, number] = [203, 213, 225]; // #CBD5E1

function nombreYEspecialidad(medico: Medico | undefined): string {
  if (!medico) return 'Médico no identificado';
  return medico.especialidad ? `${medico.nombre} · ${medico.especialidad}` : medico.nombre;
}

function identificacionMedico(medico: Medico | undefined): string {
  if (!medico) return 'Médico no identificado';
  const cedula = medico.cedula ? ` · Céd. Prof. ${medico.cedula}` : '';
  return `${nombreYEspecialidad(medico)}${cedula}`;
}

function calcularEdad(fechaNacimiento?: string | null): string {
  if (!fechaNacimiento) return '—';
  const nacimiento = new Date(fechaNacimiento);
  const hoy = new Date();
  let edad = hoy.getFullYear() - nacimiento.getFullYear();
  const diasAunNoCumplidos =
    hoy.getMonth() < nacimiento.getMonth() ||
    (hoy.getMonth() === nacimiento.getMonth() && hoy.getDate() < nacimiento.getDate());
  if (diasAunNoCumplidos) edad -= 1;
  return `${edad} años`;
}

function sexoLegible(sexo: Paciente['sexo']): string {
  if (sexo === 'M') return 'Masculino';
  if (sexo === 'F') return 'Femenino';
  if (sexo === 'O') return 'Otro';
  return '—';
}

/** Arma el renglón de signos vitales de la receta con los campos que la nota sí tiene; `null` si
 *  ninguno se registró, para que la receta no imprima una línea vacía. La T/A exige sus dos números
 *  juntos (una sola lectura suelta no dice nada), el resto de los campos son independientes. */
function lineaDeSignosVitales(vitales: SignosVitales): string | null {
  const partes: string[] = [];
  if (vitales.taSistolica.trim() && vitales.taDiastolica.trim()) {
    partes.push(`T/A: ${vitales.taSistolica}/${vitales.taDiastolica} mmHg`);
  }
  if (vitales.temperaturaC.trim()) partes.push(`Temp: ${vitales.temperaturaC}°C`);
  if (vitales.frecuenciaCardiaca.trim()) partes.push(`FC: ${vitales.frecuenciaCardiaca} lpm`);
  if (vitales.frecuenciaRespiratoria.trim()) partes.push(`FR: ${vitales.frecuenciaRespiratoria} rpm`);
  if (vitales.pesoKg.trim()) partes.push(`Peso: ${vitales.pesoKg} kg`);
  if (vitales.tallaCm.trim()) partes.push(`Talla: ${vitales.tallaCm} cm`);
  return partes.length > 0 ? partes.join('   ') : null;
}

/** Encabezado institucional con el mismo lenguaje visual que la receta (franja de color), para que
 *  los documentos del expediente se reconozcan como de la misma clínica. */
function bandaInstitucional(doc: jsPDF, organizacion: Organizacion, titulo: string) {
  const anchoPagina = doc.internal.pageSize.getWidth();

  doc.setFillColor(...COLOR_PRIMARIO);
  doc.rect(0, 0, anchoPagina, 24, 'F');
  doc.setFillColor(...COLOR_ACENTO);
  doc.rect(0, 24, anchoPagina, 2.5, 'F');

  doc.setTextColor(255, 255, 255);
  doc.setFontSize(14);
  doc.setFont('helvetica', 'bold');
  doc.text(organizacion.nombre, MARGEN, 11);

  doc.setTextColor(...COLOR_ACENTO_CLARO);
  doc.setFontSize(10);
  doc.setFont('helvetica', 'normal');
  doc.text(titulo, MARGEN, 18);

  doc.setTextColor(0, 0, 0);
}

/**
 * Caja con borde y un título, para los campos de identificación y antecedentes: el mismo lenguaje
 * de "ficha" que NOM-004 espera, en vez de texto corrido.
 *
 * `campos` son pares etiqueta/valor que se acomodan en dos columnas; `parrafos` son pares
 * etiqueta/texto libre que ocupan el ancho completo, para antecedentes que no caben en una celda
 * corta. La altura de la caja se calcula antes de dibujarla porque jsPDF no reserva espacio solo:
 * sin el cálculo, el borde quedaría del tamaño equivocado o el contenido se saldría de él.
 */
function cajaDeFicha(
  doc: jsPDF,
  titulo: string,
  campos: Array<[string, string]>,
  parrafos: Array<[string, string]>,
  y: number,
): number {
  const colAncho = ANCHO_UTIL / 2;
  const altoFilaCampos = 10;
  const filasCampos = Math.ceil(campos.length / 2);

  const lineasPorParrafo = parrafos.map(
    ([, texto]) => doc.splitTextToSize(texto || '—', ANCHO_UTIL - 6).length,
  );
  const altoParrafos = parrafos.reduce(
    (total, _p, i) => total + 9 + lineasPorParrafo[i] * 4.2,
    0,
  );

  const altoCaja = 9 + filasCampos * altoFilaCampos + altoParrafos + 3;
  const yFinal = asegurarEspacio(doc, y, altoCaja);

  doc.setDrawColor(...COLOR_BORDE);
  doc.setLineWidth(0.3);
  doc.rect(MARGEN, yFinal, ANCHO_UTIL, altoCaja);

  doc.setFont('helvetica', 'bold');
  doc.setFontSize(9);
  doc.setTextColor(...COLOR_PRIMARIO);
  doc.text(titulo.toUpperCase(), MARGEN + 3, yFinal + 6);
  doc.setTextColor(0, 0, 0);

  campos.forEach(([label, valor], i) => {
    const col = i % 2;
    const fila = Math.floor(i / 2);
    const x = MARGEN + 3 + col * colAncho;
    const yCampo = yFinal + 13 + fila * altoFilaCampos;
    doc.setFont('helvetica', 'bold');
    doc.setFontSize(7.5);
    doc.text(label.toUpperCase(), x, yCampo);
    doc.setFont('helvetica', 'normal');
    doc.setFontSize(9.5);
    doc.text(valor || '—', x, yCampo + 4.2);
  });

  let yTexto = yFinal + 9 + filasCampos * altoFilaCampos + 4;
  parrafos.forEach(([label, texto], i) => {
    doc.setFont('helvetica', 'bold');
    doc.setFontSize(7.5);
    doc.text(label.toUpperCase(), MARGEN + 3, yTexto);
    doc.setFont('helvetica', 'normal');
    doc.setFontSize(9);
    const lineas = doc.splitTextToSize(texto || '—', ANCHO_UTIL - 6);
    doc.text(lineas, MARGEN + 3, yTexto + 4.5);
    yTexto += 9 + lineasPorParrafo[i] * 4.2;
  });

  return yFinal + altoCaja + 6;
}

/** Asegura espacio vertical en la página actual; si no alcanza, agrega una nueva y reinicia `y`. */
function asegurarEspacio(doc: jsPDF, y: number, necesario: number): number {
  const altoPagina = doc.internal.pageSize.getHeight();
  if (y + necesario > altoPagina - MARGEN) {
    doc.addPage();
    return MARGEN + 10;
  }
  return y;
}

function escribirParrafo(doc: jsPDF, label: string, texto: string, y: number): number {
  doc.setFont('helvetica', 'bold');
  doc.setFontSize(9);
  doc.text(label, MARGEN, y);
  doc.setFont('helvetica', 'normal');
  const lineas = doc.splitTextToSize(texto || '—', ANCHO_UTIL);
  doc.text(lineas, MARGEN, y + 5);
  return y + 5 + lineas.length * 4.5;
}

export interface DatosReceta {
  organizacion: Organizacion;
  medico: Medico | undefined;
  paciente: Paciente;
  /** Todos los medicamentos a imprimir, ya filtrados por el llamador (solo los activos): la receta
   *  es una sola hoja con todo el tratamiento vigente de la nota, no una por medicamento. */
  prescripciones: Prescripcion[];
  signosVitales: SignosVitales;
  /** Diagnóstico de la nota que originó la receta; `null` si la consulta no cerró en uno. */
  diagnosticoTexto: string | null;
}

/**
 * Genera y descarga la receta de todos los medicamentos activos de una nota en una sola hoja, con
 * formato de documento clínico (encabezado del establecimiento, datos del paciente, signos
 * vitales, cuerpo numerado de la prescripción y firma del médico — NOM-004: contenido mínimo).
 * Horizontal para aprovechar el ancho en vez de dejar la mitad inferior de una hoja vertical en
 * blanco. No incluye franja de contacto (teléfono/domicilio/redes): la organización real no tiene
 * esos campos en el backend y no se inventan (plan sección 2, guardarraíl 4).
 */
export function descargarRecetaPdf({
  organizacion,
  medico,
  paciente,
  prescripciones,
  signosVitales,
  diagnosticoTexto,
}: DatosReceta) {
  const doc = new jsPDF({ orientation: 'landscape' });
  const anchoPagina = doc.internal.pageSize.getWidth();
  const anchoUtil = anchoPagina - MARGEN * 2;

  // Encabezado: franja de color con el establecimiento, el médico y su cédula.
  doc.setFillColor(...COLOR_PRIMARIO);
  doc.rect(0, 0, anchoPagina, 30, 'F');
  doc.setFillColor(...COLOR_ACENTO);
  doc.rect(0, 30, anchoPagina, 3, 'F');

  doc.setTextColor(255, 255, 255);
  doc.setFontSize(16);
  doc.setFont('helvetica', 'bold');
  doc.text(organizacion.nombre, MARGEN, 13);

  doc.setTextColor(...COLOR_ACENTO_CLARO);
  doc.setFontSize(11);
  doc.setFont('helvetica', 'normal');
  doc.text(nombreYEspecialidad(medico), MARGEN, 21);

  doc.setTextColor(255, 255, 255);
  doc.setFontSize(9);
  const textoCedula = `Cédula Profesional: ${medico?.cedula || '—'}`;
  doc.text(textoCedula, anchoPagina - MARGEN - doc.getTextWidth(textoCedula), 11);

  doc.setTextColor(0, 0, 0);

  // Datos del paciente: nunca se deja un campo en blanco esperando que alguien lo complete a
  // mano, se imprime lo que ya se conoce. El diagnóstico es el de la nota que originó la receta.
  let y = 44;
  const anchoCol = anchoUtil / 3;

  const campo = (label: string, valor: string, x: number, yPos: number) => {
    doc.setFont('helvetica', 'bold');
    doc.setFontSize(10);
    doc.text(label, x, yPos);
    doc.setFont('helvetica', 'normal');
    doc.text(valor, x + doc.getTextWidth(label) + 3, yPos);
  };

  campo('Paciente:', paciente.nombre, MARGEN, y);
  campo('Edad:', calcularEdad(paciente.fechaNacimiento), MARGEN + anchoCol, y);
  campo('Fecha:', new Date().toLocaleDateString('es-MX'), MARGEN + anchoCol * 2, y);
  y += 8;

  const textoDiagnostico = diagnosticoTexto || '—';
  doc.setFont('helvetica', 'bold');
  doc.setFontSize(10);
  doc.text('Diagnóstico:', MARGEN, y);
  doc.setFont('helvetica', 'normal');
  doc.text(
    doc.splitTextToSize(textoDiagnostico, anchoUtil - doc.getTextWidth('Diagnóstico:') - 3),
    MARGEN + doc.getTextWidth('Diagnóstico:') + 3,
    y,
  );
  y += 10;

  const lineaVitales = lineaDeSignosVitales(signosVitales);
  if (lineaVitales) {
    doc.setFont('helvetica', 'bold');
    doc.setFontSize(10);
    doc.text('Signos vitales:', MARGEN, y);
    doc.setFont('helvetica', 'normal');
    doc.setFontSize(9.5);
    doc.text(lineaVitales, MARGEN + doc.getTextWidth('Signos vitales:') + 3, y);
    y += 10;
  }

  doc.setDrawColor(203, 213, 225);
  doc.line(MARGEN, y, MARGEN + anchoUtil, y);
  y += 14;

  // Cuerpo de la receta: un bloque numerado por medicamento, el espacio que en un talonario queda
  // en blanco para escribir a mano. "Rx" en texto plano: las fuentes estándar de jsPDF (WinAnsi) no
  // incluyen el glifo ℞ y lo sustituyen por un carácter de reemplazo.
  const SANGRIA = 14;
  doc.setFont('helvetica', 'bold');
  doc.setFontSize(14);
  doc.text('Rx', MARGEN, y);
  y += 10;

  prescripciones.forEach((prescripcion, indice) => {
    // Dosis, vía, frecuencia y duración como una sola indicación en prosa —"Tomar 300 mg vía oral,
    // cada 6 horas, durante 6 días."—, igual que se escribe en un talonario real, en vez de cuatro
    // renglones etiquetados que solo alargan la hoja sin agregar claridad.
    const viaTexto = prescripcion.viaAdministracion
      ? ` vía ${prescripcion.viaAdministracion.toLowerCase()}`
      : '';
    let parrafo =
      `Tomar ${prescripcion.dosis}${viaTexto}, ${prescripcion.frecuencia.toLowerCase()}, ` +
      `durante ${prescripcion.duracion}.`;
    if (prescripcion.instrucciones) {
      parrafo += ` ${prescripcion.instrucciones}`;
    }
    const lineasParrafo = doc.splitTextToSize(parrafo, anchoUtil - SANGRIA);
    const altoBloque = 8 + lineasParrafo.length * 5 + 8;
    y = asegurarEspacio(doc, y, altoBloque);

    doc.setFont('helvetica', 'bold');
    doc.setFontSize(13);
    const numero = `${indice + 1}.`;
    doc.text(numero, MARGEN, y);
    doc.text(prescripcion.medicamento, MARGEN + SANGRIA, y);
    if (prescripcion.nombreComercial) {
      const anchoMedicamento = doc.getTextWidth(prescripcion.medicamento);
      doc.setFont('helvetica', 'italic');
      doc.setFontSize(10);
      doc.text(`(${prescripcion.nombreComercial})`, MARGEN + SANGRIA + anchoMedicamento + 3, y);
    }
    y += 8;

    doc.setFont('helvetica', 'normal');
    doc.setFontSize(10);
    doc.text(lineasParrafo, MARGEN + SANGRIA, y);
    y += lineasParrafo.length * 5 + 8;
  });

  // Firma e identificación del médico (NOM-004): nunca al pie como texto suelto, siempre sobre
  // una línea de firma explícita. Con una receta corta conserva la posición clásica cerca del pie
  // de hoja (el espacio en blanco de un talonario); con una larga va justo después del último
  // medicamento, y solo abre una página nueva —arrancando cerca de su margen superior, no al fondo—
  // cuando de verdad no alcanza, para no dejar una hoja casi vacía solo por la firma.
  const altoPagina = doc.internal.pageSize.getHeight();
  const posicionClasica = altoPagina - 30;
  y += 14;
  let yFirma: number;
  if (y + 20 > altoPagina - MARGEN) {
    doc.addPage();
    yFirma = MARGEN + 16;
  } else {
    yFirma = Math.max(y, posicionClasica);
  }
  doc.setDrawColor(11, 28, 48);
  doc.line(MARGEN, yFirma, MARGEN + 80, yFirma);
  doc.setFontSize(9);
  doc.setFont('helvetica', 'normal');
  doc.text('Firma del médico', MARGEN, yFirma + 5);
  doc.setFont('helvetica', 'bold');
  doc.text(identificacionMedico(medico), MARGEN, yFirma + 12);

  // Franja inferior de cierre, puramente decorativa (sin datos de contacto inventados).
  doc.setFillColor(...COLOR_ACENTO_CLARO);
  doc.rect(0, altoPagina - 8, anchoPagina, 8, 'F');

  const fecha = new Date().toISOString().slice(0, 10);
  doc.save(`receta-${paciente.nombre.replace(/\s+/g, '-')}-${fecha}.pdf`);
}

export interface DatosExpediente {
  organizacion: Organizacion;
  paciente: Paciente;
  /** Notas del contrato real (`NotaConsulta`): signos vitales, diagnóstico y tratamiento ya viajan
   *  en cada una; no hace falta resolverlos aparte. El nombre de quien firma también viaja ya
   *  resuelto (`autorNombre`): el cliente no tiene directorio propio para resolverlo. */
  notas: NotaConsulta[];
  /** Antecedentes del paciente (`HistoriaClinica`); sus tres campos son `null` si todavía no se
   *  registraron, lo mismo que muestra la pestaña Consulta. */
  historiaClinica: HistoriaClinica;
}

/** Un antecedente cuenta como registrado si trae texto; `null` o vacío no ocupan espacio en el
 *  documento en vez de imprimir tres guiones seguidos. */
function hayAntecedentes(historia: HistoriaClinica): boolean {
  return Boolean(
    historia.antecedentesHeredofamiliares?.trim() ||
      historia.antecedentesPersonalesPatologicos?.trim() ||
      historia.antecedentesPersonalesNoPatologicos?.trim(),
  );
}

/**
 * Genera y descarga el expediente clínico de un paciente con el formato de una historia clínica
 * formal (NOM-004): encabezado institucional, ficha de identificación, antecedentes y notas de
 * consulta en secciones delimitadas, no como texto corrido.
 *
 * Las notas salen del contrato real: `contenido`, signos vitales, diagnóstico CIE-10 y
 * tratamiento, con `cerradaEn` y `correccionDe` tal cual el backend los guarda. No incluye la
 * receta estructurada: esa cuelga de cada nota y se imprime desde su propia consulta, no desde el
 * expediente completo.
 */
export function descargarExpedientePdf({
  organizacion,
  paciente,
  notas,
  historiaClinica,
}: DatosExpediente) {
  const doc = new jsPDF();
  bandaInstitucional(doc, organizacion, 'Expediente clínico (NOM-004)');

  let y = 34;
  y = cajaDeFicha(
    doc,
    'Ficha de identificación',
    [
      ['Nombre', paciente.nombre],
      ['Fecha de nacimiento', paciente.fechaNacimiento ?? '—'],
      ['Edad', calcularEdad(paciente.fechaNacimiento)],
      ['Sexo', sexoLegible(paciente.sexo)],
      ['CURP', paciente.curp ?? '—'],
      ['Teléfono', paciente.telefono ?? '—'],
      ['Ocupación', paciente.ocupacion ?? '—'],
      ['Domicilio', paciente.domicilio ?? '—'],
    ],
    [],
    y,
  );

  if (hayAntecedentes(historiaClinica)) {
    y = cajaDeFicha(
      doc,
      'Antecedentes',
      [],
      [
        ['Heredofamiliares', historiaClinica.antecedentesHeredofamiliares ?? ''],
        ['Personales patológicos', historiaClinica.antecedentesPersonalesPatologicos ?? ''],
        ['Personales no patológicos', historiaClinica.antecedentesPersonalesNoPatologicos ?? ''],
      ],
      y,
    );
  }

  doc.setFontSize(8);
  doc.setFont('helvetica', 'normal');
  doc.setTextColor(100, 116, 139);
  doc.text(`Generado: ${new Date().toLocaleString('es-MX')}`, MARGEN, y);
  doc.setTextColor(0, 0, 0);
  y += 8;

  // ───────────────────────────── Notas de consulta (contrato real)
  doc.setFontSize(12);
  doc.setFont('helvetica', 'bold');
  doc.setTextColor(...COLOR_PRIMARIO);
  doc.text('Notas de consulta', MARGEN, y);
  doc.setTextColor(0, 0, 0);
  y += 2;
  doc.setDrawColor(...COLOR_ACENTO);
  doc.setLineWidth(0.6);
  doc.line(MARGEN, y, MARGEN + 40, y);
  doc.setLineWidth(0.3);
  y += 6;

  const notasOrdenadas = [...notas].sort(
    (a, b) => Date.parse(a.createdAt) - Date.parse(b.createdAt),
  );
  const notasOriginales = notasOrdenadas.filter((nota) => nota.correccionDe === null);
  const correccionesDe = (id: string) =>
    notasOrdenadas.filter((nota) => nota.correccionDe === id);

  if (notasOrdenadas.length === 0) {
    doc.setFont('helvetica', 'normal');
    doc.setFontSize(9);
    doc.text('Sin notas registradas.', MARGEN, y);
    y += 8;
  }

  for (const nota of notasOriginales) {
    y = asegurarEspacio(doc, y, 40);

    // Encabezado de la nota sobre una franja tenue: separa cada consulta de la siguiente sin
    // depender solo de una línea delgada al final.
    doc.setFillColor(241, 245, 249);
    doc.rect(MARGEN, y - 4.5, ANCHO_UTIL, 7, 'F');
    doc.setFontSize(9);
    doc.setFont('helvetica', 'bold');
    doc.text(
      `${new Date(nota.createdAt).toLocaleString('es-MX')} · ${nota.cerradaEn ? 'Cerrada' : 'Borrador'}`,
      MARGEN + 2,
      y,
    );
    doc.setFont('helvetica', 'normal');
    doc.text(nota.autorNombre, MARGEN + 90, y);
    y += 7;

    y = asegurarEspacio(doc, y, 20);
    y = escribirParrafo(doc, 'Contenido', nota.contenido, y);

    if (nota.diagnosticoTexto) {
      y = asegurarEspacio(doc, y, 12);
      const textoDiagnostico = nota.diagnosticoCie10
        ? `${nota.diagnosticoTexto} (CIE-10 ${nota.diagnosticoCie10}: ${nota.diagnosticoCie10Descripcion})`
        : nota.diagnosticoTexto;
      y = escribirParrafo(doc, 'Diagnóstico', textoDiagnostico, y);
    }
    if (nota.tratamiento) {
      y = asegurarEspacio(doc, y, 12);
      y = escribirParrafo(doc, 'Tratamiento', nota.tratamiento, y);
    }

    const correcciones = correccionesDe(nota.id);
    if (correcciones.length > 0) {
      y = asegurarEspacio(doc, y, 10 + correcciones.length * 5);
      doc.setFont('helvetica', 'bold');
      doc.setFontSize(9);
      doc.text('Correcciones', MARGEN, y);
      y += 5;
      doc.setFont('helvetica', 'normal');
      for (const correccion of correcciones) {
        const lineas = doc.splitTextToSize(
          `${correccion.autorNombre}: ${correccion.contenido}`,
          ANCHO_UTIL,
        );
        doc.text(lineas, MARGEN, y);
        y += lineas.length * 4.5;
      }
    }

    y += 6;
    doc.setDrawColor(...COLOR_BORDE);
    doc.line(MARGEN, y, MARGEN + ANCHO_UTIL, y);
    y += 8;
  }

  doc.save(`expediente-${paciente.nombre.replace(/\s+/g, '-')}.pdf`);
}
