// Expediente clínico: la nota de consulta del contrato real y tres vistas de demostración.
//
// La pantalla es el orquestador (molde de `MedicosPage`): elige el paciente, reparte las pestañas y
// aplica los permisos. Cada pestaña lee lo suyo, así que un fallo de la demo no vacía la nota real
// ni al revés.

import { useCallback, useMemo, useState } from 'react';
import { Alert, Button, Card, CardContent, Select } from '@/components/ui';
import { ClipboardList, Download, FileText, Pill } from 'lucide-react';
import { mensajeDelBackend } from '@/lib/apiError';
import { cn } from '@/lib/utils';
import { useAuthStore } from '@/store/auth.store';
import { usePacientesDirectorio } from '@/features/pacientes/pacientes.queries';
import { useMedicosDirectorio } from '@/features/medicos/medicos.queries';
import { useUsuariosDirectorio } from '@/features/usuarios/usuarios.queries';
import { useOrganizacionDelExpediente } from './contextoDelExpediente.queries';
import { useCitasAtendidasDelPaciente } from './citasParaLaNota.queries';
import { nombreDelAutor as nombreDelAutorDe } from './autoria';
import { rangoDelHistorial } from './rangosDeFecha';
import { NotasPanel } from './NotasPanel';
import { DiagnosticosPanel } from './DiagnosticosPanel';
import { PrescripcionesPanel } from './PrescripcionesPanel';
import { ExportarExpediente } from './ExportarExpediente';

const MENSAJE_ERROR_PACIENTES =
  'No fue posible obtener el directorio de pacientes. Revisa la conexión con el servicio e inténtalo de nuevo.';

const TABS = [
  { key: 'notas', label: 'Notas de consulta', icon: FileText },
  { key: 'diagnosticos', label: 'Diagnósticos', icon: ClipboardList },
  { key: 'prescripciones', label: 'Prescripciones', icon: Pill },
] as const;
type TabKey = (typeof TABS)[number]['key'];

export function ExpedientePage() {
  /**
   * Organización y médico salen de los claims de la sesión, nunca de un valor por defecto (plan
   * sección 2, guardarraíl 4). Escribir una nota exige las dos cosas: solo MEDICO escribe y su
   * cuenta tiene médico asociado.
   */
  const usuario = useAuthStore((state) => state.user);
  const organizacionId = usuario?.tenantId ?? '';
  const medicoIdDeSesion = usuario?.medicoId ?? null;
  const puedeRegistrar = usuario?.role === 'MEDICO' && Boolean(medicoIdDeSesion);
  // El directorio de cuentas lo reserva el backend a ADMIN: un MEDICO no puede resolver nombres
  // ajenos y la pantalla no lo intenta.
  const puedeLeerCuentas = usuario?.role === 'ADMIN';

  const rutaPacientes = organizacionId ? `/organizaciones/${organizacionId}/pacientes` : null;
  const rutaMedicos = organizacionId ? `/organizaciones/${organizacionId}/medicos` : null;
  const rutaUsuarios =
    puedeLeerCuentas && organizacionId ? `/organizaciones/${organizacionId}/usuarios` : null;

  const pacientesQ = usePacientesDirectorio(rutaPacientes);
  const medicosQ = useMedicosDirectorio(rutaMedicos, null);
  const usuariosQ = useUsuariosDirectorio(rutaUsuarios, null);
  const organizacionQ = useOrganizacionDelExpediente(organizacionId || null);

  // El tramo del historial se fija por montaje y se reparte como propiedad: si se recalculara por
  // render, la clave de la consulta cambiaría y la pestaña volvería a pedir el expediente.
  const rango = useMemo(() => rangoDelHistorial(), []);

  const [pacienteId, setPacienteId] = useState('');
  const [activeTab, setActiveTab] = useState<TabKey>('notas');
  const [preparandoPdf, setPreparandoPdf] = useState(false);

  const citasAtendidas = useCitasAtendidasDelPaciente(
    puedeRegistrar ? medicoIdDeSesion : null,
    pacienteId || null,
  );

  const pacientes = pacientesQ.data ?? [];
  const pacienteSeleccionado = pacientes.find((paciente) => paciente.id === pacienteId);

  const medicosPorId = useMemo(
    () => new Map((medicosQ.data?.medicos ?? []).map((medico) => [medico.id, medico])),
    [medicosQ.data],
  );
  const usuariosPorId = useMemo(
    () => new Map((usuariosQ.data?.usuarios ?? []).map((cuenta) => [cuenta.id, cuenta])),
    [usuariosQ.data],
  );
  const nombreDeLaSesion = medicoIdDeSesion
    ? (medicosPorId.get(medicoIdDeSesion)?.nombre ?? null)
    : null;

  const nombreDelAutor = useCallback(
    (autorId: string) =>
      nombreDelAutorDe(autorId, {
        usuarioActualId: usuario?.id ?? null,
        nombreDeLaSesion,
        usuariosPorId,
        medicosPorId,
      }),
    [usuario?.id, nombreDeLaSesion, usuariosPorId, medicosPorId],
  );

  const cerrarPreparacionDelPdf = useCallback(() => setPreparandoPdf(false), []);

  const patientsError = pacientesQ.isError ? MENSAJE_ERROR_PACIENTES : null;

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold font-heading text-[#0B1C30] tracking-tight">
          Expediente Clínico
        </h1>
        <p className="text-xs text-[#64748B] mt-1">
          Nota de consulta del expediente real. CIE-10, diagnósticos y prescripciones siguen siendo
          datos de prueba.
        </p>
      </div>

      <Card>
        <CardContent className="p-4">
          {patientsError ? (
            <Alert variant="error" title="No se pudo cargar el directorio de pacientes">
              <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                <span>{mensajeDelBackend(pacientesQ.error, MENSAJE_ERROR_PACIENTES)}</span>
                <Button variant="outline" size="sm" onClick={() => pacientesQ.refetch()}>
                  Reintentar
                </Button>
              </div>
            </Alert>
          ) : (
            <Select
              label="Paciente"
              value={pacienteId}
              onChange={(e) => {
                setPacienteId(e.target.value);
                setPreparandoPdf(false);
              }}
              options={pacientes.map((paciente) => ({
                value: paciente.id,
                label: paciente.nombre,
              }))}
              placeholder={pacientesQ.isLoading ? 'Cargando pacientes...' : 'Selecciona un paciente...'}
              disabled={pacientesQ.isLoading}
            />
          )}
        </CardContent>
      </Card>

      {!pacienteSeleccionado ? (
        <p className="text-sm text-[#94A3B8] text-center py-12">
          Selecciona un paciente para ver su expediente clínico.
        </p>
      ) : (
        <>
          <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3 border-b border-[#E2E8F0]">
            <div className="flex items-center gap-1">
              {TABS.map((tab) => {
                const Icon = tab.icon;
                const isActive = activeTab === tab.key;
                return (
                  <button
                    key={tab.key}
                    type="button"
                    onClick={() => setActiveTab(tab.key)}
                    className={cn(
                      'inline-flex items-center gap-1.5 px-4 py-2.5 text-xs font-semibold border-b-2 -mb-px transition-colors',
                      isActive
                        ? 'border-[#0A4D68] text-[#0A4D68]'
                        : 'border-transparent text-[#64748B] hover:text-[#0B1C30]',
                    )}
                  >
                    <Icon className="w-3.5 h-3.5" />
                    {tab.label}
                  </button>
                );
              })}
            </div>

            <div className="flex items-center gap-3 pb-2">
              {preparandoPdf && organizacionQ.data && (
                <ExportarExpediente
                  paciente={pacienteSeleccionado}
                  organizacion={organizacionQ.data}
                  medicosPorId={medicosPorId}
                  nombreDelAutor={nombreDelAutor}
                  rango={rango}
                  onTerminar={cerrarPreparacionDelPdf}
                />
              )}
              <Button
                variant="outline"
                size="sm"
                onClick={() => setPreparandoPdf(true)}
                disabled={!organizacionQ.data}
                title="Incluye las notas reales y los diagnósticos y recetas de demostración"
                leftIcon={<Download className="w-3.5 h-3.5" />}
              >
                Descargar expediente (PDF)
              </Button>
            </div>
          </div>

          {activeTab === 'notas' && (
            <NotasPanel
              pacienteId={pacienteSeleccionado.id}
              pacienteNombre={pacienteSeleccionado.nombre}
              puedeRegistrar={puedeRegistrar}
              citasAtendidas={citasAtendidas.citas}
              rango={rango}
              nombreDelAutor={nombreDelAutor}
              errorDeCitas={citasAtendidas.hayError}
            />
          )}

          {activeTab === 'diagnosticos' && (
            <DiagnosticosPanel
              pacienteId={pacienteSeleccionado.id}
              pacienteNombre={pacienteSeleccionado.nombre}
              puedeRegistrar={puedeRegistrar}
            />
          )}

          {activeTab === 'prescripciones' && (
            <PrescripcionesPanel
              paciente={pacienteSeleccionado}
              puedeRegistrar={puedeRegistrar}
              medicoId={medicoIdDeSesion}
              organizacion={organizacionQ.data ?? null}
              medicosPorId={medicosPorId}
            />
          )}
        </>
      )}
    </div>
  );
}
