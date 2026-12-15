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
import { AUTOR_NO_IDENTIFICADO } from '@/features/expediente/autoria';
import type { Prescripcion } from '@/features/expediente/prescripcion.types';

const MARGEN = 14;
const ANCHO_UTIL = 210 - MARGEN * 2; // A4 en mm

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

function encabezadoEstablecimiento(doc: jsPDF, organizacion: Organizacion, titulo: string) {
  doc.setFontSize(14);
  doc.setFont('helvetica', 'bold');
  doc.text(organizacion.nombre, MARGEN, 18);
  doc.setFontSize(10);
  doc.setFont('helvetica', 'normal');
  doc.text(titulo, MARGEN, 25);
  doc.setDrawColor(10, 77, 104);
  doc.line(MARGEN, 29, MARGEN + ANCHO_UTIL, 29);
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
  prescripcion: Prescripcion;
  /** Diagnóstico de la nota que originó la receta; `null` si la consulta no cerró en uno. */
  diagnosticoTexto: string | null;
}

const COLOR_PRIMARIO: [number, number, number] = [10, 77, 104]; // #0A4D68
const COLOR_ACENTO: [number, number, number] = [6, 182, 212]; // #06B6D4
const COLOR_ACENTO_CLARO: [number, number, number] = [136, 189, 220]; // #88BDDC

/**
 * Genera y descarga la receta de una prescripción individual con formato de documento clínico
 * (encabezado del establecimiento, datos del paciente, cuerpo de la prescripción y firma del
 * médico — NOM-004: contenido mínimo). Horizontal para aprovechar el ancho en vez de dejar la
 * mitad inferior de una hoja vertical en blanco. No incluye franja de contacto
 * (teléfono/domicilio/redes): la organización real no tiene esos campos en el backend y no se
 * inventan (plan sección 2, guardarraíl 4).
 */
export function descargarRecetaPdf({
  organizacion,
  medico,
  paciente,
  prescripcion,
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

  doc.setDrawColor(203, 213, 225);
  doc.line(MARGEN, y, MARGEN + anchoUtil, y);
  y += 14;

  // Cuerpo de la receta: el espacio que en un talonario queda en blanco para escribir a mano.
  // "Rx" en texto plano: las fuentes estándar de jsPDF (WinAnsi) no incluyen el glifo ℞ y lo
  // sustituyen por un carácter de reemplazo.
  const SANGRIA = 14;
  doc.setFont('helvetica', 'bold');
  doc.setFontSize(14);
  doc.text('Rx', MARGEN, y);
  doc.text(prescripcion.medicamento, MARGEN + SANGRIA, y);
  if (prescripcion.nombreComercial) {
    const anchoMedicamento = doc.getTextWidth(prescripcion.medicamento);
    doc.setFont('helvetica', 'italic');
    doc.setFontSize(11);
    doc.text(`(${prescripcion.nombreComercial})`, MARGEN + SANGRIA + anchoMedicamento + 3, y);
  }
  y += 10;

  doc.setFont('helvetica', 'normal');
  doc.setFontSize(10);
  doc.text(`Dosis: ${prescripcion.dosis}`, MARGEN + SANGRIA, y);
  y += 6;
  if (prescripcion.viaAdministracion) {
    doc.text(`Vía de administración: ${prescripcion.viaAdministracion}`, MARGEN + SANGRIA, y);
    y += 6;
  }
  doc.text(`Frecuencia: ${prescripcion.frecuencia}`, MARGEN + SANGRIA, y);
  y += 6;
  doc.text(`Duración del tratamiento: ${prescripcion.duracion}`, MARGEN + SANGRIA, y);
  y += 6;

  if (prescripcion.instrucciones) {
    doc.setFont('helvetica', 'bold');
    doc.setFontSize(9);
    doc.text('Instrucciones', MARGEN + SANGRIA, y + 4);
    doc.setFont('helvetica', 'normal');
    const lineas = doc.splitTextToSize(prescripcion.instrucciones, anchoUtil - SANGRIA);
    doc.text(lineas, MARGEN + SANGRIA, y + 9);
  }

  // Firma e identificación del médico (NOM-004): nunca al pie como texto suelto, siempre sobre
  // una línea de firma explícita.
  const yFirma = doc.internal.pageSize.getHeight() - 30;
  doc.setDrawColor(11, 28, 48);
  doc.line(MARGEN, yFirma, MARGEN + 80, yFirma);
  doc.setFontSize(9);
  doc.setFont('helvetica', 'normal');
  doc.text('Firma del médico', MARGEN, yFirma + 5);
  doc.setFont('helvetica', 'bold');
  doc.text(identificacionMedico(medico), MARGEN, yFirma + 12);

  // Franja inferior de cierre, puramente decorativa (sin datos de contacto inventados).
  doc.setFillColor(...COLOR_ACENTO_CLARO);
  const altoPagina = doc.internal.pageSize.getHeight();
  doc.rect(0, altoPagina - 8, anchoPagina, 8, 'F');

  doc.save(`receta-${paciente.nombre.replace(/\s+/g, '-')}-${prescripcion.id}.pdf`);
}

export interface DatosExpediente {
  organizacion: Organizacion;
  paciente: Paciente;
  /** Notas del contrato real (`NotaConsulta`): signos vitales, diagnóstico y tratamiento ya viajan
   *  en cada una; no hace falta resolverlos aparte. */
  notas: NotaConsulta[];
  /** Nombre visible de quien firmó cada nota, indexado por `autorId` (la cuenta, no el médico). */
  autoresPorId: Map<string, string>;
}

/**
 * Genera y descarga el expediente clínico de un paciente.
 *
 * Las notas salen del contrato real: `contenido`, signos vitales, diagnóstico CIE-10 y
 * tratamiento, con `cerradaEn` y `correccionDe` tal cual el backend los guarda. No incluye la
 * receta estructurada: esa cuelga de cada nota y se imprime desde su propia consulta, no desde el
 * expediente completo.
 */
export function descargarExpedientePdf({ organizacion, paciente, notas, autoresPorId }: DatosExpediente) {
  const doc = new jsPDF();
  encabezadoEstablecimiento(doc, organizacion, 'Expediente clínico');

  let y = 40;
  doc.setFontSize(10);
  doc.text(`Paciente: ${paciente.nombre}`, MARGEN, y);
  y += 6;
  if (paciente.fechaNacimiento) {
    doc.text(`Fecha de nacimiento: ${paciente.fechaNacimiento}`, MARGEN, y);
    y += 6;
  }
  doc.text(`Generado: ${new Date().toLocaleString('es-MX')}`, MARGEN, y);
  y += 10;

  // ───────────────────────────── Notas de consulta (contrato real)
  doc.setFontSize(12);
  doc.setFont('helvetica', 'bold');
  doc.text('Notas de consulta', MARGEN, y);
  y += 7;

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
    doc.setFontSize(9);
    doc.setFont('helvetica', 'bold');
    doc.text(
      `${new Date(nota.createdAt).toLocaleString('es-MX')} · ${nota.cerradaEn ? 'Cerrada' : 'Borrador'}`,
      MARGEN,
      y,
    );
    doc.setFont('helvetica', 'normal');
    doc.text(autoresPorId.get(nota.autorId) ?? AUTOR_NO_IDENTIFICADO, MARGEN + 90, y);
    y += 6;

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
          `${autoresPorId.get(correccion.autorId) ?? AUTOR_NO_IDENTIFICADO}: ${correccion.contenido}`,
          ANCHO_UTIL,
        );
        doc.text(lineas, MARGEN, y);
        y += lineas.length * 4.5;
      }
    }

    y += 6;
    doc.setDrawColor(226, 232, 240);
    doc.line(MARGEN, y, MARGEN + ANCHO_UTIL, y);
    y += 8;
  }

  doc.save(`expediente-${paciente.nombre.replace(/\s+/g, '-')}.pdf`);
}
