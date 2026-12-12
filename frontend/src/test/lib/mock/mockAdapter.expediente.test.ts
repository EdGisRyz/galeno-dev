import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { api } from '@/lib/axios';
import type { Cita } from '@/features/citas/citas.types';
import type { NotaConsulta } from '@/features/expediente/expediente.types';

/**
 * El mock de la nota de consulta, alineado al contrato real: las siete rutas del
 * `NotaConsultaController`, la nota plana en camelCase y los rechazos que justifican tener mock.
 *
 * Antes el adaptador servía `/expediente/notas…` —la nota SOAP que el backend no tiene— y ninguna
 * de las rutas reales, así que en `pnpm dev` con mocks la pestaña de notas del expediente mostraba
 * su error de lectura. Esto fija el contrato nuevo y, sobre todo, las reglas que podrían pasar sin
 * ser ciertas: una sola original por cita, edición solo del borrador, corrección solo de la
 * original cerrada, cierre idempotente y el rango semiabierto del historial.
 *
 * Los mocks solo se activan con el servidor de desarrollo y `VITE_USE_MOCKS` en 'true'.
 */

beforeEach(() => {
  vi.stubEnv('DEV', true);
  vi.stubEnv('VITE_USE_MOCKS', 'true');
});

afterEach(() => {
  vi.unstubAllEnvs();
});

const ORGANIZACION_ID = 'org-001';

/** Los ocho campos de `NotaConsultaResponse`, en el orden del contrato. */
const CAMPOS_DE_LA_NOTA = [
  'id',
  'citaId',
  'pacienteId',
  'autorId',
  'contenido',
  'cerradaEn',
  'correccionDe',
  'createdAt',
];

/** Ventana ancha: cubre la fixture de notas sin depender de sus instantes exactos. */
const ANCHO = { desde: '2000-01-01T00:00:00.000Z', hasta: '2999-01-01T00:00:00.000Z' };

/** Ayer a las `hora`:00 en hora local, en ISO: una atención que ya ocurrió. */
function ayerA(hora: number): string {
  const fecha = new Date();
  fecha.setDate(fecha.getDate() - 1);
  fecha.setHours(hora, 0, 0, 0);
  return fecha.toISOString();
}

/**
 * Cita que puede documentarse: el mock solo acepta la nota de una cita `ATENDIDA`, y para llegar
 * ahí hay que recorrer las dos transiciones del contrato (la fecha pasada es lo que la hace legal).
 */
async function citaAtendida(medicoId = 'med-001', pacienteId = 'pac-001'): Promise<Cita> {
  const { data: creada } = await api.post<Cita>(`/organizaciones/${ORGANIZACION_ID}/citas`, {
    pacienteId,
    medicoId,
    consultorioId: 'room-101',
    fechaHora: ayerA(10),
  });
  await api.patch(`/citas/${creada.id}/estado`, { estado: 'CONFIRMADA' });
  const { data: atendida } = await api.patch<Cita>(`/citas/${creada.id}/estado`, {
    estado: 'ATENDIDA',
  });
  return atendida;
}

/** Nota en borrador sobre una cita atendida recién creada. */
async function notaEnBorrador(citaId: string, contenido = 'Consulta de prueba.'): Promise<NotaConsulta> {
  const { data } = await api.post<NotaConsulta>(`/citas/${citaId}/notas`, { contenido });
  return data;
}

describe('mock de la nota de consulta · alta por la cita', () => {
  it('responde 201 con Location y los ocho campos del contrato, en orden, en borrador', async () => {
    const cita = await citaAtendida();

    const respuesta = await api.post<NotaConsulta>(`/citas/${cita.id}/notas`, {
      contenido: 'Cefalea tensional de tres días; se indica analgesia y control.',
    });

    expect(respuesta.status).toBe(201);
    expect(respuesta.headers).toMatchObject({ Location: `/api/v1/notas/${respuesta.data.id}` });
    expect(Object.keys(respuesta.data)).toEqual(CAMPOS_DE_LA_NOTA);
    expect(respuesta.data.citaId).toBe(cita.id);
    expect(respuesta.data.pacienteId).toBe(cita.pacienteId);
    expect(respuesta.data.cerradaEn).toBeNull();
    expect(respuesta.data.correccionDe).toBeNull();
  });

  it('rechaza con 409 una segunda original para la misma cita', async () => {
    const cita = await citaAtendida();
    await notaEnBorrador(cita.id, 'Primera nota de la atención.');

    await expect(
      api.post(`/citas/${cita.id}/notas`, { contenido: 'Segunda nota de la misma cita.' }),
    ).rejects.toMatchObject({
      response: { status: 409, data: { mensaje: expect.stringContaining('original') } },
    });

    // El rechazo no deja rastro: la cita sigue con una sola nota.
    const { data } = await api.get<NotaConsulta[]>(`/citas/${cita.id}/notas`);
    expect(data).toHaveLength(1);
  });

  it('rechaza con 409 documentar una cita que no está ATENDIDA', async () => {
    // Alta recién creada: nace SIN_CONFIRMAR y nadie la ha marcado como atendida.
    const { data: cita } = await api.post<Cita>(`/organizaciones/${ORGANIZACION_ID}/citas`, {
      pacienteId: 'pac-001',
      medicoId: 'med-001',
      consultorioId: 'room-101',
      fechaHora: ayerA(11),
    });

    await expect(
      api.post(`/citas/${cita.id}/notas`, { contenido: 'Nota de una cita sin atender.' }),
    ).rejects.toMatchObject({
      response: { status: 409, data: { mensaje: expect.stringContaining('ATENDIDA') } },
    });

    const { data } = await api.get<NotaConsulta[]>(`/citas/${cita.id}/notas`);
    expect(data).toHaveLength(0);
  });

  it('rechaza con 400 el alta sin contenido', async () => {
    const cita = await citaAtendida();

    await expect(api.post(`/citas/${cita.id}/notas`, {})).rejects.toMatchObject({
      response: { status: 400, data: { mensaje: expect.stringContaining('contenido') } },
    });
  });
});

describe('mock de la nota de consulta · lecturas', () => {
  it('GET /citas/{id}/notas devuelve la original y sus correcciones ordenadas por createdAt', async () => {
    const cita = await citaAtendida();
    const original = await notaEnBorrador(cita.id, 'Texto original de la atención.');
    await api.post(`/notas/${original.id}/cerrar`);
    const { data: correccion } = await api.post<NotaConsulta>(
      `/notas/${original.id}/correcciones`,
      { contenido: 'Se corrige la dosis indicada.' },
    );

    const { status, data } = await api.get<NotaConsulta[]>(`/citas/${cita.id}/notas`);

    expect(status).toBe(200);
    expect(data.map((nota) => nota.id)).toEqual([original.id, correccion.id]);
    const instantes = data.map((nota) => Date.parse(nota.createdAt));
    expect(instantes).toEqual([...instantes].sort((a, b) => a - b));
    expect(data[1].correccionDe).toBe(original.id);
  });

  it('GET /notas/{id} responde 404 si la nota no existe', async () => {
    await expect(api.get('/notas/nota-que-no-existe')).rejects.toMatchObject({
      response: { status: 404 },
    });
  });

  it('GET /pacientes/{id}/notas exige desde y hasta', async () => {
    await expect(api.get('/pacientes/pac-001/notas')).rejects.toMatchObject({
      response: { status: 400 },
    });
    await expect(
      api.get('/pacientes/pac-001/notas', { params: { desde: ANCHO.desde } }),
    ).rejects.toMatchObject({ response: { status: 400 } });
  });

  it('GET /pacientes/{id}/notas rechaza con 400 el rango invertido', async () => {
    await expect(
      api.get('/pacientes/pac-001/notas', {
        params: { desde: ANCHO.hasta, hasta: ANCHO.desde },
      }),
    ).rejects.toMatchObject({
      response: { status: 400, data: { mensaje: expect.stringContaining('invertido') } },
    });
  });

  it('GET /pacientes/{id}/notas devuelve el intervalo semiabierto de un paciente del mock', async () => {
    const { data: historial } = await api.get<NotaConsulta[]>('/pacientes/pac-001/notas', {
      params: ANCHO,
    });

    // La fixture del paciente tiene original y al menos una corrección, y las dos conforman el
    // mismo contrato: sin esto la pestaña de notas en modo mock se vería vacía.
    expect(historial.length).toBeGreaterThanOrEqual(2);
    expect(historial.every((nota) => nota.pacienteId === 'pac-001')).toBe(true);
    expect(historial.some((nota) => nota.correccionDe !== null)).toBe(true);
    expect(Object.keys(historial[0])).toEqual(CAMPOS_DE_LA_NOTA);

    const [primera] = historial;

    // `desde` es inclusive.
    const { data: conDesde } = await api.get<NotaConsulta[]>('/pacientes/pac-001/notas', {
      params: { desde: primera.createdAt, hasta: ANCHO.hasta },
    });
    expect(conDesde.map((nota) => nota.id)).toContain(primera.id);

    // `hasta` es exclusivo: el mismo instante como extremo superior deja la nota fuera.
    const { data: conHasta } = await api.get<NotaConsulta[]>('/pacientes/pac-001/notas', {
      params: { desde: ANCHO.desde, hasta: primera.createdAt },
    });
    expect(conHasta.map((nota) => nota.id)).not.toContain(primera.id);
  });
});

describe('mock de la nota de consulta · escritura', () => {
  it('PUT actualiza el borrador y rechaza con 409 la nota cerrada', async () => {
    const cita = await citaAtendida();
    const nota = await notaEnBorrador(cita.id, 'Texto por corregir.');

    const { status, data: actualizada } = await api.put<NotaConsulta>(`/notas/${nota.id}`, {
      contenido: 'Texto ya corregido.',
    });
    expect(status).toBe(200);
    expect(actualizada.contenido).toBe('Texto ya corregido.');
    expect(actualizada.id).toBe(nota.id);

    await api.post(`/notas/${nota.id}/cerrar`);

    await expect(
      api.put(`/notas/${nota.id}`, { contenido: 'Texto que ya no se puede editar.' }),
    ).rejects.toMatchObject({
      response: { status: 409, data: { mensaje: expect.stringContaining('cerrada') } },
    });

    // El rechazo no reescribe nada: la nota cerrada conserva su contenido.
    const { data: despues } = await api.get<NotaConsulta>(`/notas/${nota.id}`);
    expect(despues.contenido).toBe('Texto ya corregido.');
  });

  it('el cierre es idempotente: la segunda llamada responde 200 con la misma nota', async () => {
    const cita = await citaAtendida();
    const nota = await notaEnBorrador(cita.id);

    const { status: primerEstado, data: primera } = await api.post<NotaConsulta>(
      `/notas/${nota.id}/cerrar`,
    );
    expect(primerEstado).toBe(200);
    expect(primera.cerradaEn).not.toBeNull();

    const { status: segundoEstado, data: segunda } = await api.post<NotaConsulta>(
      `/notas/${nota.id}/cerrar`,
    );
    expect(segundoEstado).toBe(200);
    expect(segunda.id).toBe(primera.id);
    // El segundo cierre no vuelve a sellar: conserva el instante del primero.
    expect(segunda.cerradaEn).toBe(primera.cerradaEn);
  });

  it('la corrección es una fila nueva cerrada, enlazada a la original, con Location', async () => {
    const cita = await citaAtendida();
    const original = await notaEnBorrador(cita.id, 'Texto original.');
    await api.post(`/notas/${original.id}/cerrar`);

    const respuesta = await api.post<NotaConsulta>(`/notas/${original.id}/correcciones`, {
      contenido: 'Se corrige la dosis indicada.',
    });

    expect(respuesta.status).toBe(201);
    expect(respuesta.headers).toMatchObject({ Location: `/api/v1/notas/${respuesta.data.id}` });
    expect(respuesta.data.id).not.toBe(original.id);
    expect(respuesta.data.correccionDe).toBe(original.id);
    expect(respuesta.data.citaId).toBe(original.citaId);
    expect(respuesta.data.pacienteId).toBe(original.pacienteId);
    expect(respuesta.data.cerradaEn).not.toBeNull();

    // La original sigue cerrada y con su texto: la corrección no la reescribe.
    const { data: intacta } = await api.get<NotaConsulta>(`/notas/${original.id}`);
    expect(intacta.contenido).toBe('Texto original.');
  });

  it('rechaza con 409 corregir un borrador', async () => {
    const cita = await citaAtendida();
    const nota = await notaEnBorrador(cita.id);

    await expect(
      api.post(`/notas/${nota.id}/correcciones`, { contenido: 'Corrección de un borrador.' }),
    ).rejects.toMatchObject({
      response: { status: 409, data: { mensaje: expect.stringContaining('borrador') } },
    });
  });

  it('rechaza con 409 corregir una corrección', async () => {
    const cita = await citaAtendida();
    const original = await notaEnBorrador(cita.id);
    await api.post(`/notas/${original.id}/cerrar`);
    const { data: correccion } = await api.post<NotaConsulta>(
      `/notas/${original.id}/correcciones`,
      { contenido: 'Primera corrección.' },
    );

    await expect(
      api.post(`/notas/${correccion.id}/correcciones`, { contenido: 'Corrección de la corrección.' }),
    ).rejects.toMatchObject({
      response: { status: 409, data: { mensaje: expect.stringContaining('original') } },
    });
  });
});
