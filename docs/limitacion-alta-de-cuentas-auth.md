# Limitación: el alta de cuentas contra el AuthService no está implementada

**Estado:** abierta (verificada el 9-dic-2026 sobre `develop` @ `9462a8f`).
**Afecta a:** H1 (`alta de cuentas e identidad`) del feedback, y con él a H14 en su
mitad de datos (`AUTH_PUBLIC_KEY`).
**Resuelve:** `com.intoglobe.clinicas.integracion.auth`

Este documento existe para que nadie confunda «el sistema no crea cuentas reales contra la
plataforma» con un defecto del backend o con un problema de configuración de su entorno. No hay
código que escribir todavía: **falta el contrato**, no la gana.

## 1. Qué falta

El backend necesita un dato que hoy no puede obtener: el **identificador de identidad** (`sub`) que
el AuthService de InToGlobe asigna a una cuenta nueva. Ese valor es el que se persiste en
`usuario.auth_user_id` y el que llega después en el token de la persona.

Para obtenerlo hace falta el contrato del alta de cuentas en Auth: **el `POST` que registra la
cuenta y devuelve su `sub`** (ruta, cabeceras, cuerpo, códigos de error y si el `sub` viene en la
respuesta del alta o solo en el primer token). Ese contrato **no está disponible**:

- `services/auth/docs/INTEGRACION.md`, que es donde el propio equipo lo ubica, no está en el
  repositorio ni lo entregó la plataforma.
- El descubrimiento de staging responde **404** en `/openapi.json`, `/api/v1/openapi.json` y
  `/docs`, así que tampoco se puede reconstruir desde aquí.
- Lo único documentado de Auth es el **login** (`POST {AUTH_SERVICE_URL}/auth/login`, JWT RS256) y
  que el backend **no** llama a Auth en cada petición: valida el JWT localmente con
  `AUTH_PUBLIC_KEY` y lee `tenant_id` y `system_id` de los claims
  (sección 4 de `INTEGRACION-STAGING-vitalix.md`). De ahí no se deduce cómo se crea una cuenta.

Inventar la ruta o el cuerpo sería peor que no tenerlo: una llamada inventada falla en el primer
intento real, en el peor momento (el registro de una clínica), y con un contrato inventado
documentado como si fuera cierto.

## 2. Qué hace hoy el sistema

El alta de cuentas pasa por un puerto explícito,
`com.intoglobe.clinicas.integracion.auth.RegistroDeCuentasDeIdentidad`, que devuelve el identificador
que se guarda en `usuario.auth_user_id`. Lo llaman las dos rutas de alta —`UsuarioService.crear` y
`UsuarioService.crearAdministrador`, esta última desde el registro público de clínicas—, así que no
hay ningún camino que invente la identidad por su cuenta. Los servicios **ya no** hacen
`UUID.randomUUID()`.

El modo se elige con `auth.integracion.modo` (variable de entorno `AUTH_INTEGRACION_MODO`):

| Modo | Qué hace | Cuándo se usa |
|---|---|---|
| `local` (por omisión) | `RegistroLocalDeCuentas`: genera un UUID v4 en el proceso y lo devuelve. No habla con nadie. | Desarrollo y toda la suite de pruebas. |
| `plataforma` | **Aborta el arranque** con un mensaje que nombra esta limitación y este documento. | Prohibido hoy: no hay contrato. |

Cualquier otro valor también aborta el arranque. Un valor mal escrito no puede caer en `local` por
descarte: eso enviaría cuentas reales a una identidad inventada.

**Lo que el modo `local` significa, dicho sin rodeos:** el `auth_user_id` no es el `sub` de ninguna
plataforma, es un sustituto local. Funciona en desarrollo porque el emisor de desarrollo
(`tools/dev-auth`) consulta **esta misma tabla** `usuario` y firma tokens para cualquier fila, sin
comprobar la identidad contra Auth. No funciona contra staging: allí la cuenta no existiría en Auth y
el login real no la reconocería.

**Lo que sí está resuelto** y no depende de este contrato:

- La validación local del token con `AUTH_PUBLIC_KEY`, que acepta la clave **en PEM o en Base64 DER
  (SPKI)** (H14).
- La resolución del claim `tenantId` como UUID o como slug (y un slug nunca tiene forma de UUID, H8).
- El alta de la organización y de su administrador en una sola transacción, con la cuenta apuntando
  a un identificador no nulo y estable.

## 3. Cómo se enciende el modo `plataforma` cuando llegue el contrato

1. **Escribir la implementación del puerto** en `com.intoglobe.clinicas.integracion.auth` (por
   ejemplo `RegistroEnPlataformaDeCuentas`) que haga el `POST` documentado y devuelva el `sub`. Tiene
   que ser *fail-closed*: si Auth no responde o responde algo distinto de lo esperado, el alta falla
   y la transacción de `OnboardingService.registrar` no escribe ni la organización ni la cuenta. No
   se guarda la cuenta con un identificador de relleno.
2. **Registrarla en `ConfiguracionDeAltaDeCuentas`** en la rama `MODO_PLATAFORMA`, sustituyendo el
   `throw` que hoy aborta el arranque. Ese `throw` es el recordatorio, no un hueco: si se quita sin
   implementación, el modo miente.
3. **Añadir la prueba del modo** en `ConfiguracionDeAltaDeCuentasTest` (la actual fija que hoy
   falla) y una prueba de la nueva implementación con un servidor de pruebas (`WireMock` ya se usa en
   el proyecto para los servicios externos), sin credenciales reales.
4. **Encender el modo** en el entorno correspondiente:
   `AUTH_INTEGRACION_MODO=plataforma`. No se versiona ningún valor de entorno real: solo
   `application-example.properties`.
5. **Nada más cambia** en `UsuarioService`, `OnboardingService` ni en los controladores: el puerto
   existe justo para que el cambio quede en una clase.

## 4. Cómo se verifica a mano contra staging

Mientras el contrato no exista, la verificación posible es la del **fallo honesto**:

1. Arrancar con `AUTH_INTEGRACION_MODO=plataforma`.
2. Comprobar que **el arranque falla** y que el mensaje dice `auth.integracion.modo=plataforma
   todavía no está disponible`, que falta el `POST` de alta de cuentas y que el documento es
   `docs/limitacion-alta-de-cuentas-auth.md`.
3. Arrancar sin la variable (o con `local`) y comprobar que la aplicación levanta y que el registro
   público de una clínica crea la organización y su administrador con un `auth_user_id` no nulo.

Con el contrato en la mano, la verificación de extremo a extremo contra staging será:

1. Encender `AUTH_INTEGRACION_MODO=plataforma` contra staging y arrancar.
2. Registrar una clínica de prueba con `POST /api/v1/onboarding/registro-clinica`.
3. Comprobar en la base de staging que `usuario.auth_user_id` de esa cuenta es **el `sub` que Auth
   devolvió** en el alta (no un UUID generado por el backend).
4. Iniciar sesión con esa cuenta en Auth (`POST {AUTH_SERVICE_URL}/auth/login`, el único endpoint
   documentado hoy) y comprobar que el token trae el mismo `sub` y un `tenant_id` que resuelve a la
   clínica recién creada.
5. Comprobar que el backend acepta ese token con la `AUTH_PUBLIC_KEY` de staging, **en PEM**, sin
   convertirlo a mano.

Las claves de staging y los residentes de prueba están en la documentación que entregó la plataforma
(`CREDENCIALES-clinicas-staging-residentes.md`, fuera del repositorio): no se copian aquí ni se
commitean.

## 5. Qué se descarta

- **Inventar el `POST` de alta.** Prohibido por la regla de la casa: un contrato inventado se
  documenta como si fuera real y se descubre en producción.
- **Llamar al login con una contraseña generada para «registrar» la cuenta.** El login no crea
  cuentas y el backend no maneja contraseñas (R8.2, ADR-008).
- **Guardar la cuenta con un identificador local y «arreglarlo después».** `auth_user_id` es
  `updatable = false` y cambiarlo partiría la auditoría de la persona en dos identidades.
- **Volver a rellenar el valor en el servicio.** Es la deuda que esta tarea cierra: el
  `UUID.randomUUID()` vive en el modo `local`, detrás del puerto, y en ningún otro sitio.
