import { AxiosError } from 'axios';
import type { AxiosInstance, InternalAxiosRequestConfig } from 'axios';
import {
  mockUsers,
  mockPatients,
  mockDoctors,
  mockDoctorSchedules,
  mockMedicoConsultorios,
  mockClinicRooms,
  mockOrganization,
  mockAppointments,
  mockPayments,
  mockNotasConsulta,
  mockCie10Catalog,
  mockPrescripciones,
  mockHistoriasClinicas,
} from './mockData';
import type { CanceladaPor, Cita, EstadoCita } from '@/features/citas/citas.types';
import type { Paciente } from '@/features/pacientes/pacientes.types';
import type { Consultorio } from '@/features/consultorios/consultorios.types';
import type { Medico, HorarioMedico } from '@/features/medicos/medicos.types';
import type { Usuario } from '@/features/usuarios/usuarios.types';
import type { NotaConsulta } from '@/features/expediente/expediente.types';
import type { HistoriaClinica } from '@/features/expediente/historiaClinica.types';
import type { Prescripcion } from '@/features/expediente/prescripcion.types';
import type { MarcaClinica } from '@/types/futuro.types';
import { fechaYHoraLocal } from '@/lib/fechaLocal';

type MedicoMock = Medico & { duracionConsultaMin?: number };

/**
 * Decisión única de activación de mocks: **fail-closed** (R-SEG-07, plan sección 2 guardarraíl 3).
 *
 * Solo se usan mocks con `import.meta.env.DEV` **y** `VITE_USE_MOCKS === 'true'`. Si la variable
 * no está definida, NO hay mocks: un despliegue mal configurado debe apuntar a la red real y
 * fallar limpio, nunca fabricar datos clínicos ni aceptar inicios de sesión falsos.
 * Se exporta para poder probar la decisión sin instanciar Axios.
 */
export function debenUsarseMocks(): boolean {
  return Boolean(import.meta.env.DEV) && import.meta.env.VITE_USE_MOCKS === 'true';
}

/**
 * Vigencia del token simulado, en segundos: 30 minutos (ADR-012).
 * El store rechaza tokens vencidos, así que el mock no puede fabricar una vigencia mayor que la
 * que decide el contrato.
 */
const VIGENCIA_TOKEN_SEGUNDOS = 30 * 60;

/**
 * Registra interceptores de Mock en la instancia de Axios cuando `debenUsarseMocks()`.
 * Permite desarrollar y probar todos los flujos UI de forma 100% autónoma.
 */
export function setupMockAdapter(axiosInstance: AxiosInstance) {
  // Simular retraso de red para dar retroalimentación visual realista
  const delay = (ms = 250) => new Promise((resolve) => setTimeout(resolve, ms));

  /**
   * Forma canónica de la CURP (S3): se recorta y se pasa a mayúsculas, así `sasc850101mdfrrn01` y
   * `SASC850101MDFRRN01` son el mismo paciente. Vacía o ausente significa «sin CURP», que es un
   * registro válido (urgencia, menor, extranjero).
   */
  const curpCanonica = (curp: unknown): string | null => {
    if (typeof curp !== 'string') return null;
    const canonica = curp.trim().toUpperCase();
    return canonica === '' ? null : canonica;
  };

  /**
   * Paciente que ya ocupa esa CURP dentro de la organización, si lo hay.
   *
   * Replica la restricción `UNIQUE (organizacion_id, curp)` (S2): la unicidad es por organización,
   * nunca global, y los registros sin CURP no colisionan entre sí. Al editar se excluye al propio
   * paciente, porque conservar su CURP no es un duplicado.
   */
  const pacienteConLaCurp = (organizacionId: string, curp: string, exceptoId?: string) =>
    patients.find(
      (p) =>
        p.id !== exceptoId &&
        p.organizacionId === organizacionId &&
        curpCanonica(p.curp) === curp,
    );

  /**
   * 409 del backend cuando la CURP ya existe en la organización (S5).
   *
   * No es 400: la petición está bien formada, es el estado de la organización el que la impide. El
   * mensaje nombra el motivo, porque es el que la pantalla muestra tal cual.
   *
   * Se devuelve como error y no como respuesta: en Axios el veredicto de estado (`settle`) vive
   * dentro de los adaptadores integrados, así que un `status: 409` devuelto por un adaptador
   * propio resolvería la promesa y el error de negocio se perdería. El mock tiene que fallar como
   * falla el backend, o la pantalla nunca ejercita su rama de 409 en desarrollo.
   */
  const rechazoPorCurpDuplicada = (
    config: InternalAxiosRequestConfig,
    curp: string,
  ): AxiosError =>
    new AxiosError(
      'Request failed with status code 409',
      AxiosError.ERR_BAD_REQUEST,
      config,
      undefined,
      {
        data: {
          codigo: 409,
          error: 'Conflict',
          mensaje:
            `Ya existe un paciente con la CURP ${curp} en esta organización. La CURP es única ` +
            'dentro de la organización, aunque el mismo paciente pueda estar registrado en otra. ' +
            'Si el paciente con esa CURP fue dado de baja, hay que reactivarlo en lugar de ' +
            'registrarlo de nuevo',
        },
        status: 409,
        statusText: 'Conflict',
        headers: {},
        config,
      },
    );

  /**
   * Decodifica el `sub` del token de la sesión desde la cabecera `Authorization`, para las reglas
   * de "nadie opera sobre su propia cuenta" (R11) de Usuarios. Se llama solo dentro de
   * `config.adapter`, nunca en el cuerpo del interceptor: este mock se registra antes que el
   * interceptor que adjunta `Authorization` (ver `lib/axios.ts`), así que la cabecera todavía no
   * existe cuando el cuerpo del interceptor corre, pero sí cuando Axios por fin invoca el adapter.
   */
  const subDeLaSesion = (cfg: InternalAxiosRequestConfig): string | null => {
    const header = cfg.headers?.get?.('Authorization') as string | undefined;
    const token = header?.replace(/^Bearer\s+/i, '');
    const payload = token?.split('.')[1];
    if (!payload) return null;
    try {
      return JSON.parse(atob(payload)).sub ?? null;
    } catch {
      return null;
    }
  };

  // Mutable in-memory store for mocks
  const patients: Paciente[] = [...mockPatients];
  const consultorios: Consultorio[] = [...mockClinicRooms];
  const medicos: MedicoMock[] = [...mockDoctors];
  const horarios: HorarioMedico[] = [...mockDoctorSchedules];
  const usuarios: Usuario[] = [...mockUsers];
  // Vínculos médico-consultorio: refleja `medico_consultorio`, que el backend escribe al crear el
  // médico (su principal) y al asignar. Es la lista que la pantalla de médicos muestra y la que
  // limita las opciones de cada bloque de horario.
  const asignaciones: { medicoId: string; consultorioId: string }[] = [...mockMedicoConsultorios];
  let appointments = [...mockAppointments];
  // Notas de consulta del contrato real (`NotaConsultaResponse`): la original y sus correcciones
  // son filas de la misma lista, enlazadas por `correccionDe`.
  let notas = [...mockNotasConsulta];
  // Receta estructurada: una fila por medicamento, enlazada a su nota por `notaConsultaId`.
  const prescripciones: Prescripcion[] = [...mockPrescripciones];
  // Antecedentes del paciente, por `pacienteId`: no toda la fixture de pacientes tiene fila, igual
  // que en el backend antes de la primera edición.
  const historiasClinicas = new Map<string, HistoriaClinica>(
    mockHistoriasClinicas.map((h) => [h.pacienteId, h]),
  );
  // Marca por organización: sin contrato real, cada tenant parte de los mismos valores por
  // defecto hasta que el admin los personalice (no existe fila en ninguna tabla real).
  const marcasPorOrganizacion = new Map<string, MarcaClinica>();

  axiosInstance.interceptors.request.use(async (config) => {
    // Si los mocks no están explícitamente habilitados, no intervenir (va a la red real)
    if (!debenUsarseMocks()) return config;

    const url = config.url || '';
    const method = (config.method || 'get').toLowerCase();
    // Todas las comparaciones y expresiones regulares de ruta se hacen contra esta versión sin
    // query string. `PacientesPage` agregó `?incluirInactivos=true` a su colección sin que nadie
    // lo notara aquí: un regex anclado con `$` (como el de esa misma colección) deja de
    // coincidir en cuanto la URL real trae una query string, y la petición se escapa a la red
    // real — con el token falso del mock, que el backend real rechaza con 401 genuino. `url`
    // (con query string) se conserva para los pocos lugares que sí necesitan leerla.
    const ruta = url.split('?')[0];

    // ─────────────────────────────────────────
    // AUTH
    // ─────────────────────────────────────────
    if (ruta.includes('/auth/login') && method === 'post') {
      await delay(350);
      const data = typeof config.data === 'string' ? JSON.parse(config.data) : config.data;
      const user = mockUsers.find((u) => u.email === data.email);

      // Un correo que no está en la fixture del mock debe fallar, no entrar como si fuera el
      // primer usuario de la lista: ese fallback silencioso era indistinguible de iniciar sesión
      // de verdad con esa cuenta, y typear mal el correo (o usar las credenciales del backend
      // real por error) terminaba abriendo sesión como admin sin ningún aviso.
      if (!user) {
        config.adapter = async () => ({
          data: { mensaje: 'Correo o contraseña incorrectos.' },
          status: 401,
          statusText: 'Unauthorized',
          headers: {},
          config,
        });
        return config;
      }

      // Simulamos token JWT RS256 codificando la carga útil.
      // Vigencia alineada con ADR-012: **30 minutos**, los mismos que la ventana de inactividad.
      // Un token de 8 h volvía decorativo el cierre por inactividad.
      const iat = Math.floor(Date.now() / 1000);
      const fakePayload = {
        sub: user.id,
        email: user.email,
        role: user.rol,
        tenantId: user.organizacionId,
        medicoId: user.medicoId,
        iat,
        exp: iat + VIGENCIA_TOKEN_SEGUNDOS,
      };

      const fakeToken = `eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9.${btoa(
        JSON.stringify(fakePayload)
      )}.fake_signature_rs256`;

      config.adapter = async () => ({
        data: {
          accessToken: fakeToken,
          user: fakePayload,
        },
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    // El refresco y el cierre de sesión dependen de la cookie `httpOnly` que pone el emisor real:
    // el login simulado de arriba nunca la pone, así que no hay nada que leer aquí. Si estas dos
    // rutas no se interceptan, Axios las deja pasar a la red real (`VITE_AUTH_URL`) y, si ese
    // emisor sigue corriendo con una cookie de una sesión real anterior, reabre esa sesión real
    // por encima de lo que se acaba de hacer con el mock — sin aviso y sin relación con el correo
    // que se usó para entrar. Interceptarlas aquí, aunque sea para fallar, es lo que mantiene el
    // modo mock aislado de la red real.
    if (ruta.includes('/auth/refresh') && method === 'post') {
      await delay(150);
      config.adapter = async () => ({
        data: { mensaje: 'No hay una sesión que refrescar en el mock.' },
        status: 401,
        statusText: 'Unauthorized',
        headers: {},
        config,
      });
      return config;
    }

    if (ruta.includes('/auth/logout') && method === 'post') {
      await delay(100);
      config.adapter = async () => ({
        data: undefined,
        status: 204,
        statusText: 'No Content',
        headers: {},
        config,
      });
      return config;
    }

    // ─────────────────────────────────────────
    // ORGANIZACIÓN (contrato real: GET /organizaciones/{id})
    // ─────────────────────────────────────────
    // Ruta plana y exacta: no debe atrapar las rutas anidadas de abajo (marca, pacientes,
    // consultorios, médicos) que también cuelgan de `/organizaciones/{id}/...`.
    const organizacionPorId = ruta.match(/^\/organizaciones\/([^/]+)\/?$/);

    if (organizacionPorId && method === 'get') {
      await delay();
      const id = organizacionPorId[1];
      if (id !== mockOrganization.id) {
        config.adapter = async () => ({
          data: { message: 'Organización no encontrada' },
          status: 404,
          statusText: 'Not Found',
          headers: {},
          config,
        });
        return config;
      }
      config.adapter = async () => ({
        data: mockOrganization,
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    // ─────────────────────────────────────────
    // USUARIOS (HU14-16, contrato real)
    // ─────────────────────────────────────────
    // Mismo contrato que Paciente/Consultorio/Médico: colección anidada a la organización dueña
    // e ítem plano. Reglas propias (R11, R8) que el mock replica: nadie opera sobre su propia
    // cuenta (cambio de rol o baja) y la última cuenta ADMIN activa no puede perder ese rol ni
    // darse de baja.
    const coleccionDeUsuarios = ruta.match(/^\/organizaciones\/([^/]+)\/usuarios\/?$/);
    const usuarioPorId = ruta.match(/^\/usuarios\/([^/]+)\/?$/);
    const usuarioActivar = ruta.match(/^\/usuarios\/([^/]+)\/activar\/?$/);

    if (coleccionDeUsuarios && method === 'get') {
      await delay();
      const organizacionId = coleccionDeUsuarios[1];
      const deLaOrganizacion = usuarios
        .filter((u) => u.organizacionId === organizacionId)
        .sort((a, b) => a.email.localeCompare(b.email));
      config.adapter = async () => ({
        data: deLaOrganizacion,
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    if (coleccionDeUsuarios && method === 'post') {
      await delay();
      const organizacionId = coleccionDeUsuarios[1];
      const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data;
      const email = String(body.email || '').toLowerCase();

      if (body.rol === 'MEDICO' && !body.medicoId) {
        config.adapter = async () => ({
          data: { message: 'El rol MEDICO requiere un médico asociado' },
          status: 400,
          statusText: 'Bad Request',
          headers: {},
          config,
        });
        return config;
      }
      if (usuarios.some((u) => u.organizacionId === organizacionId && u.email === email)) {
        config.adapter = async () => ({
          data: { message: 'El correo ya está en uso dentro de la organización' },
          status: 409,
          statusText: 'Conflict',
          headers: {},
          config,
        });
        return config;
      }

      const nuevoUsuario: Usuario = {
        id: `usr-${Date.now()}`,
        activo: true,
        createdAt: new Date().toISOString(),
        ...body,
        email,
        organizacionId,
      };
      usuarios.push(nuevoUsuario);
      config.adapter = async () => ({
        data: nuevoUsuario,
        status: 201,
        statusText: 'Created',
        headers: { Location: `/api/v1/usuarios/${nuevoUsuario.id}` },
        config,
      });
      return config;
    }

    if (usuarioActivar && method === 'post') {
      await delay();
      const id = usuarioActivar[1];
      const idx = usuarios.findIndex((u) => u.id === id);
      if (idx !== -1) usuarios[idx] = { ...usuarios[idx], activo: true };

      config.adapter = async () => ({
        data: undefined,
        status: 204,
        statusText: 'No Content',
        headers: {},
        config,
      });
      return config;
    }

    if (usuarioPorId && method === 'get') {
      await delay();
      const id = usuarioPorId[1];
      const found = usuarios.find((u) => u.id === id);
      config.adapter = async () =>
        found
          ? { data: found, status: 200, statusText: 'OK', headers: {}, config }
          : {
              data: { message: 'Cuenta no encontrada' },
              status: 404,
              statusText: 'Not Found',
              headers: {},
              config,
            };
      return config;
    }

    if (usuarioPorId && method === 'put') {
      await delay();
      const id = usuarioPorId[1];
      const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data;

      config.adapter = async () => {
        const idx = usuarios.findIndex((u) => u.id === id);
        if (idx === -1) {
          return { data: { message: 'Cuenta no encontrada' }, status: 404, statusText: 'Not Found', headers: {}, config };
        }
        const actual = usuarios[idx];
        const esUnoMismo = subDeLaSesion(config) === actual.id;
        if (esUnoMismo && body.rol !== actual.rol) {
          return {
            data: { message: 'No puedes cambiarte el rol a ti mismo' },
            status: 403,
            statusText: 'Forbidden',
            headers: {},
            config,
          };
        }
        const dejariaSinAdmin =
          actual.rol === 'ADMIN' &&
          body.rol !== 'ADMIN' &&
          usuarios.filter((u) => u.organizacionId === actual.organizacionId && u.rol === 'ADMIN' && u.activo)
            .length <= 1;
        if (dejariaSinAdmin) {
          return {
            data: { message: 'La organización quedaría sin ninguna cuenta ADMIN activa' },
            status: 409,
            statusText: 'Conflict',
            headers: {},
            config,
          };
        }
        const email = String(body.email || actual.email).toLowerCase();
        if (usuarios.some((u) => u.id !== id && u.organizacionId === actual.organizacionId && u.email === email)) {
          return {
            data: { message: 'El correo ya está en uso dentro de la organización' },
            status: 409,
            statusText: 'Conflict',
            headers: {},
            config,
          };
        }
        usuarios[idx] = { ...actual, ...body, email, organizacionId: actual.organizacionId };
        return { data: usuarios[idx], status: 200, statusText: 'OK', headers: {}, config };
      };
      return config;
    }

    if (usuarioPorId && method === 'delete') {
      await delay();
      const id = usuarioPorId[1];

      config.adapter = async () => {
        const idx = usuarios.findIndex((u) => u.id === id);
        if (idx === -1) {
          return { data: { message: 'Cuenta no encontrada' }, status: 404, statusText: 'Not Found', headers: {}, config };
        }
        const actual = usuarios[idx];
        if (subDeLaSesion(config) === actual.id) {
          return {
            data: { message: 'No puedes darte de baja a ti mismo' },
            status: 403,
            statusText: 'Forbidden',
            headers: {},
            config,
          };
        }
        const esUltimaAdminActiva =
          actual.rol === 'ADMIN' &&
          actual.activo &&
          usuarios.filter((u) => u.organizacionId === actual.organizacionId && u.rol === 'ADMIN' && u.activo)
            .length <= 1;
        if (esUltimaAdminActiva) {
          return {
            data: { message: 'Es la última cuenta ADMIN activa de la organización' },
            status: 409,
            statusText: 'Conflict',
            headers: {},
            config,
          };
        }
        // Baja lógica idempotente: igual que el backend real, repetirla sigue devolviendo 204.
        usuarios[idx] = { ...actual, activo: false };
        return { data: undefined, status: 204, statusText: 'No Content', headers: {}, config };
      };
      return config;
    }

    // DIRECTORIO PÚBLICO DE CLÍNICA
    // ─────────────────────────────────────────
    // Sin contrato real: ningún GET de organizaciones o médicos es público en el backend (toda
    // la cadena de filtros exige un token válido, igual que /organizaciones). El prefijo
    // /publico/ distingue estas rutas de sus equivalentes reales autenticadas; no existen en el
    // backend y no deben confundirse con la colección de /organizaciones/{id}/medicos.
    const clinicaPublica = ruta.match(/^\/publico\/clinicas\/([^/]+)\/?$/);
    const medicosPublicos = ruta.match(/^\/publico\/clinicas\/([^/]+)\/medicos\/?$/);

    if (clinicaPublica && method === 'get') {
      await delay();
      const id = clinicaPublica[1];
      const organizacion = id === mockOrganization.id ? mockOrganization : null;
      config.adapter = async () =>
        organizacion
          ? { data: organizacion, status: 200, statusText: 'OK', headers: {}, config }
          : {
              data: { mensaje: 'Clínica no encontrada' },
              status: 404,
              statusText: 'Not Found',
              headers: {},
              config,
            };
      return config;
    }

    if (medicosPublicos && method === 'get') {
      await delay();
      const id = medicosPublicos[1];
      const medicos = mockDoctors
        .filter((m) => m.organizacionId === id && m.activo)
        .map((m) => ({
          ...m,
          horarios: mockDoctorSchedules.filter((h) => h.medicoId === m.id),
          consultorio: mockClinicRooms.find((c) => c.id === m.consultorioId)?.nombre,
        }));
      config.adapter = async () => ({
        data: medicos,
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    // ─────────────────────────────────────────
    // MARCA DE LA CLÍNICA (personalización, panel de administración)
    // ─────────────────────────────────────────
    // Sin contrato real: `configuracion_tenant` no tiene columnas de marca y ningún GET/PUT de
    // organizaciones es público ni acepta estos campos todavía. Ruta exclusiva del mock.
    const marcaDeOrganizacion = ruta.match(/^\/organizaciones\/([^/]+)\/marca\/?$/);

    if (marcaDeOrganizacion && method === 'get') {
      await delay();
      const id = marcaDeOrganizacion[1];
      const marca = marcasPorOrganizacion.get(id) || {
        organizacion_id: id,
        color_primario: '#0A4D68',
        fuente_titulos: 'Plus Jakarta Sans',
      };
      config.adapter = async () => ({
        data: marca,
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    if (marcaDeOrganizacion && method === 'put') {
      await delay();
      const id = marcaDeOrganizacion[1];
      const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data;
      const actualizada: MarcaClinica = {
        organizacion_id: id,
        color_primario: body.color_primario,
        fuente_titulos: body.fuente_titulos,
      };
      marcasPorOrganizacion.set(id, actualizada);
      config.adapter = async () => ({
        data: actualizada,
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    // ─────────────────────────────────────────
    // ONBOARDING · REGISTRO PÚBLICO DE CLÍNICA
    // ─────────────────────────────────────────
    // Estas dos rutas SÍ existen en el backend real y son públicas: `POST /onboarding/registro-clinica`
    // crea la organización y su primer administrador en una transacción, y `GET /onboarding/planes`
    // publica las etiquetas y los límites de cada plan. El mock replica sus contratos para poder
    // recorrer la pantalla sin base de datos; no es una ruta paralela ni una maqueta: si el contrato
    // cambia, cambian los dos lados.
    //
    // El cuerpo que llega es { nombreClinica, plan, nombreAdmin, correoAdmin }: la contraseña y los
    // límites no viajan, porque no se guardan (la primera) ni los elige el cliente (los segundos).
    if (ruta === '/onboarding/planes' && method === 'get') {
      await delay(150);
      config.adapter = async () => ({
        data: [
          { plan: 'SOLO', etiqueta: 'Solo (un profesional)', maxMedicos: 1, maxConsultorios: 1 },
          { plan: 'CLINICA', etiqueta: 'Clínica (varios profesionales)', maxMedicos: 10, maxConsultorios: 6 },
          { plan: 'ENTERPRISE', etiqueta: 'Empresarial (varias sedes)', maxMedicos: null, maxConsultorios: null },
        ],
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    if (ruta === '/onboarding/registro-clinica' && method === 'post') {
      await delay(400);
      const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data;
      config.adapter = async () => ({
        data: {
          organizacionId: `org-${Date.now()}`,
          nombreClinica: body.nombreClinica,
        },
        status: 201,
        statusText: 'Created',
        headers: {},
        config,
      });
      return config;
    }

    // ─────────────────────────────────────────
    // PACIENTES
    // ─────────────────────────────────────────
    // Las rutas replican el contrato del backend: la colección cuelga de la organización dueña y
    // el ítem es plano. La comparación es exacta a propósito: el mock no puede ser más permisivo
    // que el backend, o el desarrollo local diría que una pantalla funciona cuando responde 404.
    const coleccionDePacientes = ruta.match(/^\/organizaciones\/([^/]+)\/pacientes\/?$/);
    const pacientePorId = ruta.match(/^\/pacientes\/([^/]+)\/?$/);

    if (coleccionDePacientes && method === 'get') {
      await delay();
      config.adapter = async () => ({
        // Copia defensiva: nunca devolver el array mutable por referencia, o un POST/PUT
        // posterior (que muta el store vía unshift/índice) duplicaría registros en el estado
        // de React que ya lo recibió.
        data: [...patients],
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    if (coleccionDePacientes && method === 'post') {
      await delay();
      // La organización dueña llega por el path: el cuerpo no puede cambiar de tenant.
      const organizacionId = coleccionDePacientes[1];
      const body = (typeof config.data === 'string'
        ? JSON.parse(config.data)
        : config.data) as Partial<Paciente>;
      // S3: la CURP se guarda canónica, así que el duplicado se detecta aunque llegue en otra
      // forma. El objeto anidado `ficha` del contrato viejo no se interpreta: el backend real
      // tampoco lo declara, y el mock no puede aceptar lo que el backend descarta.
      const curp = curpCanonica(body.curp);
      if (curp !== null && pacienteConLaCurp(organizacionId, curp)) {
        config.adapter = async () => {
          throw rechazoPorCurpDuplicada(config, curp);
        };
        return config;
      }
      const newPatientId = `pac-${Date.now()}`;
      // Solo los campos del contrato (`PacienteRequest`): lo que el backend no declara no se
      // guarda, y el id, el dueño y la baja lógica no se reciben del cuerpo.
      const newPatient: Paciente = {
        id: newPatientId,
        // El dueño lo fija el path: si el cuerpo trae otro, no puede cambiarlo.
        organizacionId: organizacionId,
        nombre: body.nombre ?? '',
        telefono: body.telefono ?? null,
        fechaNacimiento: body.fechaNacimiento ?? null,
        sexo: body.sexo ?? null,
        email: body.email ?? null,
        notas: body.notas ?? null,
        curp,
        ocupacion: body.ocupacion ?? null,
        domicilio: body.domicilio ?? null,
        nombreResponsable: body.nombreResponsable ?? null,
        telefonoResponsable: body.telefonoResponsable ?? null,
        parentesco: body.parentesco ?? null,
        activo: true,
        createdAt: new Date().toISOString(),
      };
      patients.unshift(newPatient);
      config.adapter = async () => ({
        data: newPatient,
        status: 201,
        statusText: 'Created',
        headers: {},
        config,
      });
      return config;
    }

    // Actualizar paciente existente (datos básicos + ficha NOM-004): solo la ruta plana del ítem.
    if (pacientePorId && method === 'put') {
      await delay();
      const id = pacientePorId[1];
      const body = (typeof config.data === 'string'
        ? JSON.parse(config.data)
        : config.data) as Partial<Paciente>;
      const idx = patients.findIndex((p) => p.id === id);

      if (idx !== -1) {
        const current = patients[idx];
        // S3 y S5 también al editar: la CURP se guarda canónica y no puede quedar igual a la de
        // otro paciente de la organización. La del propio paciente no es un duplicado.
        const curp = curpCanonica(body.curp);
        if (curp !== null && pacienteConLaCurp(current.organizacionId, curp, current.id)) {
          config.adapter = async () => {
            throw rechazoPorCurpDuplicada(config, curp);
          };
          return config;
        }
        // La edición reemplaza la ficha completa, como el PUT del backend; el id, el dueño y la
        // baja lógica no se pueden cambiar desde el cuerpo.
        patients[idx] = {
          ...current,
          nombre: body.nombre ?? current.nombre,
          telefono: body.telefono ?? null,
          fechaNacimiento: body.fechaNacimiento ?? null,
          sexo: body.sexo ?? null,
          email: body.email ?? null,
          notas: body.notas ?? null,
          curp,
          ocupacion: body.ocupacion ?? null,
          domicilio: body.domicilio ?? null,
          nombreResponsable: body.nombreResponsable ?? null,
          telefonoResponsable: body.telefonoResponsable ?? null,
          parentesco: body.parentesco ?? null,
        };
      }

      config.adapter = async () => ({
        data: patients[idx],
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    // ─────────────────────────────────────────
    // MEDICOS (HU3-5, contrato real)
    // ─────────────────────────────────────────
    // Mismo contrato que Consultorios: colección anidada a la organización dueña
    // (`/organizaciones/{id}/medicos`) e ítem plano (`/medicos/{id}`). El consultorio del médico
    // viaja en el cuerpo (no es el dueño), pero el PUT real rechaza con 400 un cambio de
    // consultorio (MedicoService.actualizar) — el mock reproduce esa misma regla.
    const coleccionDeMedicos = ruta.match(/^\/organizaciones\/([^/]+)\/medicos\/?$/);
    const medicoPorId = ruta.match(/^\/medicos\/([^/]+)\/?$/);

    if (coleccionDeMedicos && method === 'get') {
      await delay();
      const organizacionId = coleccionDeMedicos[1];
      const activos = medicos
        .filter((m) => m.organizacionId === organizacionId && m.activo)
        .sort((a, b) => a.nombre.localeCompare(b.nombre));
      config.adapter = async () => ({
        data: activos,
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    if (coleccionDeMedicos && method === 'post') {
      await delay();
      const organizacionId = coleccionDeMedicos[1];
      const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data;
      const newMedico: MedicoMock = {
        id: `med-${Date.now()}`,
        activo: true,
        ...body,
        // El dueño lo fija el path: si el cuerpo trae otro, no puede cambiarlo.
        organizacionId,
      };
      medicos.unshift(newMedico);
      config.adapter = async () => ({
        data: newMedico,
        status: 201,
        statusText: 'Created',
        headers: { Location: `/api/v1/medicos/${newMedico.id}` },
        config,
      });
      return config;
    }

    if (medicoPorId && method === 'get') {
      await delay();
      const id = medicoPorId[1];
      const found = medicos.find((m) => m.id === id);
      if (!found) {
        config.adapter = async () => ({
          data: { message: 'Médico no encontrado' },
          status: 404,
          statusText: 'Not Found',
          headers: {},
          config,
        });
        return config;
      }
      config.adapter = async () => ({
        data: found,
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    if (medicoPorId && method === 'put') {
      await delay();
      const id = medicoPorId[1];
      const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data;
      const idx = medicos.findIndex((m) => m.id === id);

      if (idx !== -1 && body.consultorioId !== medicos[idx].consultorioId) {
        config.adapter = async () => ({
          data: { message: 'El consultorio no se modifica mediante la actualización' },
          status: 400,
          statusText: 'Bad Request',
          headers: {},
          config,
        });
        return config;
      }

      if (idx !== -1) {
        // El ítem es plano: la organización dueña no se envía ni se puede cambiar.
        const editable = body as Partial<MedicoMock>;
        medicos[idx] = { ...medicos[idx], ...editable, organizacionId: medicos[idx].organizacionId };
      }

      config.adapter = async () => ({
        data: medicos[idx],
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    if (medicoPorId && method === 'delete') {
      await delay();
      const id = medicoPorId[1];
      const idx = medicos.findIndex((m) => m.id === id);
      // Baja lógica idempotente: igual que el backend real, repetir la baja sigue devolviendo 204.
      if (idx !== -1) medicos[idx] = { ...medicos[idx], activo: false };

      config.adapter = async () => ({
        data: undefined,
        status: 204,
        statusText: 'No Content',
        headers: {},
        config,
      });
      return config;
    }

    // ─────────────────────────────────────────
    // CONSULTORIOS ASIGNADOS A UN MÉDICO (contrato real)
    // ─────────────────────────────────────────
    // Colección anidada al médico (`/medicos/{medicoId}/consultorios`) e ítem que es el par
    // médico-consultorio (`/medicos/{medicoId}/consultorios/{consultorioId}`). Las rutas son
    // exactas, como el resto de este archivo, y no llevan organización: el tenant sale del token,
    // igual que en la agenda de horarios.
    //
    // El listado ordena por nombre, que es parte del contrato: la pantalla lo pinta tal como llega.
    // Las dos escrituras responden 204 sin cuerpo y son idempotentes. El borrado reproduce los dos
    // conflictos del backend —consultorio principal y bloques de horario— porque es el motivo que
    // la pantalla muestra al administrador: un mock que siempre respondiera 204 escondería justo
    // la regla que la interfaz tiene que explicar.
    // Sobre `ruta` y no sobre `url`: `ruta` es la URL sin query string, que es la convención del
    // resto del adaptador. Con `url`, una petición con parámetros no casa con el ancla `$` y la
    // ruta cae en el 404 genérico.
    const coleccionDeConsultoriosDelMedico = ruta.match(/^\/medicos\/([^/]+)\/consultorios\/?$/);
    const consultorioAsignadoDelMedico = ruta.match(/^\/medicos\/([^/]+)\/consultorios\/([^/]+)\/?$/);

    if (coleccionDeConsultoriosDelMedico && method === 'get') {
      await delay();
      const medicoId = coleccionDeConsultoriosDelMedico[1];
      // Un id mal escrito responde 404 y no una lista vacía que ocultaría el error, igual que el
      // backend.
      if (!medicos.some((m) => m.id === medicoId)) {
        config.adapter = async () => ({
          data: { mensaje: 'Médico no encontrado' },
          status: 404,
          statusText: 'Not Found',
          headers: {},
          config,
        });
        return config;
      }
      const asignados = asignaciones
        .filter((a) => a.medicoId === medicoId)
        .map((a) => consultorios.find((c) => c.id === a.consultorioId))
        .filter((c): c is Consultorio => c !== undefined)
        .sort((a, b) => a.nombre.localeCompare(b.nombre));
      config.adapter = async () => ({
        data: asignados,
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    if (coleccionDeConsultoriosDelMedico && method === 'post') {
      await delay();
      const medicoId = coleccionDeConsultoriosDelMedico[1];
      const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data;
      const consultorio = consultorios.find((c) => c.id === body.consultorioId);

      if (!medicos.some((m) => m.id === medicoId) || !consultorio) {
        config.adapter = async () => ({
          data: { mensaje: 'Médico o consultorio no encontrado' },
          status: 404,
          statusText: 'Not Found',
          headers: {},
          config,
        });
        return config;
      }

      // Idempotente: el par ya asignado no se duplica y la respuesta es la misma.
      if (
        !asignaciones.some((a) => a.medicoId === medicoId && a.consultorioId === consultorio.id)
      ) {
        asignaciones.push({ medicoId, consultorioId: consultorio.id });
      }

      config.adapter = async () => ({
        data: undefined,
        status: 204,
        statusText: 'No Content',
        headers: {},
        config,
      });
      return config;
    }

    if (consultorioAsignadoDelMedico && method === 'delete') {
      await delay();
      const medicoId = consultorioAsignadoDelMedico[1];
      const consultorioId = consultorioAsignadoDelMedico[2];
      const medico = medicos.find((m) => m.id === medicoId);

      if (!medico || !consultorios.some((c) => c.id === consultorioId)) {
        config.adapter = async () => ({
          data: { mensaje: 'Consultorio no encontrado' },
          status: 404,
          statusText: 'Not Found',
          headers: {},
          config,
        });
        return config;
      }

      if (medico.consultorioId === consultorioId) {
        config.adapter = async () => ({
          data: {
            mensaje:
              `No se puede quitar el consultorio ${consultorioId} del médico ${medicoId}` +
              ': es su consultorio principal, la referencia por defecto de su agenda y de sus ' +
              'pacientes. El consultorio principal no se retira',
          },
          status: 409,
          statusText: 'Conflict',
          headers: {},
          config,
        });
        return config;
      }

      const bloques = horarios.filter(
        (h) => h.medicoId === medicoId && h.consultorioId === consultorioId,
      );
      if (bloques.length > 0) {
        config.adapter = async () => ({
          data: {
            mensaje:
              `No se puede quitar el consultorio ${consultorioId} del médico ${medicoId}` +
              `: todavía tiene ${bloques.length} ` +
              (bloques.length === 1 ? 'bloque de horario' : 'bloques de horario') +
              ' del médico. Cambiá esos bloques a otro consultorio asignado o eliminálos antes de ' +
              'retirar este',
          },
          status: 409,
          statusText: 'Conflict',
          headers: {},
          config,
        });
        return config;
      }

      const idx = asignaciones.findIndex(
        (a) => a.medicoId === medicoId && a.consultorioId === consultorioId,
      );
      // Borrado físico e idempotente: retirar un vínculo que ya no estaba responde igual.
      if (idx !== -1) asignaciones.splice(idx, 1);

      config.adapter = async () => ({
        data: undefined,
        status: 204,
        statusText: 'No Content',
        headers: {},
        config,
      });
      return config;
    }

    // ─────────────────────────────────────────
    // HORARIOS DE MEDICO (HU3-5, contrato real)
    // ─────────────────────────────────────────
    // Colección anidada al médico dueño de la agenda (`/medicos/{medicoId}/horarios`) e ítem plano
    // (`/horarios/{id}`). El backend real valida también rango horario y solapamiento entre
    // bloques del mismo médico; el mock simplifica a las dos validaciones expresables sin
    // consultar el resto de la agenda (rango y duración), documentado aquí para no prometer una
    // paridad que no tiene.
    const coleccionDeHorarios = ruta.match(/^\/medicos\/([^/]+)\/horarios\/?$/);
    const horarioPorId = ruta.match(/^\/horarios\/([^/]+)\/?$/);
    const DURACIONES_VALIDAS = new Set([20, 30, 45, 60]);

    /** Nombre del consultorio del mock, para no prometer un nombre que el store no tiene. */
    const nombreDelConsultorio = (id: string | undefined) =>
      consultorios.find((c) => c.id === id)?.nombre ?? '';

    /** Un bloque solo puede apuntar a un consultorio asignado al médico (regla de la V6). */
    const consultorioEstaAsignado = (medicoId: string, consultorioId: string) =>
      asignaciones.some((a) => a.medicoId === medicoId && a.consultorioId === consultorioId);

    if (coleccionDeHorarios && method === 'get') {
      await delay();
      const medicoId = coleccionDeHorarios[1];
      const delMedico = horarios
        .filter((h) => h.medicoId === medicoId)
        .sort((a, b) => a.diaSemana - b.diaSemana || a.horaInicio.localeCompare(b.horaInicio));
      config.adapter = async () => ({
        data: delMedico,
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    if (coleccionDeHorarios && method === 'post') {
      await delay();
      const medicoId = coleccionDeHorarios[1];
      const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data;

      if (body.horaInicio >= body.horaFin || !DURACIONES_VALIDAS.has(body.duracionConsulta)) {
        config.adapter = async () => ({
          data: { message: 'Rango horario inválido o duración no permitida' },
          status: 400,
          statusText: 'Bad Request',
          headers: {},
          config,
        });
        return config;
      }

      // `consultorioId` es opcional en el alta: sin él el bloque va al consultorio principal del
      // médico, igual que el backend. Si viene, tiene que estar asignado —es la regla «primero
      // asignar, después agendar»— o el bloque mentiría sobre dónde se atiende.
      const medico = medicos.find((m) => m.id === medicoId);
      const consultorioId: string | undefined = body.consultorioId ?? medico?.consultorioId;
      if (!consultorioId || !consultorioEstaAsignado(medicoId, consultorioId)) {
        config.adapter = async () => ({
          data: {
            mensaje:
              `El consultorio ${consultorioId ?? ''} no está asignado al médico ${medicoId}` +
              ': primero hay que asignarlo al médico y después crear o mover el bloque' +
              ' de horario a ese consultorio',
          },
          status: 409,
          statusText: 'Conflict',
          headers: {},
          config,
        });
        return config;
      }

      const newHorario: HorarioMedico = {
        id: `horario-${Date.now()}`,
        ...body,
        medicoId,
        // El nombre viaja en el DTO para que la fila lo pinte sin pedir el consultorio aparte.
        consultorioId,
        consultorioNombre: nombreDelConsultorio(consultorioId),
      };
      horarios.unshift(newHorario);
      config.adapter = async () => ({
        data: newHorario,
        status: 201,
        statusText: 'Created',
        headers: { Location: `/api/v1/horarios/${newHorario.id}` },
        config,
      });
      return config;
    }

    if (horarioPorId && method === 'put') {
      await delay();
      const id = horarioPorId[1];
      const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data;
      const idx = horarios.findIndex((h) => h.id === id);

      if (body.horaInicio >= body.horaFin || !DURACIONES_VALIDAS.has(body.duracionConsulta)) {
        config.adapter = async () => ({
          data: { message: 'Rango horario inválido o duración no permitida' },
          status: 400,
          statusText: 'Bad Request',
          headers: {},
          config,
        });
        return config;
      }

      if (idx !== -1) {
        // En la edición, un cuerpo sin `consultorioId` conserva el consultorio actual del bloque:
        // el PUT reemplaza día, horas y duración, no muda el bloque de consultorio en silencio.
        const consultorioId = body.consultorioId ?? horarios[idx].consultorioId;
        if (
          body.consultorioId &&
          !consultorioEstaAsignado(horarios[idx].medicoId, body.consultorioId)
        ) {
          config.adapter = async () => ({
            data: {
              mensaje:
                `El consultorio ${body.consultorioId} no está asignado al médico ` +
                `${horarios[idx].medicoId}: primero hay que asignarlo al médico y después crear o` +
                ' mover el bloque de horario a ese consultorio',
            },
            status: 409,
            statusText: 'Conflict',
            headers: {},
            config,
          });
          return config;
        }
        // El médico dueño de la agenda no se envía ni se puede cambiar.
        const editable = body as Partial<HorarioMedico>;
        horarios[idx] = {
          ...horarios[idx],
          ...editable,
          medicoId: horarios[idx].medicoId,
          consultorioId,
          consultorioNombre: nombreDelConsultorio(consultorioId),
        };
      }

      config.adapter = async () => ({
        data: horarios[idx],
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    if (horarioPorId && method === 'delete') {
      await delay();
      const id = horarioPorId[1];
      const idx = horarios.findIndex((h) => h.id === id);
      if (idx === -1) {
        // Borrado físico y no idempotente: repetirlo sobre un bloque ya eliminado es 404.
        config.adapter = async () => ({
          data: { message: 'Bloque de disponibilidad no encontrado' },
          status: 404,
          statusText: 'Not Found',
          headers: {},
          config,
        });
        return config;
      }
      horarios.splice(idx, 1);

      config.adapter = async () => ({
        data: undefined,
        status: 204,
        statusText: 'No Content',
        headers: {},
        config,
      });
      return config;
    }

    // ─────────────────────────────────────────
    // CONSULTORIOS (HU3-5)
    // ─────────────────────────────────────────
    // Mismo contrato real que Pacientes: colección anidada a la organización dueña
    // (`/organizaciones/{id}/consultorios`) e ítem plano (`/consultorios/{id}`).
    const coleccionDeConsultorios = ruta.match(/^\/organizaciones\/([^/]+)\/consultorios\/?$/);
    const consultorioPorId = ruta.match(/^\/consultorios\/([^/]+)\/?$/);

    if (coleccionDeConsultorios && method === 'get') {
      await delay();
      const organizacionId = coleccionDeConsultorios[1];
      const activos = consultorios
        .filter((c) => c.organizacionId === organizacionId && c.activo)
        .sort((a, b) => a.nombre.localeCompare(b.nombre));
      config.adapter = async () => ({
        data: activos,
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    if (coleccionDeConsultorios && method === 'post') {
      await delay();
      const organizacionId = coleccionDeConsultorios[1];
      const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data;
      const newConsultorio: Consultorio = {
        id: `room-${Date.now()}`,
        activo: true,
        createdAt: new Date().toISOString(),
        ...body,
        // El dueño lo fija el path: si el cuerpo trae otro, no puede cambiarlo.
        organizacionId,
      };
      consultorios.unshift(newConsultorio);
      config.adapter = async () => ({
        data: newConsultorio,
        status: 201,
        statusText: 'Created',
        headers: { Location: `/api/v1/consultorios/${newConsultorio.id}` },
        config,
      });
      return config;
    }

    if (consultorioPorId && method === 'get') {
      await delay();
      const id = consultorioPorId[1];
      const found = consultorios.find((c) => c.id === id);
      if (!found) {
        config.adapter = async () => ({
          data: { message: 'Consultorio no encontrado' },
          status: 404,
          statusText: 'Not Found',
          headers: {},
          config,
        });
        return config;
      }
      config.adapter = async () => ({
        data: found,
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    if (consultorioPorId && method === 'put') {
      await delay();
      const id = consultorioPorId[1];
      const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data;
      const idx = consultorios.findIndex((c) => c.id === id);

      if (idx !== -1) {
        // El ítem es plano: la organización dueña no se envía ni se puede cambiar.
        const editable = body as Partial<Consultorio>;
        consultorios[idx] = { ...consultorios[idx], ...editable, organizacionId: consultorios[idx].organizacionId };
      }

      config.adapter = async () => ({
        data: consultorios[idx],
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    if (consultorioPorId && method === 'delete') {
      await delay();
      const id = consultorioPorId[1];
      const idx = consultorios.findIndex((c) => c.id === id);
      // Baja lógica idempotente: igual que el backend real, repetir la baja sigue devolviendo 204.
      if (idx !== -1) consultorios[idx] = { ...consultorios[idx], activo: false };

      config.adapter = async () => ({
        data: undefined,
        status: 204,
        statusText: 'No Content',
        headers: {},
        config,
      });
      return config;
    }

    // ─────────────────────────────────────────
    // CITAS & AGENDA — las seis rutas del `CitaController`, con el contrato plano en camelCase:
    // la cita lleva `pacienteId`, `medicoId` y `consultorioId`, nunca las entidades embebidas.
    // ─────────────────────────────────────────
    const agendaDelMedico = ruta.match(/^\/medicos\/([^/]+)\/citas\/?$/);
    const citasDeLaOrganizacion = ruta.match(/^\/organizaciones\/([^/]+)\/citas\/?$/);
    const citaPorId = ruta.match(/^\/citas\/([^/]+)\/?$/);
    const estadoDeCita = ruta.match(/^\/citas\/([^/]+)\/estado\/?$/);
    const cancelacionDeCita = ruta.match(/^\/citas\/([^/]+)\/cancelar\/?$/);
    const reprogramacionDeCita = ruta.match(/^\/citas\/([^/]+)\/reprogramar\/?$/);

    /** Cuerpo de la petición, venga como objeto o como JSON. */
    const cuerpoDeLaPeticion = () =>
      typeof config.data === 'string' ? JSON.parse(config.data) : config.data;

    /**
     * Rechazo con la forma del backend (`ErrorResponse.mensaje`). Se lanza en vez de devolverse
     * porque el veredicto de estado (`settle`) vive dentro de los adaptadores integrados de Axios:
     * un `status` 4xx devuelto por un adaptador propio resolvería la promesa y la pantalla nunca
     * ejercitaría su rama de error en desarrollo.
     */
    const rechazo = (status: number, statusText: string, mensaje: string): never => {
      throw new AxiosError(
        `Request failed with status code ${status}`,
        AxiosError.ERR_BAD_REQUEST,
        config,
        undefined,
        { data: { codigo: status, error: statusText, mensaje }, status, statusText, headers: {}, config },
      );
    };

    /** Parámetro de la petición, venga en `params` o ya serializado en la URL. */
    const parametro = (nombre: string): string | null => {
      const deLaUrl = new URLSearchParams(url.split('?')[1] ?? '').get(nombre);
      const deParams = (config.params as Record<string, unknown> | undefined)?.[nombre];
      return typeof deParams === 'string' ? deParams : deLaUrl;
    };

    /** Campo de texto opcional del cuerpo: cadena vacía o ausente se normaliza a `null`. */
    const texto = (valor: unknown): string | null =>
      typeof valor === 'string' && valor.trim() !== '' ? valor : null;

    /** Campo numérico opcional del cuerpo: cualquier otra cosa se normaliza a `null`. */
    const numero = (valor: unknown): number | null => (typeof valor === 'number' ? valor : null);

    /**
     * Duración que el backend hereda del bloque de horario del médico que contiene el inicio; si la
     * fecha cae fuera de todo bloque, el atajo del mock. El mock no valida horario ni solapamiento
     * —eso exige mirar la agenda entera—, igual que el resto de sus simplificaciones documentadas.
     */
    const duracionDelBloque = (medicoId: string, fechaHora: string): number => {
      const { fecha, hora } = fechaYHoraLocal(fechaHora);
      const diaSemana = new Date(`${fecha}T00:00:00`).getDay();
      const bloque = horarios.find(
        (h) =>
          h.medicoId === medicoId &&
          h.diaSemana === diaSemana &&
          h.horaInicio.slice(0, 5) <= hora &&
          hora < h.horaFin.slice(0, 5),
      );
      return bloque?.duracionConsulta ?? medicos.find((m) => m.id === medicoId)?.duracionConsultaMin ?? 30;
    };

    /** Categoría de quien cancela: el backend la deriva del rol del token, nunca del cuerpo. */
    const categoriaDeCancelacion = (cfg: InternalAxiosRequestConfig): CanceladaPor => {
      const header = cfg.headers?.get?.('Authorization') as string | undefined;
      const payload = header?.replace(/^Bearer\s+/i, '').split('.')[1];
      if (!payload) return 'ADMIN';
      try {
        const rol = JSON.parse(atob(payload)).role;
        if (rol === 'MEDICO' || rol === 'RECEPCIONISTA' || rol === 'PACIENTE') return rol;
        return 'ADMIN';
      } catch {
        return 'ADMIN';
      }
    };

    /** Una cita viva es la que todavía admite cancelación, cambio de estado o reprogramación. */
    const esCitaViva = (estado: EstadoCita) =>
      estado === 'SIN_CONFIRMAR' || estado === 'CONFIRMADA';

    const reemplazarCita = (actualizada: Cita) => {
      appointments = appointments.map((c) => (c.id === actualizada.id ? actualizada : c));
    };

    const citaDelMock = (id: string) => appointments.find((c) => c.id === id);

    const respuestaCita = (cita: Cita, status = 200, statusText = 'OK') => {
      config.adapter = async () => ({ data: cita, status, statusText, headers: {}, config });
      return config;
    };

    // GET /medicos/{medicoId}/citas?desde=&hasta= — rango semiabierto, ambos extremos obligatorios.
    if (agendaDelMedico && method === 'get') {
      await delay();
      const medicoId = agendaDelMedico[1];
      const desdeMs = Date.parse(parametro('desde') ?? '');
      const hastaMs = Date.parse(parametro('hasta') ?? '');
      if (Number.isNaN(desdeMs) || Number.isNaN(hastaMs) || desdeMs >= hastaMs) {
        return rechazo(
          400,
          'Bad Request',
          'El rango de la agenda es obligatorio: `desde` y `hasta` en ISO-8601, con desde anterior a hasta',
        );
      }

      const deLaAgenda = appointments
        .filter(
          (c) =>
            c.medicoId === medicoId &&
            Date.parse(c.fechaHora) >= desdeMs &&
            Date.parse(c.fechaHora) < hastaMs,
        )
        .sort((a, b) => Date.parse(a.fechaHora) - Date.parse(b.fechaHora));

      config.adapter = async () => ({
        data: deLaAgenda,
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    // GET /citas/{id}
    if (citaPorId && method === 'get') {
      await delay();
      const cita = citaDelMock(citaPorId[1]);
      if (!cita) return rechazo(404, 'Not Found', 'Cita no encontrada');
      return respuestaCita(cita);
    }

    // POST /organizaciones/{organizacionId}/citas — 201 + Location. La duración y el estado los
    // pone el servidor: el cuerpo solo trae paciente, médico, consultorio, inicio y motivo.
    if (citasDeLaOrganizacion && method === 'post') {
      await delay();
      const body = cuerpoDeLaPeticion();
      if (!body.pacienteId || !body.medicoId || !body.consultorioId || !body.fechaHora) {
        return rechazo(
          400,
          'Bad Request',
          'El alta de una cita exige pacienteId, medicoId, consultorioId y fechaHora',
        );
      }

      const nueva: Cita = {
        id: `apt-${Date.now()}`,
        organizacionId: citasDeLaOrganizacion[1],
        pacienteId: body.pacienteId,
        medicoId: body.medicoId,
        consultorioId: body.consultorioId,
        fechaHora: body.fechaHora,
        duracionMin: duracionDelBloque(body.medicoId, body.fechaHora),
        estado: 'SIN_CONFIRMAR',
        motivo: typeof body.motivo === 'string' ? body.motivo : null,
        motivoCancelacion: null,
        canceladaEn: null,
        canceladaPor: null,
        citaOrigenId: null,
        createdAt: new Date().toISOString(),
      };
      appointments.unshift(nueva);

      config.adapter = async () => ({
        data: nueva,
        status: 201,
        statusText: 'Created',
        headers: { Location: `/api/v1/citas/${nueva.id}` },
        config,
      });
      return config;
    }

    // PATCH /citas/{id}/estado — no cancela y respeta la matriz de transiciones del backend.
    if (estadoDeCita && method === 'patch') {
      await delay();
      const cita = citaDelMock(estadoDeCita[1]);
      if (!cita) return rechazo(404, 'Not Found', 'Cita no encontrada');

      const { estado } = cuerpoDeLaPeticion();
      if (estado === 'CANCELADA') {
        return rechazo(
          400,
          'Bad Request',
          'Una cita no se cancela por el cambio de estado: usa POST /citas/{id}/cancelar con el motivo',
        );
      }

      const aristas: Record<string, EstadoCita[]> = {
        SIN_CONFIRMAR: ['CONFIRMADA', 'NO_ASISTIO'],
        CONFIRMADA: ['ATENDIDA', 'NO_ASISTIO'],
      };
      if (!(aristas[cita.estado] ?? []).includes(estado)) {
        return rechazo(409, 'Conflict', `La cita no puede pasar de ${cita.estado} a ${estado}`);
      }

      // Misma regla que el backend: el expediente documenta una atención que ya ocurrió.
      if (estado === 'ATENDIDA' && Date.parse(cita.fechaHora) > Date.now()) {
        return rechazo(
          409,
          'Conflict',
          `La cita no puede marcarse ATENDIDA en ${cita.fechaHora}: todavía no ha empezado. ` +
            'Marca la atención cuando haya pasado su hora de inicio',
        );
      }

      const actualizada: Cita = { ...cita, estado };
      reemplazarCita(actualizada);
      return respuestaCita(actualizada);
    }

    // POST /citas/{id}/cancelar — verbo propio: exige motivo; la fecha y la categoría de quien
    // cancela las pone el servidor, esta última a partir del rol del token.
    if (cancelacionDeCita && method === 'post') {
      await delay();
      const cita = citaDelMock(cancelacionDeCita[1]);
      if (!cita) return rechazo(404, 'Not Found', 'Cita no encontrada');

      const { motivo } = cuerpoDeLaPeticion();
      if (typeof motivo !== 'string' || motivo.trim() === '') {
        return rechazo(400, 'Bad Request', 'El motivo de la cancelación es obligatorio');
      }
      if (!esCitaViva(cita.estado)) {
        return rechazo(
          409,
          'Conflict',
          `La cita ya terminó su ciclo en ${cita.estado} y no se cancela`,
        );
      }

      const cancelada: Cita = {
        ...cita,
        estado: 'CANCELADA',
        motivoCancelacion: motivo,
        canceladaEn: new Date().toISOString(),
        canceladaPor: categoriaDeCancelacion(config),
      };
      reemplazarCita(cancelada);
      return respuestaCita(cancelada);
    }

    // POST /citas/{id}/reprogramar — 201 con la cita NUEVA, enlazada por `citaOrigenId`; la
    // original pasa a REAGENDADA si seguía viva y conserva su estado terminal si no.
    if (reprogramacionDeCita && method === 'post') {
      await delay();
      const original = citaDelMock(reprogramacionDeCita[1]);
      if (!original) return rechazo(404, 'Not Found', 'Cita original no encontrada');

      const body = cuerpoDeLaPeticion();
      if (!body.fechaHora || !body.consultorioId) {
        return rechazo(400, 'Bad Request', 'La reprogramación exige fechaHora y consultorioId');
      }
      if (original.estado === 'CANCELADA' || original.estado === 'REAGENDADA') {
        return rechazo(409, 'Conflict', `Una cita ${original.estado} no se reprograma`);
      }

      const nueva: Cita = {
        id: `apt-${Date.now()}`,
        organizacionId: original.organizacionId,
        pacienteId: original.pacienteId,
        medicoId: original.medicoId,
        consultorioId: body.consultorioId,
        fechaHora: body.fechaHora,
        duracionMin: duracionDelBloque(original.medicoId, body.fechaHora),
        estado: 'SIN_CONFIRMAR',
        motivo: original.motivo,
        motivoCancelacion: null,
        canceladaEn: null,
        canceladaPor: null,
        citaOrigenId: original.id,
        createdAt: new Date().toISOString(),
      };
      appointments.unshift(nueva);
      if (esCitaViva(original.estado)) {
        reemplazarCita({ ...original, estado: 'REAGENDADA' });
      }

      config.adapter = async () => ({
        data: nueva,
        status: 201,
        statusText: 'Created',
        headers: { Location: `/api/v1/citas/${nueva.id}` },
        config,
      });
      return config;
    }

    // ─────────────────────────────────────────
    // COBROS & RESUMEN
    // ─────────────────────────────────────────
    if (ruta.includes('/cobros') && method === 'get') {
      await delay();
      config.adapter = async () => ({
        data: mockPayments,
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    // ─────────────────────────────────────────
    // EXPEDIENTE — NOTA DE CONSULTA (contrato real)
    //
    // Las siete rutas del `NotaConsultaController`: el alta y el listado cuelgan de la cita, el
    // historial del paciente exige rango y el resto son planas sobre `/notas/{id}`. La nota es
    // `NotaConsultaResponse` plana en camelCase —`contenido` libre, `cerradaEn`, `correccionDe`—,
    // no la nota SOAP con secciones que el backend no tiene. El mock reproduce los rechazos que la
    // pantalla muestra tal cual en desarrollo: solo se documenta una atención realizada, una sola
    // original por cita, se edita solo el borrador y se corrige solo la original cerrada.
    // ─────────────────────────────────────────
    const notasDeLaCita = ruta.match(/^\/citas\/([^/]+)\/notas\/?$/);
    const notasDelPaciente = ruta.match(/^\/pacientes\/([^/]+)\/notas\/?$/);
    const notaPorId = ruta.match(/^\/notas\/([^/]+)\/?$/);
    const cierreDeNota = ruta.match(/^\/notas\/([^/]+)\/cerrar\/?$/);
    const correccionesDeNota = ruta.match(/^\/notas\/([^/]+)\/correcciones\/?$/);

    /**
     * `contenido` es el único campo que la corrección admite y es obligatorio: en blanco no
     * documenta nada, así que una cadena vacía responde 400 igual que un cuerpo sin el campo. Se
     * guarda tal cual llegó.
     */
    const contenidoDeLaNota = (): string | null => {
      const body = cuerpoDeLaPeticion();
      const contenido = typeof body?.contenido === 'string' ? body.contenido : '';
      return contenido.trim() === '' ? null : contenido;
    };

    /** Descripción del catálogo para un código CIE-10, igual que el `JOIN` del backend. */
    const descripcionCie10 = (codigo: string | null): string | null =>
      codigo ? (mockCie10Catalog.find((c) => c.codigo === codigo)?.descripcion ?? null) : null;

    /**
     * Campos clínicos del alta y de la edición del borrador: el mismo cuerpo para los dos verbos,
     * igual que `NotaConsultaRequest`. `contenido`, `diagnosticoTexto` y `tratamiento` son
     * obligatorios; el resto son los signos vitales y el código CIE-10, opcionales.
     */
    const camposClinicosDeLaNota = () => {
      const body = cuerpoDeLaPeticion();
      const contenido = texto(body?.contenido);
      const diagnosticoTexto = texto(body?.diagnosticoTexto);
      const tratamiento = texto(body?.tratamiento);
      if (contenido === null || diagnosticoTexto === null || tratamiento === null) return null;

      const diagnosticoCie10 = texto(body?.diagnosticoCie10);

      return {
        contenido,
        tallaCm: numero(body?.tallaCm),
        pesoKg: numero(body?.pesoKg),
        temperaturaC: numero(body?.temperaturaC),
        taSistolica: numero(body?.taSistolica),
        taDiastolica: numero(body?.taDiastolica),
        frecuenciaCardiaca: numero(body?.frecuenciaCardiaca),
        frecuenciaRespiratoria: numero(body?.frecuenciaRespiratoria),
        diagnosticoCie10,
        diagnosticoCie10Descripcion: descripcionCie10(diagnosticoCie10),
        diagnosticoTexto,
        tratamiento,
      };
    };

    /**
     * La cuenta que firma sale del token (`sub`), como en el backend: `autorId` es la cuenta, no el
     * médico. Sin sesión en la petición se usa la cuenta del médico de la cita, que es la que el
     * token llevaría en el flujo real.
     */
    const autorDeLaNota = (cfg: InternalAxiosRequestConfig, porDefecto: string): string =>
      subDeLaSesion(cfg) ?? porDefecto;

    /** Cuenta de usuario del médico de la cita: el autor cuando la petición no trae token. */
    const cuentaDelMedico = (medicoId: string): string =>
      usuarios.find((u) => u.medicoId === medicoId)?.id ?? 'usr-doc-1';

    /** Nombre visible del autor, como lo resuelve el backend: el nombre de la cuenta y, si no lo
     *  tiene, su correo. */
    const autorNombreDeLaNota = (autorId: string): string => {
      const cuenta = usuarios.find((u) => u.id === autorId);
      return cuenta?.nombre?.trim() || cuenta?.email || autorId;
    };

    const notaDelMock = (id: string) => notas.find((n) => n.id === id);

    const reemplazarNota = (actualizada: NotaConsulta) => {
      notas = notas.map((n) => (n.id === actualizada.id ? actualizada : n));
    };

    const respuestaNota = (
      nota: NotaConsulta,
      status = 200,
      statusText = 'OK',
      headers: Record<string, string> = {},
    ) => {
      config.adapter = async () => ({ data: nota, status, statusText, headers, config });
      return config;
    };

    /** Orden del servidor: la original primero y, tras ella, sus correcciones por `createdAt`. */
    const ordenDeLasNotas = (a: NotaConsulta, b: NotaConsulta) => {
      const correccion = Number(a.correccionDe !== null) - Number(b.correccionDe !== null);
      return correccion !== 0 ? correccion : Date.parse(a.createdAt) - Date.parse(b.createdAt);
    };

    // POST /citas/{citaId}/notas — 201 + Location. Nace en borrador: `cerradaEn` lo pone el cierre.
    if (notasDeLaCita && method === 'post') {
      await delay();
      const campos = camposClinicosDeLaNota();
      if (campos === null) {
        return rechazo(
          400,
          'Bad Request',
          'La nota exige `contenido`, `diagnosticoTexto` y `tratamiento`: son el contenido mínimo de toda nota de evolución',
        );
      }

      const cita = citaDelMock(notasDeLaCita[1]);
      if (!cita) return rechazo(404, 'Not Found', 'Cita no encontrada');

      // Misma regla que el backend: el expediente documenta una atención que ya ocurrió.
      if (cita.estado !== 'ATENDIDA') {
        return rechazo(
          409,
          'Conflict',
          `La nota documenta una atención realizada: la cita está ${cita.estado} y debe estar ATENDIDA`,
        );
      }

      // Una sola original por cita: la enmienda va como corrección sobre la cerrada.
      if (notas.some((n) => n.citaId === cita.id && n.correccionDe === null)) {
        return rechazo(
          409,
          'Conflict',
          `La cita ${cita.id} ya tiene su nota original: corrígela en lugar de registrar otra`,
        );
      }

      const autorId = autorDeLaNota(config, cuentaDelMedico(cita.medicoId));
      const nueva: NotaConsulta = {
        id: `note-${Date.now()}`,
        citaId: cita.id,
        pacienteId: cita.pacienteId,
        autorId,
        autorNombre: autorNombreDeLaNota(autorId),
        ...campos,
        cerradaEn: null,
        correccionDe: null,
        createdAt: new Date().toISOString(),
      };
      notas.unshift(nueva);
      return respuestaNota(nueva, 201, 'Created', { Location: `/api/v1/notas/${nueva.id}` });
    }

    // GET /citas/{citaId}/notas — la original y sus correcciones, en el orden del servidor.
    if (notasDeLaCita && method === 'get') {
      await delay();
      const cita = citaDelMock(notasDeLaCita[1]);
      if (!cita) return rechazo(404, 'Not Found', 'Cita no encontrada');

      config.adapter = async () => ({
        data: notas.filter((n) => n.citaId === cita.id).sort(ordenDeLasNotas),
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    // GET /notas/{id}
    if (notaPorId && method === 'get') {
      await delay();
      const nota = notaDelMock(notaPorId[1]);
      if (!nota) return rechazo(404, 'Not Found', 'Nota no encontrada');
      return respuestaNota(nota);
    }

    // GET /pacientes/{pacienteId}/notas?desde=&hasta= — rango semiabierto por `createdAt`, con los
    // dos extremos obligatorios: el contrato no ofrece una lectura sin rango.
    if (notasDelPaciente && method === 'get') {
      await delay();
      const desde = parametro('desde');
      const hasta = parametro('hasta');
      const desdeMs = Date.parse(desde ?? '');
      const hastaMs = Date.parse(hasta ?? '');
      if (Number.isNaN(desdeMs) || Number.isNaN(hastaMs)) {
        return rechazo(
          400,
          'Bad Request',
          'El historial es obligatorio: `desde` y `hasta` en ISO-8601',
        );
      }
      if (desdeMs >= hastaMs) {
        return rechazo(
          400,
          'Bad Request',
          `El rango del historial está invertido: ${desde} no es anterior a ${hasta}`,
        );
      }

      config.adapter = async () => ({
        data: notas
          .filter((n) => {
            const instante = Date.parse(n.createdAt);
            return n.pacienteId === notasDelPaciente[1] && instante >= desdeMs && instante < hastaMs;
          })
          .sort((a, b) => Date.parse(a.createdAt) - Date.parse(b.createdAt)),
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    // PUT /notas/{id} — solo el borrador se reescribe; la cerrada se corrige con otra fila.
    if (notaPorId && method === 'put') {
      await delay();
      const nota = notaDelMock(notaPorId[1]);
      if (!nota) return rechazo(404, 'Not Found', 'Nota no encontrada');

      const campos = camposClinicosDeLaNota();
      if (campos === null) {
        return rechazo(
          400,
          'Bad Request',
          'La nota exige `contenido`, `diagnosticoTexto` y `tratamiento`: son el contenido mínimo de toda nota de evolución',
        );
      }
      if (nota.cerradaEn !== null) {
        return rechazo(
          409,
          'Conflict',
          'La nota está cerrada y no se edita: su enmienda es una corrección sobre la original',
        );
      }

      const actualizada: NotaConsulta = { ...nota, ...campos };
      reemplazarNota(actualizada);
      return respuestaNota(actualizada);
    }

    // POST /notas/{id}/cerrar — 200 idempotente: cerrar la que ya estaba cerrada devuelve la misma
    // nota y conserva su `cerradaEn`, sin volver a sellarla.
    if (cierreDeNota && method === 'post') {
      await delay();
      const nota = notaDelMock(cierreDeNota[1]);
      if (!nota) return rechazo(404, 'Not Found', 'Nota no encontrada');
      if (nota.cerradaEn !== null) return respuestaNota(nota);

      const cerrada: NotaConsulta = { ...nota, cerradaEn: new Date().toISOString() };
      reemplazarNota(cerrada);
      return respuestaNota(cerrada);
    }

    // POST /notas/{id}/correcciones — 201 + Location con la corrección, que es otra nota: la
    // original sigue cerrada y con su texto.
    if (correccionesDeNota && method === 'post') {
      await delay();
      const original = notaDelMock(correccionesDeNota[1]);
      if (!original) return rechazo(404, 'Not Found', 'Nota no encontrada');

      // Una corrección no se corrige: la enmienda va sobre la nota original.
      if (original.correccionDe !== null) {
        return rechazo(
          409,
          'Conflict',
          `La nota ${original.id} es una corrección: corrige la nota original ${original.correccionDe}`,
        );
      }
      if (original.cerradaEn === null) {
        return rechazo(
          409,
          'Conflict',
          'La nota está en borrador y todavía se puede editar: ciérrala antes de corregirla',
        );
      }

      const contenido = contenidoDeLaNota();
      if (contenido === null) {
        return rechazo(
          400,
          'Bad Request',
          'La corrección exige `contenido`: sin texto no documenta nada',
        );
      }

      const ahora = new Date().toISOString();
      const autorIdDeLaCorreccion = autorDeLaNota(config, original.autorId);
      const correccion: NotaConsulta = {
        id: `note-${Date.now()}`,
        citaId: original.citaId,
        pacienteId: original.pacienteId,
        autorId: autorIdDeLaCorreccion,
        autorNombre: autorNombreDeLaNota(autorIdDeLaCorreccion),
        contenido,
        // Su contrato de alta solo enmienda `contenido`: el dato estructurado vigente sigue siendo
        // el de la nota original.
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
        // Nace cerrada: es una enmienda firmada, no un borrador editable.
        cerradaEn: ahora,
        correccionDe: original.id,
        createdAt: ahora,
      };
      notas.unshift(correccion);
      return respuestaNota(correccion, 201, 'Created', {
        Location: `/api/v1/notas/${correccion.id}`,
      });
    }

    // ─────────────────────────────────────────
    // EXPEDIENTE — HISTORIA CLÍNICA (contrato real)
    //
    // Las dos rutas de `HistoriaClinicaController`: existe desde el alta del paciente, con los tres
    // antecedentes en `null` hasta la primera edición. Cualquier MEDICO de la organización puede
    // leerla y editarla, sin restricción de autoría.
    // ─────────────────────────────────────────
    const historiaClinicaDelPaciente = ruta.match(/^\/pacientes\/([^/]+)\/historia-clinica\/?$/);

    if (historiaClinicaDelPaciente && method === 'get') {
      await delay();
      const pacienteId = historiaClinicaDelPaciente[1];
      const historia: HistoriaClinica = historiasClinicas.get(pacienteId) ?? {
        pacienteId,
        antecedentesHeredofamiliares: null,
        antecedentesPersonalesPatologicos: null,
        antecedentesPersonalesNoPatologicos: null,
        autorId: null,
        actualizadaEn: null,
      };
      config.adapter = async () => ({
        data: historia,
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    if (historiaClinicaDelPaciente && method === 'put') {
      await delay();
      const pacienteId = historiaClinicaDelPaciente[1];
      const body = cuerpoDeLaPeticion();
      const actualizada: HistoriaClinica = {
        pacienteId,
        antecedentesHeredofamiliares: texto(body?.antecedentesHeredofamiliares),
        antecedentesPersonalesPatologicos: texto(body?.antecedentesPersonalesPatologicos),
        antecedentesPersonalesNoPatologicos: texto(body?.antecedentesPersonalesNoPatologicos),
        autorId: autorDeLaNota(config, 'usr-doc-1'),
        actualizadaEn: new Date().toISOString(),
      };
      historiasClinicas.set(pacienteId, actualizada);
      config.adapter = async () => ({
        data: actualizada,
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    // ─────────────────────────────────────────
    // EXPEDIENTE — CATÁLOGO CIE-10 (contrato real)
    //
    // Única ruta de `Cie10Controller`: de solo lectura, la siembra la migración y ninguna ruta la
    // modifica.
    // ─────────────────────────────────────────
    if (ruta.match(/^\/cie10\/buscar\/?$/) && method === 'get') {
      await delay(100);
      const termino = (parametro('q') ?? '').toLowerCase();
      if (termino === '') return rechazo(400, 'Bad Request', "Parámetro 'q' ausente");

      const resultados = mockCie10Catalog.filter(
        (item) =>
          item.codigo.toLowerCase().includes(termino) ||
          item.descripcion.toLowerCase().includes(termino),
      );
      config.adapter = async () => ({
        data: resultados,
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    // ─────────────────────────────────────────
    // EXPEDIENTE — RECETA ESTRUCTURADA (contrato real)
    //
    // Las cuatro rutas de `PrescripcionController`: la colección cuelga de la nota, que es el
    // ancla clínica; el ítem es plano y suspender/reactivar son verbos propios, como
    // `/medicos/{id}/activar`.
    // ─────────────────────────────────────────
    const prescripcionesDeLaNota = ruta.match(/^\/notas\/([^/]+)\/prescripciones\/?$/);
    const suspensionDePrescripcion = ruta.match(/^\/prescripciones\/([^/]+)\/suspender\/?$/);
    const reactivacionDePrescripcion = ruta.match(/^\/prescripciones\/([^/]+)\/reactivar\/?$/);

    // POST /notas/{notaId}/prescripciones — 201 + Location. Solo sobre la nota original en borrador.
    if (prescripcionesDeLaNota && method === 'post') {
      await delay();
      const nota = notaDelMock(prescripcionesDeLaNota[1]);
      if (!nota) return rechazo(404, 'Not Found', 'Nota no encontrada');
      if (nota.correccionDe !== null) {
        return rechazo(409, 'Conflict', 'La nota es una corrección: no tiene receta propia');
      }
      if (nota.cerradaEn !== null) {
        return rechazo(409, 'Conflict', 'La nota está cerrada: ya es registro clínico');
      }

      const body = cuerpoDeLaPeticion();
      const medicamento = texto(body?.medicamento);
      const dosis = texto(body?.dosis);
      const frecuencia = texto(body?.frecuencia);
      const duracion = texto(body?.duracion);
      if (medicamento === null || dosis === null || frecuencia === null || duracion === null) {
        return rechazo(
          400,
          'Bad Request',
          'El medicamento exige `medicamento`, `dosis`, `frecuencia` y `duracion`',
        );
      }

      const nueva: Prescripcion = {
        id: `rx-${Date.now()}`,
        notaConsultaId: nota.id,
        medicamento,
        nombreComercial: texto(body?.nombreComercial),
        dosis,
        viaAdministracion: texto(body?.viaAdministracion),
        frecuencia,
        duracion,
        instrucciones: texto(body?.instrucciones),
        activo: true,
        createdAt: new Date().toISOString(),
      };
      prescripciones.unshift(nueva);
      config.adapter = async () => ({
        data: nueva,
        status: 201,
        statusText: 'Created',
        headers: { Location: `/api/v1/prescripciones/${nueva.id}` },
        config,
      });
      return config;
    }

    // GET /notas/{notaId}/prescripciones — activos y suspendidos, por fecha de alta.
    if (prescripcionesDeLaNota && method === 'get') {
      await delay();
      const notaId = prescripcionesDeLaNota[1];
      if (!notaDelMock(notaId)) return rechazo(404, 'Not Found', 'Nota no encontrada');

      config.adapter = async () => ({
        data: prescripciones
          .filter((p) => p.notaConsultaId === notaId)
          .sort((a, b) => Date.parse(a.createdAt) - Date.parse(b.createdAt)),
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      });
      return config;
    }

    // POST /prescripciones/{id}/suspender y /reactivar — idempotentes, 204 sin cuerpo.
    if ((suspensionDePrescripcion || reactivacionDePrescripcion) && method === 'post') {
      await delay();
      const id = (suspensionDePrescripcion ?? reactivacionDePrescripcion)![1];
      const idx = prescripciones.findIndex((p) => p.id === id);
      if (idx === -1) return rechazo(404, 'Not Found', 'Medicamento no encontrado');

      prescripciones[idx] = { ...prescripciones[idx], activo: Boolean(reactivacionDePrescripcion) };
      config.adapter = async () => ({
        data: undefined,
        status: 204,
        statusText: 'No Content',
        headers: {},
        config,
      });
      return config;
    }

    return config;
  });
}
