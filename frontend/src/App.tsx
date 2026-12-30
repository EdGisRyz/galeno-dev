import { useEffect } from 'react';
import { Routes, Route, Navigate } from 'react-router-dom';
import { MainLayout } from './layouts/MainLayout';
import { AuthLayout } from './layouts/AuthLayout';
import { LoginForm } from './features/auth/LoginForm';
import { AgendaPage } from './features/agenda/AgendaPage';
import { PacientesPage } from './features/pacientes/PacientesPage';
import { ConsultoriosPage } from './features/consultorios/ConsultoriosPage';
import { MedicosPage } from './features/medicos/MedicosPage';
import { ExpedientePage } from './features/expediente/ExpedientePage';
import { ClinicaPublicaPage } from './features/clinica-publica/ClinicaPublicaPage';
import { VitalixHomePage } from './features/home/VitalixHomePage';
import { RegistroClinicaPage } from './features/registro/RegistroClinicaPage';
import { MarcaClinicaPage } from './features/administracion/MarcaClinicaPage';
import { UsuariosPage } from './features/usuarios/UsuariosPage';
import { ProtectedRoute } from './components/navigation/ProtectedRoute';
import { useAuthStore } from './store/auth.store';

function App() {
  const refresh = useAuthStore((state) => state.refresh);

  // Refresco silencioso de arranque (ADR-011): recupera la sesión desde la cookie `httpOnly` sin
  // pedir credenciales. `refresh()` es single-flight, así que el doble efecto de StrictMode
  // produce una sola llamada al emisor. Si falla, la sesión queda anónima y ProtectedRoute
  // redirige al login: no hay reintento en bucle.
  useEffect(() => {
    void refresh();
  }, [refresh]);

  return (
    <Routes>
      {/* Landing pública de la plataforma: visible con o sin sesión (plan sección 2, cambio de alcance). */}
      <Route path="/" element={<VitalixHomePage />} />

      {/* Registro público de clínicas (onboarding). Solo habla con el mock: el backend real
          bloquea POST /organizaciones a propósito hasta que exista el flujo de Sprint 2. */}
      <Route path="/registro" element={<RegistroClinicaPage />} />

      {/* Directorio público de una clínica (sin login). Solo habla con el mock: ningún GET de
          organizaciones o médicos es público en el backend real todavía. */}
      <Route path="/clinica/:organizacionId" element={<ClinicaPublicaPage />} />

      {/* Rutas públicas de autenticación */}
      <Route element={<AuthLayout />}>
        <Route path="/login" element={<LoginForm />} />
      </Route>

      {/* Rutas protegidas de la estación clínica. ADR-013 más S5: agenda, pacientes, consultorios y
          médicos son de `ADMIN`, `MEDICO` y `RECEPCIONISTA`; recepción consulta para responder en
          el mostrador. `PACIENTE` no tiene pantalla todavía y ProtectedRoute lo devuelve al login
          con `reason=sin_acceso`. */}
      <Route element={<ProtectedRoute allowedRoles={['ADMIN', 'MEDICO', 'RECEPCIONISTA']} />}>
        <Route element={<MainLayout />}>
          <Route path="/agenda" element={<AgendaPage />} />
          <Route path="/pacientes" element={<PacientesPage />} />
          <Route path="/consultorios" element={<ConsultoriosPage />} />
          <Route path="/medicos" element={<MedicosPage />} />

          {/* Expediente: exclusivo de MEDICO. El backend (`SecurityConfig`) niega explícitamente a
              ADMIN y RECEPCIONISTA la lectura de notas de consulta (confidencialidad clínica,
              NOM-004), así que la pantalla no puede ofrecerle esta pestaña a ninguno de los dos:
              entrarían a ver un 403 en vez del contenido. */}
          <Route element={<ProtectedRoute allowedRoles={['MEDICO']} />}>
            <Route path="/expediente" element={<ExpedientePage />} />
          </Route>

          {/* Marca y usuarios: solo ADMIN. ProtectedRoute anidado porque el grupo exterior ya
              admite ADMIN, MEDICO y RECEPCIONISTA; aquí se acota más. Recepción no tiene celdas
              sobre las cuentas del personal ni sobre la organización. */}
          <Route element={<ProtectedRoute allowedRoles={['ADMIN']} />}>
            <Route path="/administracion/marca" element={<MarcaClinicaPage />} />
            <Route path="/administracion/usuarios" element={<UsuariosPage />} />
          </Route>

          {/* Próximos módulos: /cobros. Aterriza en pacientes, el único módulo clínico real hoy
              (agenda sigue en mock: H5 de la revisión técnica de nov-2026). */}
          <Route path="*" element={<Navigate to="/pacientes" replace />} />
        </Route>
      </Route>
    </Routes>
  );
}
export default App;
