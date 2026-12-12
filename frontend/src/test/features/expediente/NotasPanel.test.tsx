import { fireEvent, screen, waitFor } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { NotasPanel } from '@/features/expediente/NotasPanel';
import { expedienteService } from '@/features/expediente/expediente.service';
import type { Cita } from '@/features/citas/citas.types';
import type { NotaConsulta } from '@/features/expediente/expediente.types';
import { renderConQueryClient } from '@/test/testUtils';

/**
 * F6 · la nota de consulta en la pantalla, contra el contrato real.
 *
 * La nota ya no es `SoapNote`: es `NotaConsulta` con `contenido` libre, `cerradaEn` nulo mientras
 * sea borrador y `correccionDe` para la fila aparte. Aquí se fija lo que la pantalla decide con
 * esos tres campos: qué se puede editar (solo el borrador), qué se puede corregir (solo la
 * original cerrada), que el cierre se pueda repetir sin convertirlo en error y que un rechazo del
 * backend se lea con **su** mensaje, no con el genérico.
 *
 * El servicio está mockeado a propósito: lo que se prueba es la conducta de la pantalla con la
 * respuesta del contrato, no el cableado HTTP, que vive en `expediente.service.ts`.
 */

vi.mock('@/features/expediente/expediente.service', () => ({
  expedienteService: {
    crearNota: vi.fn(),
    listarPorCita: vi.fn(),
    buscarPorId: vi.fn(),
    listarPorPaciente: vi.fn(),
    actualizar: vi.fn(),
    cerrar: vi.fn(),
    corregir: vi.fn(),
  },
}));

const listarPorPaciente = vi.mocked(expedienteService.listarPorPaciente);
const crearNota = vi.mocked(expedienteService.crearNota);
const actualizar = vi.mocked(expedienteService.actualizar);
const cerrar = vi.mocked(expedienteService.cerrar);
const corregir = vi.mocked(expedienteService.corregir);

const PACIENTE_ID = 'pac-0001';

/** Rango del historial que la página calcula una vez y reparte a las pestañas. */
const RANGO = { desde: '2021-03-10T00:00:00.000Z', hasta: '2026-03-11T00:00:00.000Z' };

const CITA_ATENDIDA: Cita = {
  id: 'apt-atendida',
  organizacionId: 'org-001',
  pacienteId: PACIENTE_ID,
  medicoId: 'med-0001',
  consultorioId: 'con-0001',
  fechaHora: '2026-03-10T16:00:00.000Z',
  duracionMin: 30,
  estado: 'ATENDIDA',
  motivo: 'Dolor lumbar',
  motivoCancelacion: null,
  canceladaEn: null,
  canceladaPor: null,
  citaOrigenId: null,
  createdAt: '2026-03-01T10:00:00.000Z',
};

/** Segunda atención del mismo paciente: la nota debe ir a la que se elige, no a la primera. */
const OTRA_CITA_ATENDIDA: Cita = {
  ...CITA_ATENDIDA,
  id: 'apt-atendida-2',
  fechaHora: '2026-03-12T16:00:00.000Z',
  motivo: 'Control de seguimiento',
};

const BORRADOR: NotaConsulta = {
  id: 'nota-borrador',
  citaId: CITA_ATENDIDA.id,
  pacienteId: PACIENTE_ID,
  autorId: 'usr-doc-1',
  contenido: 'Dolor lumbar de dos semanas, sin irradiación.',
  cerradaEn: null,
  correccionDe: null,
  createdAt: '2026-03-10T16:30:00.000Z',
};

const CERRADA: NotaConsulta = {
  ...BORRADOR,
  id: 'nota-cerrada',
  contenido: 'Control de presión arterial en consulta.',
  cerradaEn: '2026-03-10T17:00:00.000Z',
};

const CORRECCION: NotaConsulta = {
  ...CERRADA,
  id: 'nota-correccion',
  contenido: 'Fe de errata: la dosis indicada fue de 500 mg.',
  correccionDe: CERRADA.id,
  createdAt: '2026-03-10T18:00:00.000Z',
};

/** Mensajes reales del backend, para no inventar un rechazo que no existe. */
const MENSAJE_NOTA_CERRADA =
  'La nota de consulta está cerrada y su contenido ya no se reescribe: lo que se enmienda se agrega como una corrección de esa nota';
const MENSAJE_SEGUNDA_ORIGINAL =
  'Esta cita ya tiene su nota de consulta. Cada cita tiene una sola nota original, y lo que se enmienda se agrega como una corrección de esa nota';

/** Rechazo con la forma que lee `mensajeDelBackend` (`ErrorResponse.mensaje`). */
function rechazoHttp(estado: number, mensaje: string): Error {
  return Object.assign(new Error(`Request failed with status code ${estado}`), {
    config: { method: 'post', url: '/notas' },
    response: { status: estado, data: { codigo: estado, error: 'Conflict', mensaje } },
  });
}

function pintar(citasAtendidas: Cita[] = [CITA_ATENDIDA], puedeRegistrar = true) {
  return renderConQueryClient(
    <NotasPanel
      pacienteId={PACIENTE_ID}
      pacienteNombre="María del Carmen Sánchez"
      puedeRegistrar={puedeRegistrar}
      citasAtendidas={citasAtendidas}
      rango={RANGO}
      nombreDelAutor={() => 'Dra. Elena Ruiz Morales'}
    />,
  );
}

describe('NotasPanel · la nota de consulta del contrato real', () => {
  it('pinta el contenido, el estado y el autor de las notas del paciente', async () => {
    listarPorPaciente.mockResolvedValue([CERRADA, BORRADOR, CORRECCION]);

    pintar();

    expect(await screen.findByText(CERRADA.contenido)).toBeInTheDocument();
    expect(screen.getByText(BORRADOR.contenido)).toBeInTheDocument();
    expect(screen.getByText(CORRECCION.contenido)).toBeInTheDocument();
    expect(screen.getAllByText('Cerrada')).toHaveLength(2);
    expect(screen.getByText('Borrador')).toBeInTheDocument();
    expect(screen.getAllByText(/Dra\. Elena Ruiz Morales/).length).toBeGreaterThan(0);

    // La lectura del expediente es por paciente y con los dos extremos del rango: el contrato no
    // tiene una lectura sin rango.
    expect(listarPorPaciente).toHaveBeenCalledWith(PACIENTE_ID, RANGO.desde, RANGO.hasta);
  });

  it('una nota cerrada no ofrece edición; el borrador sí', async () => {
    listarPorPaciente.mockResolvedValue([CERRADA]);
    const cerrada = pintar();
    await screen.findByText(CERRADA.contenido);
    expect(screen.queryByRole('button', { name: /^editar/i })).toBeNull();
    cerrada.unmount();

    listarPorPaciente.mockResolvedValue([BORRADOR]);
    pintar();
    await screen.findByText(BORRADOR.contenido);
    expect(screen.getByRole('button', { name: /^editar/i })).toBeInTheDocument();
  });

  it('solo la original cerrada se corrige: ni el borrador ni otra corrección', async () => {
    listarPorPaciente.mockResolvedValue([BORRADOR]);
    const borrador = pintar();
    await screen.findByText(BORRADOR.contenido);
    expect(screen.queryByRole('button', { name: /^corregir/i })).toBeNull();
    borrador.unmount();

    listarPorPaciente.mockResolvedValue([CERRADA]);
    const original = pintar();
    await screen.findByText(CERRADA.contenido);
    expect(screen.getByRole('button', { name: /^corregir/i })).toBeInTheDocument();
    original.unmount();

    // El backend rechaza corregir una corrección (409): la pantalla no lo ofrece.
    listarPorPaciente.mockResolvedValue([CERRADA, CORRECCION]);
    pintar();
    await screen.findByText(CORRECCION.contenido);
    expect(screen.getAllByRole('button', { name: /^corregir/i })).toHaveLength(1);
  });

  it('una corrección cuyo original quedó fuera del tramo no desaparece', async () => {
    listarPorPaciente.mockResolvedValue([CORRECCION]);

    pintar();

    expect(await screen.findByText(CORRECCION.contenido)).toBeInTheDocument();
    // Sigue siendo una corrección: no se corrige a sí misma.
    expect(screen.queryByRole('button', { name: /^corregir/i })).toBeNull();
  });

  it('si el backend rechaza la edición, muestra su mensaje y no pierde lo escrito', async () => {
    listarPorPaciente.mockResolvedValue([BORRADOR]);
    actualizar.mockRejectedValue(rechazoHttp(409, MENSAJE_NOTA_CERRADA));

    pintar();
    await screen.findByText(BORRADOR.contenido);
    fireEvent.click(screen.getByRole('button', { name: /^editar/i }));

    const contenido = await screen.findByLabelText(/contenido de la consulta/i);
    fireEvent.change(contenido, { target: { value: 'Texto corregido a mano' } });
    fireEvent.click(screen.getByRole('button', { name: /^guardar nota/i }));

    await waitFor(() => expect(actualizar).toHaveBeenCalledTimes(1));
    expect(actualizar).toHaveBeenCalledWith(BORRADOR.id, { contenido: 'Texto corregido a mano' });

    // El motivo es el del backend, no el genérico de la pantalla, y se lee sin cerrar el diálogo.
    expect(await screen.findByText(MENSAJE_NOTA_CERRADA)).toBeInTheDocument();
    expect((screen.getByLabelText(/contenido de la consulta/i) as HTMLTextAreaElement).value).toBe(
      'Texto corregido a mano',
    );
    expect(screen.queryByText(/No fue posible completar la acción/i)).toBeNull();
  });

  it('el cierre repetido sigue siendo éxito: el 200 de una nota ya cerrada no se pinta como error', async () => {
    listarPorPaciente.mockResolvedValue([BORRADOR]);
    cerrar.mockResolvedValue(CERRADA);

    pintar();
    await screen.findByText(BORRADOR.contenido);
    fireEvent.click(screen.getByRole('button', { name: /cerrar nota/i }));
    await waitFor(() => expect(cerrar).toHaveBeenCalledWith(BORRADOR.id));

    // La lista se relee del servidor; el mock devuelve otra vez el borrador, que es el caso de una
    // segunda pestaña con datos viejos. El segundo cierre es idempotente en el backend y la
    // pantalla no lo convierte en un rechazo.
    const cerrarOtraVez = await screen.findByRole('button', { name: /cerrar nota/i });
    fireEvent.click(cerrarOtraVez);
    await waitFor(() => expect(cerrar).toHaveBeenCalledTimes(2));

    // Ni error de cierre ni mensaje del backend: el segundo 200 es el estado correcto.
    expect(screen.queryByText(/No se pudo cerrar la nota/i)).toBeNull();
    expect(screen.getByText('Nota cerrada.')).toBeInTheDocument();
  });

  it('si el backend rechaza el alta, el motivo de la segunda original se lee dentro del diálogo', async () => {
    listarPorPaciente.mockResolvedValue([]);
    crearNota.mockRejectedValue(rechazoHttp(409, MENSAJE_SEGUNDA_ORIGINAL));

    pintar();
    fireEvent.click(await screen.findByRole('button', { name: /nueva nota/i }));

    fireEvent.change(screen.getByLabelText(/contenido de la consulta/i), {
      target: { value: 'Nota repetida de la misma cita' },
    });
    fireEvent.click(screen.getByRole('button', { name: /^registrar nota/i }));

    await waitFor(() =>
      expect(crearNota).toHaveBeenCalledWith(CITA_ATENDIDA.id, {
        contenido: 'Nota repetida de la misma cita',
      }),
    );
    expect(await screen.findByRole('dialog')).toHaveTextContent(MENSAJE_SEGUNDA_ORIGINAL);
  });

  it('el alta escribe en la cita atendida que se elige', async () => {
    listarPorPaciente.mockResolvedValue([]);
    crearNota.mockResolvedValue(BORRADOR);

    pintar([CITA_ATENDIDA, OTRA_CITA_ATENDIDA]);
    fireEvent.click(await screen.findByRole('button', { name: /nueva nota/i }));

    // Con dos atenciones abiertas, la nota tiene que ir a la elegida: la primera es solo el valor
    // por defecto, no el destino.
    fireEvent.change(screen.getByLabelText(/cita atendida/i), {
      target: { value: OTRA_CITA_ATENDIDA.id },
    });
    fireEvent.change(screen.getByLabelText(/contenido de la consulta/i), {
      target: { value: 'Refiere mejoría del dolor lumbar.' },
    });
    fireEvent.click(screen.getByRole('button', { name: /^registrar nota/i }));

    await waitFor(() =>
      expect(crearNota).toHaveBeenCalledWith(OTRA_CITA_ATENDIDA.id, {
        contenido: 'Refiere mejoría del dolor lumbar.',
      }),
    );
  });

  it('sin una cita atendida no ofrece escribir: lo dice y no deja abrir el alta', async () => {
    listarPorPaciente.mockResolvedValue([]);

    pintar([]);

    expect(await screen.findByText(/no hay una cita atendida/i)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /nueva nota/i })).toBeDisabled();
  });

  it('sin rol de escritura solo se lee: no hay alta, edición, cierre ni corrección', async () => {
    listarPorPaciente.mockResolvedValue([BORRADOR, CERRADA]);

    pintar([CITA_ATENDIDA], false);

    await screen.findByText(BORRADOR.contenido);
    expect(screen.queryByRole('button', { name: /nueva nota/i })).toBeNull();
    expect(screen.queryByRole('button', { name: /^editar/i })).toBeNull();
    expect(screen.queryByRole('button', { name: /cerrar nota/i })).toBeNull();
    expect(screen.queryByRole('button', { name: /^corregir/i })).toBeNull();
    // El motivo del rechazo de corrección se sigue leyendo aunque el rol no escriba.
    expect(corregir).not.toHaveBeenCalled();
  });
});
