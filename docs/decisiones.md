# Decisiones de Arquitectura

**ADR** = Architecture Decision Record (Registro de Decisión de Arquitectura).
Es una ficha corta que documenta: qué problema había, qué decidimos, qué consecuencias tiene.

Objetivo: que en algún tiempo nadie pregunte «¿por qué hicimos esto así?»

---

## ADR-001 · Repositorio nuevo desde cero

**Estado:** Aceptado (15-sep-2026)

**Contexto:** El repo mezclaba historial de 4 autores ajenos a la residencia
con módulos fuera (medinflow-ia, frontend legado, prototipos).

**Decisión:** Crear repo nuevo (galeno-dev) con solo backend Spring Boot + frontend Vite.
Historial limpio: solo commits de Martha y Eduardo desde el 15-sep-2026.

**Consecuencias:**
- (+) Evidencia clara del periodo
- (+) Control total de CI/CD y dependabot desde el día 1
- (-) Pierde historial (archivado como referencia)

---

## ADR-002 · Spring Boot 4.0.8 + Java 21

**Estado:** Aceptado (15-sep-2026)

**Contexto:** Spring Initializr ya no ofrece Boot 3.5.x (fin de soporte OSS).

**Decisión:** Boot 4.0.8 (estable, LTS) + Java 21 (LTS).

**Consecuencias:**
- (+) Alineado con Initializr
- (+) Soporte hasta ~2029

---

## ADR-003 · Naming de packages: com.intoglobe.clinicas

**Estado:** Aceptado (15-sep-2026)

**Contexto:** El legado usaba `com.clinica.mi_app` (guion bajo por restricción Java).

**Decisión:** `com.intoglobe.clinicas` (sin guiones bajos).

**Consecuencias:**
- (+) Convención Java estándar
- (+) Dominio semántico claro

---

## ADR-004 · Namespace del repositorio: galeno-dev

**Estado:** Aceptado (15-sep-2026)

**Contexto:** Crear org llamada `intoglobe` sin autorización escrita ocuparía
el namespace de la empresa empleadora.

**Decisión:** En GitHub personal. Nombre del proyecto: «galeno-dev».

**Consecuencias:**
- (+) No ocupa marca ajena sin permiso
- (+) Nombre corto, en español, memorable

---

## ADR-005 · Convención de rutas REST

**Estado:** Aceptado (15-sep-2026)

**Decisión:** 
* Prefijo `/api/v1/` obligatorio.
* Auth en `/api/v1/auth/*`.
* Dominios en plural.
* Recursos anidados con ID.
* Acciones con verbo final.

**Ejemplos:**
- `POST /api/v1/auth/login`
- `GET /api/v1/pacientes/{id}/citas`
- `POST /api/v1/citas/{id}/cancelar`

> **Aclaración (29-oct-2026) — quién sirve `/api/v1/auth/*`:** esa ruta pertenece al
> **AuthService**, no al backend. R8.2 fija que el backend solo valida tokens y nunca los emite, así
> que esta convención define la **forma** de la ruta de autenticación, no el servicio que la
> expone. Consecuencia para el frontend: el login, el refresco y el cierre de sesión usan
> `VITE_AUTH_URL` (el origen del emisor), separada de `VITE_API_URL`, y el navegador le habla
> directamente con credenciales. Si el AuthService real resulta ser backend-a-backend, se agrega un
> proxy en el backend y **solo cambia esa variable**.

**Consecuencias:**
- (+) Permite coexistencia con v2+ sin romper clientes
- (+) Convención REST estándar

---

## ADR-006 · Gestión de configuración

**Estado:** Aceptado (15-sep-2026)

**Decisión:** `application.properties` NO se commitea. Cada dev crea el suyo
copiando `application-example.properties`. 

Las variables reales se inyectan
vía Environment Variables de IntelliJ (o archivo `.env` local).

**Consecuencias:**
- (+) Cero riesgo de fuga accidental de credenciales
- (+) Cada dev ajusta a su entorno local
- (-) Setup inicial requiere copiar archivo (documentado en README)

---

## ADR-007 · .gitignore para node_modules

**Estado:** Aceptado (15-sep-2026)

**Contexto:** Inicialmente teníamos reglas específicas (`frontend/node_modules/`)
que no cubrían `node_modules/` en la raíz.

**Decisión:** `.gitignore` usa patrones genéricos sin prefijo de ruta:
`node_modules/`, `dist/`, `.env`.

**Consecuencias:**
- (+) Cubre cualquier nivel del árbol
- (+) Evita commitear `node_modules/` accidentalmente al firmar tokens con npx

---

## ADR-008 · Autenticación RS256: el backend solo valida tokens

**Estado:** Aceptado (29-oct-2026). Dos puntos quedan como **supuesto** pendientes de
validación externa: dónde viven las credenciales y quién es la autoridad del directorio de
identidad.

**Contexto:** Hasta ahora los endpoints estaban abiertos con `permitAll()`, como excepción
temporal autorizada para revisar Swagger en local. Esa apertura no aporta aislamiento entre
tenants y no puede llegar a producción. La dirección ya estaba fijada: RS256, y el backend
nunca genera tokens ni almacena contraseñas.

**Decisión:**
- El backend **solo verifica** tokens RS256 con la clave pública. No emite tokens, no firma y
  no hashea contraseñas: en el código no existe ni debe existir un `PasswordEncoder`.
- La verificación usa **jjwt 0.13.0**, que ya estaba en el `pom.xml`. No se agregó ninguna
  dependencia; se descartó `spring-boot-starter-oauth2-resource-server` por eso.
- El emisor de tokens es un servicio externo. En desarrollo se usa un emisor mínimo propio,
  **fuera del backend**, escuchando en `AUTH_SERVICE_URL`; así el backend sigue sin emitir
  tokens incluso en desarrollo.
- **Supuesto:** las credenciales viven en el emisor y la tabla `usuario` es el **directorio de
  identidad** (rol, organización y médico al que pertenece cada usuario), que el emisor lee en
  solo lectura. Motivo: el rol y el tenant son hechos de autorización; duplicarlos en dos
  lugares produce el fallo silencioso de que un médico trasladado de clínica siga con un token
  válido para la clínica anterior.
- **Compuerta de apertura (R-SEG-11).** `scripts/verificar-seguridad.sh` corre en CI y recorre
  `backend/src/main/java`; no confía en que nadie recuerde revisar la cadena de filtros. Falla si
  aparece `anyRequest().permitAll()` (**Regla A**) o un `permitAll()` cuya línea no declare un
  motivo con nombre propio (**Regla B**). Abrir una ruta nueva no es un descuido posible: es un
  cambio en la lista de motivos, con una línea revisada por una persona.
- **Los motivos se comparan por nombre completo de constante, no por subcadena.** La lista es
  `DispatcherType.ERROR`, `RUTA_ERROR`, `RUTAS_PUBLICAS` y `RUTAS_PUBLICAS_DE_ONBOARDING`. La
  comparación exacta no es un detalle de estilo: los nombres se contienen unos a otros
  —`RUTAS_PUBLICAS_DE_ONBOARDING` contiene `RUTAS_PUBLICAS`— así que una búsqueda por subcadena
  aceptaría la constante del onboarding **y también** cualquier invento con ese prefijo
  (`RUTAS_PUBLICAS_DE_MAS`, `MI_RUTA_ERROR`) sin que nadie hubiera decidido nada. El fallo sería
  peor que el rechazo: quedaría una ruta pública abierta cuya autorización depende de un nombre
  compartido. `scripts/verificar-seguridad.test.sh` fija los dos lados: el nombre exacto pasa y
  los nombres que solo contienen un motivo fallan.
- **Dos constantes públicas, y por qué.** `RUTAS_PUBLICAS` agrupa la documentación de la API y se
  aplica con un matcher único, sin verbo. El onboarding necesita **verbo exacto** —`POST
  /api/v1/onboarding/registro-clinica` para el alta y `GET /api/v1/onboarding/planes` para el
  catálogo—, así que tiene su propia constante `RUTAS_PUBLICAS_DE_ONBOARDING` y dos celdas
  separadas que la usan elemento por elemento. Sumar esas rutas a `RUTAS_PUBLICAS` las habría
  abierto con el matcher sin verbo: un `GET` sobre la ruta de alta o un `POST` sobre el catálogo
  quedarían públicos sin declararlo. La constante nueva tiene nombre propio porque el motivo que
  la compuerta acepta es un nombre, no una herencia de otra constante.

**Consecuencias:**
- (+) Un token válido no puede falsificarse sin la clave privada del emisor.
- (+) El backend no guarda secretos de usuario, así que una filtración de su base no expone
  contraseñas de nadie.
- (-) La columna `usuario.password_hash` queda **sin escritor**. Es deuda declarada: cualquier
  alta de usuario futura necesita decidir qué se guarda ahí.
- (+) Cada ruta pública tiene un motivo con nombre propio en el código, y la compuerta lo exige:
  no hay `permitAll()` que pase por parecerse a otro.
- (-) La lista de motivos se mantiene a mano en dos lugares —`SecurityConfig` y la compuerta—; una
  ruta pública nueva exige tocar los dos, y ese es justamente el punto de revisión.
- (-) El backend no puede autenticar por sí mismo: si el emisor no está disponible, no hay login.
- (-) Si la validación externa responde que las credenciales viven en nuestra base, este ADR se
  revisa y el backend sí necesitará hashear.

---

## ADR-009 · Clave pública: formato, custodia y arranque fail-fast

**Estado:** Aceptado (29-oct-2026)

**Contexto:** La propiedad `auth.public.key` existía declarada pero ningún código la leía. Una
clave mal configurada debía impedir el arranque, no producir un servicio que acepta o rechaza
todo en silencio.

**Decisión:**
- `AUTH_PUBLIC_KEY` transporta **la clave como texto**, no una ruta. Se aceptan las dos formas que
  circulan en el proyecto: **PEM** (`-----BEGIN PUBLIC KEY-----`, con saltos de línea reales o con
  `\n` escapados), que es como la entrega la plataforma, y **Base64 del DER `SubjectPublicKeyInfo`
  (SPKI)** en una sola línea, que es la forma de las guías anteriores. No se acepta PKCS#1, ni
  OpenSSH, ni un certificado, ni una clave privada.
- El largo del texto lo fija el **módulo de la clave**, no el formato: una RSA 2048 produce 392
  caracteres en Base64 y la de staging, de 4096, alrededor de 810 (unos 14 renglones en PEM). No
  hay un tamaño que cumplir a mano.
- Se decodifica con `X509EncodedKeySpec` y se mantiene en memoria: no hay lectura de archivos ni
  llamada de red por petición.
- El arranque **falla** con un mensaje que nombra `auth.public.key` y `AUTH_PUBLIC_KEY` si la
  clave falta, está vacía, no se puede decodificar en ninguna de las dos formas o no es una clave
  RSA. La comprobación corre en **todos** los perfiles, incluido `test`.
- La clave privada nunca entra al repositorio, al historial ni a un log. Vive en el Vault del
  IDE del desarrollador y en la custodia del emisor. Cada desarrollador tiene su propio par; los
  entornos compartidos usan un par propio y las pruebas generan el par **en memoria**.
- La configuración del perfil `test` vive en `src/test/resources`, no en `src/main/resources`, para
  que no viaje dentro del artefacto de producción.

**Consecuencias:**
- (+) Un despliegue sin clave no arranca: el fallo es inmediato y con causa legible.
- (+) La clave pública no es un secreto, así que puede viajar en configuración.
- (-) Rotar la clave exige cambiar la variable de entorno y reiniciar; no hay recarga en caliente.
- (-) Una variable de entorno exportada en la shell tiene precedencia sobre la configuración del
  perfil y puede romper pruebas que no tienen relación con el cambio en curso.

> **Corrección (11-dic-2026):** la redacción original exigía Base64 del DER en una línea y
> rechazaba PEM. La plataforma entrega la clave **en PEM** y no publica JWKS (respuesta del
> 3-nov-2026), así que exigir una conversión a mano ponía el fallo en el peor sitio: el arranque de
> quien intentaba usar la clave tal como la recibió. `AuthPublicKey` acepta las dos formas y sigue
> fallando cerrado con cualquier otra; el tamaño tampoco es una regla, es consecuencia del módulo.

---

## ADR-010 · Contrato de claims del token

**Estado:** Aceptado (29-oct-2026). Los nombres definitivos dependen de la validación externa
pendiente.

**Contexto:** El frontend ya leía claims del token para decidir rutas y mostrar la organización,
y el backend necesitaba tomarlos de ahí en lugar de confiar en la URL.

**Decisión:** El token lleva exactamente estos claims:

| Claim | Obligatorio | Tipo | Significado |
|---|---|---|---|
| `sub` | Sí | UUID | Identificador del usuario |
| `role` | Sí | texto | `ADMIN`, `MEDICO` o `PACIENTE`; cualquier otro valor se rechaza |
| `tenantId` | Sí | UUID | Organización dueña de la sesión |
| `email` | No | texto | Correo del usuario |
| `medicoId` | No | UUID | Médico asociado, cuando el rol lo tiene |
| `exp` | Sí | numérico | Vencimiento; sin él el token se rechaza |
| `iat` | No | numérico | Emisión |
| `iss` | Configurable | texto | Emisor; se valida si `auth.issuer` está configurado |
| `aud` | Configurable | texto | Audiencia; se valida si `auth.audience` está configurado |

Un token con un claim obligatorio ausente, con un rol fuera de la lista o con un identificador
que no sea UUID se rechaza con `401` y el contrato de error habitual.

**Consecuencias:**
- (+) El backend deja de confiar en el `organizacionId` de la URL como fuente de verdad.
- (+) Los nombres coinciden con los que el cliente ya leía, así que no hubo que cambiar el
  frontend para esto.
- (-) `iss` y `aud` vacíos en desarrollo **desactivan** esas dos validaciones. Es aceptable en
  local, pero antes de producción deben estar configurados.
- (-) Si el servicio real emite otros nombres de claim, hay que cambiar el filtro y este ADR.

---

## ADR-011 · Sesión del cliente: token en memoria y refresh en cookie httpOnly

**Estado:** Aceptado (29-oct-2026)

**Contexto:** El frontend guardaba el token en `localStorage`, legible por cualquier XSS, junto con
el objeto de usuario. En una aplicación clínica eso equivale a una sesión exfiltrable.

**Decisión:**
- El token de acceso vive **solo en memoria**. No se escribe nada de sesión en `localStorage`.
- El refresco viaja en una cookie `httpOnly` con `SameSite=Strict`.
- El cliente HTTP se configura con credenciales y reintenta **una sola vez** ante `401`,
  refrescando antes de repetir la petición original, sin disparar refrescos en paralelo.
- El backend habilita CORS con credenciales y origen explícito, nunca comodín.
- El endpoint de refresco se protege con `SameSite=Strict` más validación del encabezado `Origin`.

**Consecuencias:**
- (+) Un XSS ya no puede leer un token del disco.
- (+) Recargar la página recupera la sesión sin pedir credenciales de nuevo.
- (-) El alcance crece: sin CORS con credenciales y sin estrategia anti-CSRF para el refresco, el
  diseño no funciona. El backend hoy no tiene CORS configurado.
- (-) Aparece una dependencia nueva del emisor: debe implementar el refresco y el cierre de sesión.

---

## ADR-012 · Vigencia del token y ausencia de revocación

**Estado:** Aceptado y **validado por la plataforma** (respuesta del 3-nov-2026, pregunta 1.8).
Sustituye al supuesto del 29-oct-2026 que fijaba 30 minutos.

**Contexto:** El frontend ya cierra la sesión por inactividad a los 30 minutos, pero el emisor de
pruebas firmaba tokens de 8 horas: el cierre era cosmético. Además, revocar tokens exige estado
en el servidor, lo que rompe el diseño sin sesión.

**Decisión:**
- Token de acceso de **60 minutos**, emitido por el AuthService de InToGlobe. La vigencia la fija el
  emisor: este backend no la elige, la valida (`exp`, ADR-010).
- Refresco de vida **máxima 30 días** (ventana de renovación de la plataforma).
- **Sin bloqueo por intentos fallidos de contraseña** en la plataforma: el fallo se registra como
  evento de negocio (`auth.login_failed`, respuesta 1.6). El bloqueo existe solo para el segundo
  factor (5 códigos erróneos, 15 minutos). No se implementa bloqueo propio.
- **Sin cierre por inactividad del lado del servidor.** Lo aplica el frontend a los 30 minutos,
  como política de cliente **más estricta** que la vigencia del token; un token ya emitido sigue
  siendo válido hasta su `exp` aunque el cliente haya cerrado la sesión.
- **Sin revocación en el servidor.** Cerrar sesión borra la cookie de refresco y limpia la memoria
  del cliente, pero no invalida un token de acceso ya emitido.

**Consecuencias:**
- (+) El cierre por inactividad deja de ser decorativo, y la vigencia real deja de ser un supuesto.
- (+) El backend sigue sin estado, que es lo que permite escalarlo sin replicar sesiones.
- (+) No hace falta tabla de bloqueo ni contador de intentos: la deuda de intentos fallidos es de
  la plataforma y ya viaja como evento de auditoría.
- (-) **Un token robado sigue siendo válido hasta 60 minutos** y no hay forma de matarlo antes.
  Es la deuda que se acepta a cambio de no mantener una tabla de revocación.
- (-) **Desvío deliberado, no supuesto vencido:** el frontend cierra a los 30 minutos y el token vive
  60. Se mantiene así porque el requisito de producto es la ventana de inactividad, no la del
  token; la diferencia no se «arregla» alargando el cierre del cliente.
- (-) Si se exigiera revocación inmediata, haría falta una tabla de sesiones y una migración de
  esquema.

---

## ADR-013 · Autorización: matriz por rol y aislamiento por tenant

**Estado:** Aceptado (29-oct-2026). Ampliado el 11-dic-2026: la matriz vigente incluye
`RECEPCIONISTA` y las operaciones añadidas desde entonces.

**Contexto:** Cualquier petición podía leer y mutar recursos de cualquier organización, porque el
tenant se tomaba de la URL. Leer o modificar por identificador no comprobaba pertenencia: era
posible acceder a datos de otra clínica con solo conocer un UUID.

**Decisión:**
- El `tenantId` del token es la autoridad. El `{organizacionId}` de la ruta solo se acepta si
  coincide con el claim, **sin excepción de rol**.
- **`403`** cuando el path no coincide con el claim; **`404`** cuando se pide por identificador un
  recurso de otra organización, para no revelar que existe.

> **Corrección (29-oct-2026, antes del merge):** la redacción original de este ADR decía «salvo
> para `ADMIN`». Eso contradecía la matriz de abajo, que limita a `ADMIN` a *su* organización, y
> contradecía el criterio de salida de la feature: un token de la organización A no puede leer ni
> mutar recursos de B, con ningún rol. No existe un rol de plataforma que justifique la excepción;
> la única operación sin tenant en la ruta es el alta de organización, tratada aparte.
- Matriz aplicada a las treinta y siete operaciones de la API. `SecurityConfig` la aplica celda por
  celda y `AislamientoYMatrizRbacTest` la ejerce en las dos direcciones, permitida y denegada:

| Operación | ADMIN | MEDICO | PACIENTE | RECEPCIONISTA |
|---|---|---|---|---|
| `POST /organizaciones` | 403 | 403 | 403 | 403 |
| `GET /organizaciones` | solo la suya | 403 | 403 | 403 |
| `GET /organizaciones/{id}` | propio tenant | propio tenant | 403 | propio tenant |
| `PUT|DELETE /organizaciones/{id}` | propio tenant | 403 | 403 | 403 |
| `POST /organizaciones/{orgId}/consultorios` | propio tenant | 403 | 403 | 403 |
| `GET /organizaciones/{orgId}/consultorios` | propio tenant | propio tenant | 403 | propio tenant |
| `GET /consultorios/{id}` | propio tenant | propio tenant | 403 | propio tenant |
| `PUT|DELETE /consultorios/{id}` | propio tenant | 403 | 403 | 403 |
| `POST /consultorios/{id}/activar` | propio tenant | 403 | 403 | 403 |
| `POST /organizaciones/{orgId}/medicos` | propio tenant | 403 | 403 | 403 |
| `GET /organizaciones/{orgId}/medicos` | propio tenant | propio tenant | 403 | propio tenant |
| `GET /medicos/{id}` | propio tenant | propio tenant | 403 | propio tenant |
| `PUT|DELETE /medicos/{id}` | propio tenant | 403 | 403 | 403 |
| `POST /medicos/{id}/activar` | propio tenant | 403 | 403 | 403 |
| `POST /medicos/{id}/horarios` | propio tenant | su propia agenda | 403 | 403 |
| `GET /medicos/{id}/horarios` | propio tenant | su propia agenda | 403 | propio tenant |
| `GET|PUT|DELETE /horarios/{id}` | propio tenant | su propia agenda | 403 | `GET` sí; `PUT|DELETE` 403 |
| `GET /medicos/{id}/consultorios` | propio tenant | solo los propios | 403 | propio tenant |
| `POST /medicos/{id}/consultorios` | propio tenant | 403 | 403 | 403 |
| `DELETE /medicos/{id}/consultorios/{consultorioId}` | propio tenant | 403 | 403 | 403 |
| `POST /organizaciones/{orgId}/pacientes` | propio tenant | 403 | 403 | propio tenant |
| `GET /organizaciones/{orgId}/pacientes` | propio tenant | propio tenant | 403 | propio tenant |
| `GET /pacientes/{id}` | propio tenant | propio tenant | 403 | propio tenant |
| `PUT|DELETE /pacientes/{id}` | propio tenant | 403 | 403 | propio tenant |
| `POST /pacientes/{id}/activar` | propio tenant | 403 | 403 | propio tenant |
| `POST /organizaciones/{orgId}/usuarios` | propio tenant | 403 | 403 | 403 |
| `GET /organizaciones/{orgId}/usuarios` | propio tenant | 403 | 403 | 403 |
| `GET /usuarios/{id}` | propio tenant | 403 | 403 | 403 |
| `PUT /usuarios/{id}` | propio tenant | 403 | 403 | 403 |
| `DELETE /usuarios/{id}` | propio tenant | 403 | 403 | 403 |
| `POST /usuarios/{id}/activar` | propio tenant | 403 | 403 | 403 |

> **Ampliación (11-dic-2026).** La tabla anterior tenía una fila por familia y tres roles, y decía que
> `PACIENTE` no tenía contrato de pacientes. Dejó de describir el código: se reemplaza por la matriz
> vigente, con `RECEPCIONISTA` y las celdas de horarios y de consultorios asignados. `PACIENTE` sigue
> sin ninguna celda porque hoy no se emiten tokens con ese rol, no porque falte el contrato.

- `PACIENTE` recibe `403` en las treinta y siete operaciones: el rol existe en el schema y se conserva
  para una implementación futura, pero no hay cuentas de paciente. Cuando se emitan necesitará sus
  celdas, incluida la de sus propios datos.
- La autogestión del médico (editar sus propios datos) **no** se resuelve dentro de la
  actualización de médicos: requiere un endpoint propio con su propio contrato, para no ramificar
  autorización campo por campo en un reemplazo completo.

**Consecuencias:**
- (+) Un usuario de una organización no puede leer ni mutar datos de otra.
- (+) El `404` por identificador no confirma la existencia de recursos ajenos.
- (-) **El alta de organizaciones queda bloqueada (`403` para todos)** en `POST /organizaciones`.
  Se decidió el 29-oct-2026 al comprobar que, con el aislamiento por tenant aplicado, una organización
  recién creada queda inalcanzable para todos los roles: el creador recibe `201` y un `Location` que
  después da `403` en lectura, en alta de hijos y en baja, con la fila activa para siempre. En
  desarrollo la clínica se siembra por SQL. La celda sigue cerrada a propósito desde que el alta
  entra por `POST /api/v1/onboarding/registro-clinica`, que crea la organización y su primer
  administrador en una transacción (`OnboardingController`, fijado por `OnboardingRutasPublicasTest`;
  su límite de tasa, en ADR-018).
- (-) La distinción `403`/`404` obliga a que el manejador de errores conozca las excepciones de
  autorización; si no, el `403` sale con el formato por defecto del framework y rompe el contrato
  de error único.

---

## ADR-014 · Auditoría: eventos de seguridad y accesos clínicos

**Estado:** Aceptado (29-oct-2026). Ampliado el 11-dic-2026: el disparador de la auditoría clínica
se cumplió y queda implementada; el envío a la plataforma sigue pendiente por contrato.

**Contexto:** El servicio de auditoría está configurado pero ningún módulo lo consume. Al mismo
tiempo, la aplicación imprime en el log una contraseña generada por el framework en cada arranque,
lo que contradice el requisito de no registrar credenciales. Esta decisión difirió la auditoría de
accesos a datos clínicos hasta que existiera el primer endpoint con información de paciente. Ese
disparador se cumplió: `PacienteController` devuelve hoy CURP, domicilio, teléfono y datos del
responsable, es decir, el expediente administrativo de una persona. La plataforma, además, define
la auditoría como eventos de negocio con atribución —quién hizo qué, sobre qué— y no como copia
del dato.

**Decisión:**
- Se registran **eventos de seguridad sin datos personales ni clínicos**: intentos rechazados con
  actor, ruta y resultado; nunca el token, ni claims sensibles, ni contenido de un paciente.
- Se auditan los **accesos concedidos a datos de paciente**: alta, consulta por id, edición, baja
  y reactivación emiten un evento con **usuario, tenant, acción, recurso y momento**. El listado se
  audita como consulta masiva y registra **cuántos** registros se devolvieron, nunca cuáles. La
  reactivación se incluye porque devuelve un expediente a circulación: el par baja/reactivación con
  un solo lado auditado dejaría el hueco en la operación que vuelve a exponer el dato.
- Solo se audita la operación que tuvo éxito. Un rechazo —403 por organización del path ajena, 404
  por paciente de otra organización, 409 por CURP duplicada— **no** emite evento de acceso
  concedido: registrar un acceso que no ocurrió falsearía la única pregunta que la auditoría
  responde.
- El evento es un registro con **campos cerrados** (actor, acción, recurso, id o conteo, instante) y
  sin ningún campo de texto libre: no existe un hueco por el que se cuele el contenido clínico. La
  acción y el recurso son catálogos, no cadenas que cada quien escribe.
- El destino se elige por propiedad. Por omisión, una línea estructurada por evento en el logger
  dedicado `com.intoglobe.clinicas.auditoria`. El modo `plataforma` **aborta el arranque** mientras
  falte el contrato HTTP del servicio de auditoría (`services/audit/docs/INTEGRACION.md`): un
  arranque silencioso haría creer que los accesos ya se envían a la plataforma.
- El registro es **fire-and-forget**: si el registrador falla, la operación clínica responde igual
  y queda un aviso en el log. Auditar no puede convertirse en un punto de fallo de la consulta.
- Se elimina la contraseña generada por el framework del arranque, excluyendo la
  autoconfiguración que la produce.

**Consecuencias:**
- (+) Un `401` o `403` deja rastro útil para investigar sin filtrar datos sensibles.
- (+) El log deja de contener credenciales.
- (+) Todo acceso a un paciente queda atribuido a un usuario y a un tenant, con la hora y sin
  exponer el dato: es la trazabilidad que una norma de expediente pide y que antes no existía.
- (+) El costo de auditar no altera la latencia ni la disponibilidad de la consulta clínica, y el
  día que exista el adaptador de plataforma no cambian los servicios ni sus pruebas.
- (-) El **envío a la plataforma queda pendiente por contrato, no por decisión**: falta el
  documento con endpoint, cabeceras y cuerpo. Mientras tanto los eventos viven en el log local, que
  no está firmado, no se replica y depende de que alguien lo recoja; apagar ese logger apaga la
  auditoría del entorno.
- (-) El evento se emite dentro de la transacción, después de que la operación devuelve, y no espera
  al `commit`: una transacción que falle después de registrar deja un evento de un acceso que no se
  confirmó. Se prefiere ese falso positivo a bloquear la respuesta esperando al auditor.
- (-) La reactivación **sí** emite evento, con la misma atribución que la baja
  (`REACTIVACION_DE_PACIENTE`): devuelve el expediente a circulación, así que el par
  baja/reactivación queda completo en la bitácora en lugar de tener el segundo lado en blanco.
  La contrapartida es la de toda la decisión: mientras falte el contrato de la plataforma, ese
  evento vive solo en el log local, con la misma fragilidad que los demás.

---

## ADR-015 · Verificación automatizada del frontend

**Estado:** Aceptado (29-oct-2026)

**Contexto:** El frontend no tenía ninguna herramienta de prueba: ni Vitest, ni Jest, ni Testing
Library. Sin eso, el manejo de sesión, expiración y rutas protegidas solo podía verificarse a mano.

**Decisión:** Incorporar **Vitest + Testing Library** y tratar como comportamiento sujeto a prueba
todo lo que no necesita navegador: interceptor de `401`, chequeo de vencimiento, limpieza de
sesión y decisión de rutas por rol.

**Consecuencias:**
- (+) Las reglas de sesión dejan de depender de una inspección manual.
- (+) Las dependencias nuevas son de desarrollo y no viajan al artefacto.
- (-) La prueba funcional en navegador sigue siendo necesaria para el flujo real: tests verdes no
  demuestran que la interfaz funcione.

---

## ADR-016 · Supuestos pendientes de validación externa

**Estado:** Parcialmente resuelto. Las respuestas de la plataforma llegaron el 3-nov-2026 y
sustituyen los supuestos de la tabla; queda abierto un solo punto (alcance de la auditoría de
datos clínicos, que resuelve ADR-014).

**Contexto:** Hay decisiones de producto que corresponden al Product Owner y que fueron
consultadas por escrito. Al no haber respuesta y con el cronograma atrasado, se adoptó un criterio
propio para no bloquear el trabajo. Un supuesto no es una decisión: tiene fecha, dueño y una
pregunta que lo puede revocar.

**Decisión:** Continuar con los supuestos de ADR-008 y ADR-012, dejando este registro como único
lugar donde se declaran, y respetar dos reglas:
- Todo supuesto se implementa **declarado como supuesto**, nunca presentado como decisión cerrada.
- El diseño queda preparado para cambiar de fuente **sin reescribirse**. Concretamente, la
  validación se construye detrás de un componente que hoy lee la clave pública configurada: si el
  emisor real publica un endpoint de claves (JWKS), se cambia ese componente y no la validación ni
  el mapeo de claims.

**Resuelto el 3-nov-2026 (deja de ser supuesto):**

| Pregunta | Qué define | Respuesta de la plataforma |
|---|---|---|
| Dónde viven las credenciales | Si el backend hashea o no | Viven en el emisor. Este backend nunca ve ni guarda contraseñas. |
| Qué se hace con `password_hash` | Esquema y alta de usuarios | Se **retira** en una migración nueva; en su lugar se guarda el identificador del usuario en Auth. |
| Qué claims emite el servicio real | Contrato del token | Los de ADR-010 (validados localmente, sin llamada por request). |
| Cómo se entrega la clave pública | Clave fija o JWKS | **Clave fija en PEM**, entregada por canal privado. No hay endpoint JWKS. |
| Duración y refresco del token | Vigencia de sesión | `accessToken` **60 minutos**; `refreshToken` **30 días** (ADR-012). |
| Cierre por inactividad | Requisito normativo | La plataforma no lo implementa: lo aplica el frontend (ADR-012). |
| Bloqueo por intentos fallidos | Política de la cuenta | No existe para contraseña; el fallo se audita. El segundo factor sí bloquea (ADR-012). |

**Abierto todavía:**

| Pregunta | Qué define | Estado |
|---|---|---|
| Alcance de la auditoría de datos clínicos | Trazabilidad clínica | Ya hay endpoints con datos de paciente: el disparador de ADR-014 se cumplió y se resuelve allí. |

**Consecuencias:**
- (+) El trabajo avanza sin bloquearse y sin esconder la deuda.
- (+) Las seis respuestas recibidas se aplicaron a ADR-012, al esquema (retiro de `password_hash`) y
  a la validación de la clave pública, en lugar de quedar como supuesto perpetuo.
- (-) La documentación debe revisarse cuando lleguen las respuestas: un supuesto vencido es peor
  que un supuesto declarado. Este ADR se actualizó el 11-dic-2026 para no ser el ejemplo de su
  propia advertencia.

---

## ADR-017 · API keys de tenant cifradas: AES-GCM, versión en el dato y llave fuera de la base

**Estado:** Aceptado (11-dic-2026)

**Contexto:** `configuracion_tenant` guarda cuatro credenciales de integración por organización
(`notif_api_key`, `storage_api_key`, `payment_api_key`, `audit_api_key`) como `TEXT` en claro. La
regla de la casa es explícita: **nunca** almacenar una API key en claro (las reglas de la plataforma). Hoy ningún código escribe esas columnas —los getters existen
para el sprint que las consuma y
no hay setters ni endpoint—, así que este es el momento de cerrar el hueco: antes de que exista el
primer dato real y de que haya algo que migrar.

**Decisión:**
- **AES-GCM de 256 bits**, con IV aleatorio de 12 bytes por operación y tag de 128 bits. GCM
autentica además de cifrar, así que un byte alterado del texto cifrado o del tag falla en vez de
devolver basura. No se usa ECB, ni un IV fijo, ni una llave derivada del propio dato.
- **La versión va en el dato.** Lo que se guarda es autodescriptivo:
`v1:<base64 de iv||texto cifrado||tag>`. Al descifrar, la versión se lee del valor, y una versión
desconocida, un valor sin prefijo, un base64 corrupto o un cuerpo más corto que iv + tag + un byte
**fallan cerrado** con un mensaje que nombra el problema. La versión se autentica además como dato
adicional (AAD), de modo que renombrar un `v1:` a `v2:` tampoco cuela.
- **La llave maestra no vive en la base.** Llega en base64 de 32 bytes por la propiedad
`galeno.cifrado.llave-maestra` (variable de entorno `GALENO_CIFRADO_LLAVE_MAESTRA`) y se genera con
`openssl rand -base64 32`. Es un secreto de despliegue: no se commitea ni se registra en un log. Se
usa `javax.crypto` de la JDK, sin dependencias nuevas.
- **Arranque fail-closed.** Si la llave falta, está vacía o no mide 32 bytes, el contexto no levanta,
con un mensaje que nombra la propiedad, la variable de entorno, el comando de generación y este ADR.
La comprobación corre en todos los perfiles —el antecedente de la clave pública del AuthService
(ADR-009) enseñó que acotarla a un perfil es un bypass real— y el perfil `test` recibe una llave de
prueba desde `src/test/resources`, que no viaja en el artefacto.
- **Persistencia transparente: un converter reutilizable.** `ConfiguracionTenant` aplica `@Convert`
con `ApiKeyCifradaConverter` sobre las cuatro columnas. Se elige un converter reutilizable y no
cuatro converters ni cifrado a mano en la entidad: las cuatro columnas tienen el mismo tipo y la
misma regla, y con `@Convert` el cifrado es una propiedad del mapeo, no una regla que cada escritura
futura tenga que recordar. El campo en memoria y el getter llevan siempre el valor en claro; la base,
siempre el cifrado. Nulo y vacío pasan tal cual: la tabla admite filas sin keys y no hay nada que
cifrar en una cadena vacía.
- **El esquema no cambia.** Las columnas siguen siendo `TEXT`: el cifrado añade unos 31 caracteres
de prefijo y formato y un 33 % de crecimiento en base64, y una API key mide decenas de caracteres.
La migración `V11` solo declara el contrato con `COMMENT ON COLUMN`, y no migra datos porque no hay
ninguno: ningún código escribió esas columnas. Re-cifrar, además, exige la llave maestra, que no está
en la base; un `UPDATE` no podría hacerlo.

**Consecuencias:**
- (+) Un tenant no puede guardar una API key en claro aunque el servicio que la escriba se olvide: el
cifrado está en el mapeo.
- (+) El arranque falla con causa legible, en vez de fallar en el primer guardado o, peor, en la
primera lectura de un dato que ya no se puede descifrar.
- (+) La rotación es posible sin reescribir la tabla a ciegas: cada fila dice con qué versión se
cifró. El procedimiento es registrar la versión nueva con su llave en el registro de versiones,
desplegar, re-cifrar los datos a la versión nueva —leyendo con la vieja y escribiendo con la
nueva— y retirar la llave vieja. Mientras no exista un endpoint o una tarea que administre estas
keys, el paso de re-cifrado no tiene por dónde ejecutarse; el dato sigue en `v1` y se lee igual.
- (+) Un dato alterado o una llave equivocada no producen basura: producen una excepción con mensaje.
- (-) **Una llave maestra comprometida expone todas las API keys de todos los tenants**, y también
permite cifrar datos nuevos con ella. La rotación no recupera la confidencialidad de lo ya
exfiltrado: exige rotar además las keys de cada proveedor. Este diseño protege el respaldo, el
volcado y el acceso de solo lectura a la base; no protege contra quien controla el proceso y su
entorno.
- (-) Una fila con el valor en claro —escrita por una versión anterior o por SQL a mano— no se lee:
falla cerrado con el mensaje de «no empieza con el prefijo de versión». Es deliberado (leerla como si
fuera válida es lo que no se puede permitir), pero implica que una carga manual de keys tiene que
pasar por la aplicación.
- (-) Rotar la llave exige desplegar configuración nueva y, cuando exista la herramienta, re-cifrar
los datos; no hay recarga en caliente.
- (-) Las pruebas que persisten `ConfiguracionTenant` necesitan la llave maestra: el perfil `test` la
aporta por configuración, y las rebanadas de JPA que corren sin la configuración de la aplicación la
leen del propio proceso (misma variable, misma validación, sin camino que cifre sin llave).
- (-) **Deuda conocida del registro de proceso.** Hibernate instancia los converters fuera del
contenedor, así que el cifrado se obtiene de un registro estático que el arranque publica; una
rebanada de JPA no lo carga y tiene que sembrar la llave por sí misma, y dos contextos con llaves
distintas en la misma JVM se pisan. La salida limpia es dejar que Hibernate construya el converter
como bean (contenedor de beans de Spring) e inyectarle el cifrado, con lo que el registro desaparece;
no se hizo en el mismo cambio por tamaño, y queda anotado aquí.

---

## ADR-018 · Registro público: tres dimensiones de límite, coincidencia sobre la ruta decodificada y techo del servicio

**Estado:** Aceptado (11-dic-2026)

**Contexto:** `POST /api/v1/onboarding/registro-clinica` es la única escritura anónima de la API —no
pide token porque quien se registra todavía no tiene cuenta— y hace tres cosas a la vez: crea una
organización activa, crea su primer administrador y consume un slug. No tenía límite de tasa, captcha
ni verificación de correo. Un script podía llenar la base de clínicas falsas y agotar los nombres
disponibles en una tarde, y el coste de cada intento era una escritura de dos filas. La casa ya exige
que el rechazo salga con el contrato único de error (`ErrorResponse`, ADR-013) y que las decisiones de
seguridad se resuelvan por omisión del lado seguro (R-SEG-09).

**Decisión:**

- **Tres dimensiones, porque frenan ataques distintos.** Una ventana corta de un minuto (5 altas por IP
  por omisión) frena el pico: cien altas en un segundo. Una cuota de 24 horas (20 por IP por omisión)
  frena la suma de una IP: el mismo script espaciado para no hacer ruido, que la ventana corta no ve. Y
  una **cuota global de altas por día** (100 por omisión) pone el techo del servicio sin importar
  cuántas IP participen. Las dos primeras no bastan: quien reparte sus intentos entre muchas IP —o
  falsea la cabecera reenviada el día que alguien confíe en ella sin proxy— da de alta sin límite por
  IP, porque ninguna IP llega a su cupo. La tercera es la única que no se esquiva así, y mientras no
  exista verificación de correo **es el único tope honesto del número de clínicas que pueden nacer en
  un día**. Cuenta altas admitidas por el limitador, no filas verificadas: no hay verificación que
  contar, y llamarlas «organizaciones verificadas» sería mentir sobre lo que el sistema comprueba.
- **Ventana deslizante y no cubeta fija.** Cada IP guarda los instantes de sus intentos admitidos, y la
  cuenta son siempre los últimos sesenta segundos (o las últimas veinticuatro horas para la cuota). Una
  cubeta fija que se reinicia en seco tiene un borde explotable: cinco peticiones al final de un minuto
  y cinco al principio del siguiente pasan diez en dos segundos, que es exactamente el pico que se
  quiere frenar. La cuota tampoco se alinea al día del calendario, así que el cambio de fecha no
  regala el doble de altas. El precio es memoria —hasta una entrada por intento admitido— y es
  aceptable: la cuota diaria acota la lista de cada IP, y el techo de IP rastreadas acota el mapa.
- **Un rechazo del limitador no es un intento.** Solo se anotan las peticiones que el limitador deja
  pasar. Si se anotaran las que él mismo rechaza, cada reintento renovaría el castigo y un cliente que
  reintenta cada segundo no saldría nunca. El `Retry-After` se calcula desde el intento admitido más
  antiguo que todavía cuenta, que es el momento en que la ventana vuelve a tener hueco. En cambio, una
  petición que el limitador admite y que el controlador luego rechaza por validación (`400`) **sí**
  consume: si solo contaran las altas exitosas, un script tendría intentos infinitos con cuerpos
  inválidos y el contador no mediría intentos, mediría aciertos.
- **El filtro va antes de la cadena de seguridad y antes de la base, y no dentro de ellas.** Es un
  filtro de servlet registrado con `Ordered.HIGHEST_PRECEDENCE`, que decide sobre el `POST` de
  `/api/v1/onboarding/registro-clinica` con despacho `REQUEST` únicamente. Se elige ese punto porque el
  recurso que el ataque agota no es la CPU: es el espacio de slugs y de organizaciones, así que el
  rechazo tiene que ocurrir antes de que `OnboardingService` escriba. Ponerlo dentro de la cadena de
  seguridad no aportaría nada —esa ruta es `permitAll`, la cadena no tiene nada que decidir— y sumaría
  trabajo inútil a cada rechazo. Ponerlo en el controlador o en el servicio llegaría tarde y obligaría a
  tocar dos capas. El patrón de URL no distingue verbos, así que el filtro comprueba el método: un
  `GET` sobre esa ruta sigue respondiendo `401` de la cadena y no gasta cuota, igual que no la gastan
  el catálogo de planes, un preflight `OPTIONS` ni un reenvío de error.
- **La ruta se compara decodificada, y el filtro se registra para todas las rutas.** La primera versión
  de este cambio registró el filtro con el patrón de URL exacto y comparó `getRequestURI()` —que llega
  **codificado**— con la ruta escrita a mano. El contenedor decodifica antes de mapear, así que
  `POST /api/v1/onboarding/registro-clinic%61` entraba al filtro y este se auto-excluía: cinco
  variantes (`%61`, `%72egistro…`, `registro%2Dclinica`, `registro-clin%69ca`, `%6Fnboarding/…`)
  devolvieron `201` con el cupo agotado y crearon cinco organizaciones. Ahora el filtro se registra para
  `/*` y la decisión la toma una sola función, `RutaDeRegistro.esElAlta`, sobre la ruta **normalizada
  como la normaliza el contenedor**: decodifica las secuencias `%XX` como bytes UTF-8 (sin
  `URLDecoder`, que convertiría `+` en espacio), descarta los parámetros de ruta (`;x=1`, también
  `%3Bx=1`) y colapsa barras repetidas, segmentos vacíos, `.`, `..` y la barra final. No se confía en el
  patrón de URL del contenedor porque cada uno resuelve la codificación a su manera —y en las pruebas
  MockMvc ni siquiera decodifica—: la definición es una sola en producción, en las pruebas y en
  cualquier contenedor. La lista es blanca y agrupa de más: una forma que al final responda `400` o
  `401` solo gasta un intento, mientras que no reconocer una que sí llega al servicio deja pasar un
  alta sin límite, que es exactamente el fallo que se corrigió.
- **El `429` sale con el contrato de la casa.** Cuerpo `ErrorResponse` —escrito con el mismo
  constructor que el `401` y el `403`, no con el cuerpo por defecto de Spring— y cabecera `Retry-After`
  con los segundos que faltan. El mensaje del límite por IP no distingue cuál de las dos dimensiones
  por IP se agotó: decirle al cliente cuál es contarle cómo está configurado el limitador. El de la
  cuota global **sí** la nombra, y nombra la limitación —mientras no haya verificación de correo, esa
  cuota es el tope de clínicas nuevas por día—, porque no es un castigo al cliente sino un techo del
  servicio: una clínica legítima que llega después merece saber por qué no puede registrarse hoy. El
  motivo sí queda en una línea de log con la IP y la ruta, sin cuerpo de la petición (R-SEG-10,
  ADR-014). El rechazo se
  escribe a través del mismo `CorsFilter` que ya usa la aplicación, con la única
  `CorsConfigurationSource` del proyecto: como el filtro corre antes de la cadena de seguridad, sin eso
  el navegador del frontend no podría leer ni el `429` ni el `Retry-After` y vería un error de red
  genérico. La política CORS no se duplica; una petición sin `Origin` atraviesa ese filtro sin cambios.
- **La IP es la de la conexión, y `X-Forwarded-For` solo se cree con proxy de confianza declarado.**
  Por omisión se usa `getRemoteAddr()`, que lo escribe el contenedor y el cliente no puede falsear.
  `app.seguridad.confiar-en-proxy` es `false` por omisión; solo en `true` se lee la primera entrada de
  la cabecera, que es la que pone el proxy propio al sobrescribirla. Creer esa cabecera sin proxy
  delante es **peor que no tener límite**: permite poner una IP distinta en cada petición y el límite
  deja de existir, además de dejar un límite que aparenta proteger. Con proxy y sin leer la cabecera,
  en cambio, todas las peticiones del mundo comparten la IP del proxy y el cupo se agota para todos a la
  vez. El valor se valida con forma de IPv4/IPv6 literal, sin resolver nombres —una consulta DNS
  provocable desde una ruta pública—, y un valor inaceptable cae en la dirección de la conexión: agrupa
  de más en vez de repartir de menos.
- **Estado en memoria, acotado, y reloj inyectable.** Un mapa en el proceso, sin dependencia nueva, sin
  base y sin una escritura por petición pública. El reloj entra por constructor para que las pruebas
  muevan la ventana sin dormir el hilo. Las entradas inactivas se purgan una vez por minuto y, además,
  el mapa tiene un **techo configurable de IP rastreadas** (10 000 por omisión): al llegar, se descarta
  la entrada menos usada para hacer sitio a la nueva, así que un diluvio de IP distintas no puede hacer
  crecer la memoria hasta tumbar el proceso. El precio está declarado y es real: al techo, quien rote
  IP recicla su propia entrada y la cuota por IP deja de morderle; el techo del servicio lo sigue
  poniendo la cuota global, que vive en un contador aparte y nunca se descarta por presión de
  memoria.
- **Configuración en la línea base versionada, y una errata aborta el arranque.** Las cinco propiedades
  viven en `application.yml` (y documentadas en `application-example.properties`); un valor que no sea
  un entero positivo detiene el contexto nombrando la propiedad, igual que la llave maestra de cifrado
  (ADR-017). Un límite en cero no es «desactivado»: es una configuración que nadie quiso. Una propiedad
  **presente y en blanco** aborta igual que una inválida: la línea base versionada da un valor a todas,
  así que un blanco solo aparece cuando algo se resolvió vacío —una variable de entorno sin valor, una
  copia local incompleta—, y en ese caso usar el default en silencio esconde la avería. La propiedad
  ausente sí toma su valor por omisión. El perfil `test` las fija holgadas (200 por minuto, 2000 por
  día y por IP, 2000 altas globales, 1000 IP rastreadas) porque todas las peticiones de MockMvc salen
  de `127.0.0.1` y comparten contador y cuota: con los valores de producción la propia suite agotaría
  el cupo y el límite se volvería un fallo intermitente dependiente del orden. Las pruebas del límite
  fijan los suyos con `@SpringBootTest(properties = ...)` y los agotan de forma determinista.
- **Lo que NO se hace aquí, y por qué.** La verificación del correo antes de activar la clínica y el
  captcha quedan fuera: la primera está bloqueada por el contrato de `services/notifications` (no está
  entregado, y su envío es *fire-and-forget*, mientras que aquí el fallo del envío sí tendría que
  cambiar el desenlace del alta); el segundo es una decisión de producto con proveedor, clave y coste
  por verificación. Ambas están declaradas, con lo que falta y cómo verificarlo a mano, en
  `docs/limitacion-registro-publico.md`.

**Consecuencias:**

- (+) Un script deja de poder llenar la base ni agotar los slugs en un día, que es el ataque concreto
  que el feedback señaló, sin dependencias nuevas y sin tocar controladores ni servicios.
- (+) Un rechazo no deja rastro en la base: ni organización, ni administrador, ni slug consumido. Se
  comprueba con los repositorios, no con un doble del servicio.
- (+) El cliente recibe el mismo contrato de error que en el resto de la API y sabe cuándo reintentar,
  así que un cliente honesto reintenta una vez en vez de en bucle.
- (+) Hay un techo del servicio que no depende de la IP: repartir intentos entre mil IP, o falsear la
  cabecera reenviada si algún día se confía en ella sin proxy, ya no da altas ilimitadas. Es el tope
  que hoy hace las veces de la verificación de correo que no existe.
- (+) La forma de escribir la ruta ya no cambia el desenlace: `%61`, `;x=1`, barra final y query string
  consumen cupo igual que la ruta canónica. Se fija con una prueba que enumera las variantes y cuenta
  las organizaciones antes y después, no solo el código de estado.
- (+) La memoria del limitador tiene techo y el mapa no puede crecer sin freno, así que el propio
  mecanismo de defensa no se convierte en un vector de agotamiento de memoria.
- (+) El despliegue declara si hay proxy. Mientras no lo declare, la cabecera no se cree, que es el
  lado seguro del error.
- (-) **El cupo es por instancia.** Con varias réplicas el límite efectivo es el configurado
  multiplicado por el número de réplicas. Hacerlo global exige un almacén compartido (Redis o
  equivalente) con la misma operación atómica, o un límite en el balanceador; no se elige aquí porque
  implica infraestructura que el proyecto no tiene.
- (-) El estado es memoria del proceso: se pierde al reiniciar, así que un despliegue a media mañana
  reinicia la cuota diaria. Es el precio de no tener un almacén compartido, y es preferible a una
  escritura por petición pública.
- (-) Al llegar al techo de IP rastreadas, la entrada menos usada se descarta: un atacante con IP
  rotativas recicla la suya y la cuota por IP deja de morderle. El techo del servicio —la cuota
  global— es lo que sigue en pie, y por eso se decidió que esa cuenta viva fuera del mapa.
- (-) La cuota global es también un tope para el cliente legítimo: si se agota, una clínica real que
  llegue después no puede registrarse hasta el día siguiente. Es el precio de no tener verificación de
  correo —sin ella no hay forma de distinguir una clínica real de una fila falsa— y el mensaje del
  `429` lo dice con esas palabras. Cuánto apretarla es una decisión de operación.
- (-) Una IP no es una persona: detrás de un NAT (una oficina, una red móvil) varias clínicas comparten
  cupo y pueden recibir `429` si un vecino de red abusa. Los valores por omisión están elegidos para
  que eso no ocurra en un flujo real; subirlos es una decisión de operación, no de código.
- (-) Quien reparte sus intentos entre muchas IP (botnet, proxy residencial) ya no obtiene altas
  ilimitadas, pero sigue pudiendo consumir la cuota global del día y dejarla en cero. Ese hueco —encarecer
  cada intento individual— lo cubre un captcha (el apartado de lo que falta del documento de limitación del registro público), no este ADR.
- (-) `X-Forwarded-For` mal valorado sigue siendo el riesgo real: si alguien pone
  `app.seguridad.confiar-en-proxy=true` sin un proxy delante, el límite se salta con una cabecera. Está
  dicho en las propiedades, en el ADR y en el documento de limitación, y el valor por omisión es el
  seguro.

## ADR-019 · Paginación aditiva de los listados: cabeceras en vez de envoltorio, lista blanca de orden y ventana en la base

**Estado:** Aceptado (9-dic-2026)

**Contexto:** `GET /api/v1/organizaciones/{organizacionId}/pacientes` devolvía **todos** los pacientes
de la clínica en un arreglo, ordenados por nombre y sin forma de pedir una parte. Con una clínica de
cientos de expedientes la respuesta crece con el padrón entero, y el cliente no tiene manera de saber
cuántos registros hay sin contarlos. Santiago lo señala (H12) y la casa ya tenía el patrón del
contrato de error único (`ErrorResponse`, ADR-013) y de la configuración versionada que aborta el
arranque ante una errata (ADR-018).

La restricción que manda sobre el diseño: **el frontend consume ese arreglo tal cual** (TanStack
Query sobre el cuerpo de la respuesta). Cambiar la forma del cuerpo por un objeto
`{content, totalElements, ...}` obliga a cambiar cada pantalla y cada hook para ganar nada que las
cabeceras no den.

**Decisión:**

- **Aditivo, no un envoltorio.** Sin `page`, `size` ni `sort` la respuesta es **el mismo arreglo, con
  la misma lista y el mismo orden** que antes: el listado sin parámetros sigue llamando a la consulta
  histórica (`listarActivosPorOrganizacion` / `listarPorOrganizacion`) y no toca el camino paginado.
  Con parámetros, el cuerpo **sigue siendo un arreglo** y lo que cambia es la ventana servida. Un
  arreglo no puede llevar metadatos, así que el total, la página, el tamaño y el número de páginas
  viajan en `X-Total-Count`, `X-Page`, `X-Page-Size` y `X-Page-Count`, presentes **siempre**, también
  cuando no se pidió ventana. Un cliente actual no se entera del cambio; uno nuevo puede paginar sin
  cambiar la forma de la respuesta; y el día que se quiera el envoltorio se puede añadir como otro
  endpoint o con negociación de contenido, sin haber roto el contrato mientras tanto.
- **La ventana la resuelve la base.** El repositorio declara las consultas con `Page<T>` y recibe un
  `Pageable`: Spring Data construye el `LIMIT`/`OFFSET` y el `ORDER BY` dentro del `SQL`, y ejecuta un
  `count` con el mismo `WHERE` para el total. Traer todas las filas y recortarlas en memoria habría
  dejado intacto el problema que H12 señala —la consulta sigue trayendo la clínica entera— y habría
  empeorado el consumo de memoria al añadir una copia de la lista. Las consultas paginadas **no**
  llevan `ORDER BY` en el JPQL: el orden es el que llega en el `Pageable`, para no encadenar dos
  órdenes.
- **El total es el del filtro, no el de la página.** `X-Total-Count` cuenta los registros que cumplen
  el `WHERE` —con o sin `incluirInactivos`— y por eso no sirve para saber cuántas filas llegaron:
  para eso está el tamaño del arreglo. Una página fuera de rango no es un error: responde `200` con
  `[]` y el total real, que es lo que un cliente necesita para corregir su propia página sin
  adivinar.
- **Lista blanca de orden, por listado.** Un `sort` del cliente no llega nunca a la consulta como
  texto: se compara contra un `CatalogoDeOrden` —campos de la propia entidad, sin asociaciones
  perezosas— y solo entonces se convierte en un `Sort`. Un campo fuera de la lista responde `400` con
  el `ErrorResponse` de la casa, no `500` ni un `ORDER BY` con lo que el cliente escribió; ignorarlo en
  silencio se descartó porque el cliente creería que ordenó. El catálogo de pacientes es
  `nombre`, `curp`, `id` y `createdAt`; el orden por omisión sigue siendo `nombre` ascendente, que era
  el contrato del listado.
- **Desempate por `id`.** `ORDER BY nombre` no decide el orden de dos pacientes homónimos, y un orden
  que no es total hace que entre dos páginas consecutivas una fila pueda repetirse y otra perderse. El
  `id` cierra siempre el orden, pedido o no por el cliente. Es la única diferencia observable frente al
  listado anterior y solo aparece entre filas con el mismo nombre.
- **`sort` sin `page`/`size` no recorta.** Pedir orden no es pedir una página: sin ventana, la
  colección completa sale ordenada (`Pageable.unpaged(sort)`), para que un cliente que solo quiere
  cambiar el orden no reciba de sorpresa cincuenta filas.
- **Reutilizable sin copiar.** La petición (`PeticionDePagina`), su parseador
  (`ResolutorDePeticionDePagina`, registrado como argumento de MVC), el catálogo de orden y la página
  de resultado viven en `paginacion/`. Un controlador que quiera paginar declara el argumento y el
  servicio construye el `Pageable` con su catálogo: no se repite el parseo, ni los rangos de `size`, ni
  el contrato de error. Las otras listas se migran con dos líneas cada una.
- **Configuración versionada, con su porqué.** `app.paginacion.tamano-por-omision` (50) y
  `app.paginacion.tamano-maximo` (200) en `application.yml`, documentadas en
  `application-example.properties`. El máximo existe para que nadie pida `size=1000000` y convierta un
  listado en una consulta que serializa la clínica entera: la validación ocurre antes de la base, así
  que el rechazo no cuesta una consulta. Un valor en blanco, no numérico o no positivo —o un máximo
  menor que el tamaño por omisión— aborta el arranque nombrando la propiedad, igual que el límite del
  registro público (ADR-018).
- **El `400` sale con el contrato de la casa.** `PeticionDePaginaInvalidaException` la traduce un
  `@RestControllerAdvice` del propio paquete con el mismo cuerpo que el traductor global: la validación
  ocurre al resolver el argumento del controlador, antes de que exista un cuerpo que validar con Bean
  Validation, y el tipo que atiende es exclusivo del paquete, así que no tapa ninguna otra excepción.
  El mensaje dice qué parámetro, qué rango y, en `sort`, qué campos sí se pueden usar.

**Consecuencias:**

- (+) El frontend no cambia: sin parámetros recibe el mismo arreglo, en el mismo orden, y además puede
  leer `X-Total-Count` para mostrar «N pacientes» sin cargarlos todos.
- (+) Una petición paginada trae una ventana y no el padrón: el coste de la respuesta ya no crece con
  el tamaño de la clínica, y el `count` es la única consulta adicional.
- (+) Un `sort` inventado o una inyección de `ORDER BY` no llegan a la base: el campo se compara con
  una lista blanca y el rechazo es un `400` del contrato único, con los campos válidos en el mensaje.
- (+) La paginación se reutiliza en las otras listas sin copiar el parseo ni las reglas.
- (+) La ventana y el orden se comprueban contra H2 con el esquema migrado
  (`PaginacionEnLaBaseTest`) y de extremo a extremo sobre la cadena real
  (`PaginacionDePacientesTest`), no solo con un doble del repositorio. El doble, además, afirma que al
  repositorio le llega un `Pageable` con el desplazamiento de la página pedida: si alguien volviera a
  paginar en memoria, el `Pageable` desaparecería y la prueba fallaría.
- (-) **El navegador no podía leer las cabeceras.** El frontend es de otro origen y la política CORS
  solo declaraba `allowedHeaders`, no `exposedHeaders`: `X-Total-Count` y compañía quedaban visibles
  para curl, Postman y las pruebas, pero no para `fetch`/TanStack Query desde `localhost:5173`. Se
  corrigió el 11-dic en `CorsConfig` (`setExposedHeaders` con las cuatro cabeceras), con la prueba de
  preflight `elPreflightExponeLasCabecerasDePaginacion`: sin esa exposición la paginación aditiva sería
  invisible desde la interfaz. El pendiente era del cliente, no del servidor.
- (-) **La interfaz no pagina todavía.** El cuerpo del listado sigue devolviendo todo cuando no hay
  parámetros, y ninguna pantalla pide ventana: el trabajo de H12 en el cliente —controles de página,
  caché por página en TanStack Query, `keepPreviousData`— queda como tarea aparte. Mientras tanto el
  problema del backend está resuelto; el de la pantalla, no.
- (-) **Los demás listados siguen sin paginar.** Quedan sin ventana: `GET /organizaciones`,
  `GET /organizaciones/{id}/consultorios`, `GET /organizaciones/{id}/medicos`,
  `GET /organizaciones/{id}/usuarios`, los bloques de horario de un médico y los consultorios
  asignados a un médico. La infraestructura ya está; cada uno necesita su catálogo de orden y su
  prueba. No se migran en este cambio para no mezclar el hallazgo con seis módulos a la vez.
- (-) Se añade un segundo `@RestControllerAdvice`. Es deliberado y su tipo de excepción no lo atiende
  nadie más, pero si el equipo prefiere un único traductor, el caso se mueve a
  `GlobalExceptionHandler` y el consejo del paquete desaparece sin cambiar el contrato.
- (-) El orden por `curp` ordena por el texto canónico (mayúsculas), no por una colación local: la
  base no tiene configuración de idioma por columna y añadirla es una decisión de esquema, no de
  paginación.

---

## ADR-020 · Arquitectura en capas, organización por capa y reglas de ArchUnit

**Estado:** Aceptado (9-dic-2026)

**Contexto:** La revisión técnica (H9) propone reorganizar el backend por feature y fijar la
arquitectura con ArchUnit. Ninguna de las dos cosas estaba decidida: no existía documento que
dijera **qué estilo tiene el proyecto**, y las dependencias entre paquetes se sostenían por
disciplina, sin nada que impidiera invertirlas en un cambio distraído.

El estado real, medido con `ClassFileImporter` sobre `backend/target/classes` (126 archivos en 12
paquetes de primer nivel, 18 contando los subpaquetes):

- `controller → service → repository` es el camino de una petición, pero **el dominio no está
  aislado**: 8 de los 12 archivos de `model/` son `@Entity` con anotaciones JPA, y los servicios
  reciben y devuelven DTO (8 de los 9 servicios de `service/` importan `dto.request` o
  `dto.response`).
- Dos DTO de entrada llaman a funciones estáticas de la entidad (`Paciente.normalizarCurp`,
  `Usuario.recortarEmail`): la forma canónica de un dato vive en el modelo y la aplica el contrato
  HTTP.
- `security/` conoce `model`, `repository`, `dto` y `config`; `config/` cablea `security`; y
  `model/ConfiguracionTenant` nombra en sus `@Convert` el converter de cifrado que vive en
  `security/cifrado`.

**Decisión:**

**1. Arquitectura en capas, no Clean Architecture.** El estilo del proyecto es
`controller → service → repository`, con `dto` como contrato de entrada y salida, `mapper` como
traducción y `model` como centro. **No** hay capa de dominio independiente de la infraestructura y
no se introduce ahora.

El coste, escrito para que nadie lo descubra después:

- **Las entidades son la persistencia.** Un cambio de esquema toca el modelo, y el modelo no se
  puede probar ni reutilizar sin JPA en el classpath. `ConfiguracionTenant` incluso nombra
  `security.cifrado.ApiKeyCifradaConverter` en sus `@Convert` (excepción declarada más abajo).
- **El servicio devuelve DTO.** El contrato HTTP entra hasta la capa de aplicación: renombrar un
  campo de la respuesta obliga a tocar el servicio, y su prueba compara DTO, no dominio.
- **La regla de formato se comparte sin arista.** `validation/PatronesDeFormato` lo usan los DTO de
  entrada como constante de `@Pattern(regexp = …)`; al ser `public static final String`, el
  compilador inlina el valor y no queda referencia a la clase, así que **ninguna regla de
  dependencia puede atar esa validación**: se puede cambiar sin que la arquitectura se entere.
- Migrar a Clean Architecture no es mover carpetas: es reescribir cada entidad, servicio, mapper y
  prueba. Lo que se ganaría no lo necesita el producto de hoy, y lo que costaría se paga en
  estabilidad de la rama.

**2. Organización por capa, no feature-first.** Se consideró y **no se adopta por ahora**.

- **Qué costaría:** mover los 126 archivos de `main` y 92 de prueba, reescribir todos los imports,
  perder `git blame` de la reorganización, y conflictos con las ramas abiertas del equipo.
- **Qué se pierde al no hacerlo:** nada de comportamiento; se mantiene el coste de navegación de
  una convención por capa, que con 12 paquetes de primer nivel sigue siendo legible.
- **Qué problema resuelve feature-first que hoy no está medido:** que cada cambio toque cuatro
  carpetas a la vez y que dos equipos se pisen. No hay evidencia de ninguno de los dos en este
  repositorio.
- **Condiciones que lo justificarían** (cualquiera de las tres): un dominio que pase de ~30 clases
  propias; dos equipos trabajando en paralelo sobre dominios distintos; que la mayoría de los
  cambios toquen a la vez `controller`, `service`, `repository` y `dto` de un mismo dominio. Si se
  cumple, se migra **módulo por módulo**, no de una vez.

**3. `integracion/` es una frontera de salida, no una feature.** `integracion.auth`
(`RegistroDeCuentasDeIdentidad` con su implementación local) e `integracion.audit`
(`RegistroDeAuditoria` y sus eventos) agrupan **el contrato con un sistema externo**, no un dominio
de la clínica: no tienen entidad, repositorio ni controlador propios y no aparecen en el path de la
API. Por eso viven fuera de la convención por capa y así se quedan; no es un descuido de la
estructura. Su lugar en las reglas:

- Los usa `service` (y `controller` solo para la auditoría de la petición); **ellos no usan**
  `controller` ni `service`.
- Pueden depender de `model`, porque el evento de auditoría y el alta de cuenta se escriben con
  tipos del dominio.
- No forman ciclo entre sí: son dos sistemas externos distintos y el fallo de uno no debe arrastrar
  al otro.
- Una frontera nueva (`integracion/notif`, por ejemplo) se añade con la misma forma y la regla de
  ciclos la trata como una rebanada propia sin tocar nada más.

**4. Dependencias permitidas y prohibidas.** Lo que sigue es la tabla que las reglas de ArchUnit
hacen cumplir. La segunda columna son las aristas **medidas en el bytecode** de `main` (número de
dependencias directas, subpaquetes incluidos), y la última es la razón de la prohibición, no una
preferencia de estilo.

| Paquete | Depende hoy de (aristas medidas) | Prohibido (regla) | Por qué se prohíbe |
|---|---|---|---|
| `controller` | `dto.response` (96), `service` (55), `security` (47), `dto.request` (15), `paginacion` (3), `integracion.audit` (2) | `repository`, `model`, `mapper`, `integracion.auth`; y nadie depende de él | Es la puerta HTTP: si una capa de abajo lo nombra, el flujo de la petición se invierte y esa capa deja de probarse sin MVC |
| `service` | `model` (121), `repository` (112), `dto.request` (53), `mapper` (41), `security` (41), `exception` (38), `integracion.audit` (38), `dto.response` (34), `paginacion` (8), `integracion.auth` (6) | `controller` | El caso de uso no puede depender de la capa que lo invoca; si lo hace, el servicio solo existe dentro de una petición |
| `repository` | `model` (30) | `controller`, `service`, `dto` | Es el borde de la base: si conoce el DTO o el servicio, la consulta arrastra reglas de aplicación y la capa de arriba deja de poder sustituirse |
| `model` | `security.cifrado` (4, todas ellas la excepción 1) | `controller`, `service`, `dto`, `security` | Es el centro del sistema y no debe saber quién lo sirve: lo usan servicios, mapeos y migraciones |
| `mapper` | `model` (111), `dto.request` (74), `dto.response` (12) | `controller`, `service` | Traduce entidad a DTO: si conoce a quien lo llama deja de ser una función pura |
| `security` | `repository` (3), `dto.response` (2), `model` (1), `config` (1, la excepción 2); y `security.limite → security` (1) | `controller`, `service` | La cadena de seguridad corre antes de que exista un controlador o un servicio |
| `integracion.auth` | `model` (3) | `controller`, `service` | Frontera de salida: la usa el servicio, no al revés |
| `integracion.audit` | — (ninguna saliente; recibe 38 de `service` y 2 de `controller`) | `controller`, `service` | Frontera de salida fire-and-forget: un fallo suyo no bloquea la respuesta (ADR-014) |
| `validation` | — (ninguna, ni saliente ni entrante: ver nota) | `controller`, `service`, `repository` | Los patrones de formato son constantes compartidas: si se atan a una capa dejan de poder compartirse |
| `dto.request` | `model` (12) | `controller`, `service`, `repository`, `security` | Es el contrato HTTP: si toca la persistencia, el caso de uso o la seguridad, cambiar el contrato obliga a arrastrarlas |
| `dto.response` | `model` (9) | `controller`, `service`, `repository`, `security` | Igual que el de entrada: el controlador tiene en el DTO su única frontera |
| `exception` | `dto.response` (23), `model` (1) | — (sin regla propia; la de ciclos lo cubre) | El traductor de errores conoce el contrato de error y los nombres del dominio |
| `config` | `security.limite` (13), `dto.response` (2) | — (sin regla propia; la de ciclos lo cubre) | Cableado de arranque: registra el filtro del límite y responde con el contrato de error |
| `paginacion` | `dto.response` (2) | — (sin regla propia) | Resuelve la petición de página y traduce su error con el contrato de la casa |

**Lo que el bytecode no ve, y por eso la tabla no lo cuenta.** `exception/GlobalExceptionHandler`
usa `SecurityErrorResponder.MENSAJE_ACCESO_DENEGADO` y los DTO de entrada usan `PatronesDeFormato.*`
en `@Pattern(regexp = …)`: son `public static final String`, el compilador **inlina** el valor y no
queda referencia a la clase declarante, así que no hay arista `exception → security` ni
`dto → validation` (esta última existió en una versión anterior de esta tabla y era falsa). Un
`import` sin uso tampoco deja arista. La tabla mide el bytecode porque es lo único que las reglas
pueden afirmar; en el código fuente esas dependencias existen y son deuda de diseño —una constante
compartida que se puede cambiar sin que la arquitectura lo note—, no un error de medición.

Ninguna regla es exhaustiva: `controller` puede usar `security` y `paginacion` (resuelve el
argumento de la petición y responde con los errores de la casa) y `service` puede usar `security`
(`TenantAccessGuard`, el aislamiento por tenant). Lo que las prohibiciones cierran son las
direcciones que hoy no existen y que romperían la separación de verdad: la base llamando a la
aplicación, la aplicación llamando a la web, el modelo conociendo la seguridad, el DTO tocando la
persistencia.

**5. Dos reglas que no son de dependencia.**

- **Inyección por constructor.** Ninguna clase de `main` anota atributos **ni métodos** con
  `@Autowired`, `@Value`, `@Inject` ni `@Resource`: hay una regla para atributos y otra para
  métodos, las dos sin excepciones, y si alguna vez una clase las necesita se declara aquí en vez
  de aflojar la condición.
- **La producción no nombra clases de prueba.** Es **una red, no una garantía**: con Maven no
  puede fallar, porque el classpath de `main` excluye `target/test-classes` y el caso ni compila.
  Se conserva para donde sí puede ocurrir —un IDE con todo el módulo en un mismo classpath, un
  build incremental que reutiliza `test-classes`— y lo que sí se comprueba de verdad es que el
  predicado que separa producción de prueba reconozca las dos colecciones; si dejara de
  reconocerlas, la regla pasaría sin evaluar nada. La distinción no puede ser por paquete (las
  pruebas viven en el mismo paquete que la clase que prueban, bajo `src/test/java`), así que usa la
  ubicación compilada. Y no se escribe una regla sobre el *paquete* de las pruebas: el import de
  ArchUnit ya está acotado a `com.intoglobe.clinicas`, así que no podría fallar nunca.

**6. Excepciones declaradas.** Solo hay dos, las dos con dueño y con pendiente, y las dos se
declaran como **par de clases** origen → destino —no eximiendo la clase de origen entera— en
`ExcepcionesDeclaradas`, que es la única fuente: la usa la regla que las aplica, la regla de ciclos
que las ignora y la prueba de alcance que las compara con el bytecode.

| Excepción | Arista eximida | Por qué existe | Qué habría que hacer |
|---|---|---|---|
| 1 | `model.ConfiguracionTenant` → `security.cifrado.ApiKeyCifradaConverter` (sus cuatro `@Convert`) | JPA obliga a nombrar la clase del converter en la anotación de la entidad que se cifra (ADR-017) | Mover el converter junto a la entidad (o a un paquete de persistencia) y dejar en `security.cifrado` solo la llave y el cifrador; cierra además el ciclo `model ↔ security` |
| 2 | `security.SecurityConfig` → `config.CorsConfig` | La cadena de seguridad importa la política CORS, declarada en `config` | Mover `CorsConfig` a `security/` (o la política dentro de `SecurityConfig`); cierra el ciclo `config ↔ security` |

La excepción 1 exime **la arista, no la clase**: cualquier otra dependencia de `ConfiguracionTenant`
hacia `security` sigue siendo una violación de la regla del modelo. El resto del cableado
`config → security.limite` (el registro del filtro del límite de registro, ADR-018) es **una sola
dirección** y no forma ciclo, así que no necesita excepción.

**Dónde viven las reglas.** `backend/src/test/java/com/intoglobe/clinicas/arquitectura/`, en cinco
clases con nombres de la prohibición que afirman y un `.because(...)` por regla:

- `ArquitecturaDependenciasTest` (10 reglas de dirección, incluida la del modelo con la excepción
  por par y la de `dto → repository`/`controller`/`service`/`security`).
- `ArquitecturaSinCiclosTest` (2: paquetes de primer nivel y fronteras de salida).
- `ArquitecturaInyeccionPorConstructorTest` (2: atributos y métodos).
- `ArquitecturaDePruebasTest` (1 regla y la comprobación de que el predicado ve las dos
  colecciones).
- `ArquitecturaDeAlcanceTest` (3 comprobaciones de verde vacío: motor de ArchUnit registrado en el
  `ServiceLoader`, todo paquete con regla con sujeto, y las aristas eximidas exactamente iguales a
  las declaradas). Es una prueba **de JUnit y no de ArchUnit** a propósito: si fuera `@ArchTest` no
  podría denunciar el motor ausente, porque ella misma dejaría de ejecutarse.

ArchUnit entra con `com.tngtech.archunit:archunit-junit5`, versión **1.5.1** explícita y alcance
**test**: es una herramienta de aserción sobre bytecode, no forma parte de la aplicación, y con
alcance test no viaja en el artefacto de producción ni puede usarse desde `main`.

**Consecuencias:**

- (+) Las direcciones peligrosas dejan de depender de la disciplina: invertir una hace fallar la
  suite con la clase, el miembro y la línea señalados.
- (+) Las excepciones son aristas concretas: una dependencia nueva desde la misma clase de origen
  hacia el mismo paquete ya no queda tapada por la excepción.
- (+) Las dos excepciones tienen dueño y pendiente escritos aquí, y la prueba de alcance falla si
  aparece o desaparece una arista eximida: el ADR no puede quedarse desactualizado en silencio.
- (+) El verde vacío está cubierto por tres caminos: motor no registrado, regla sin sujeto y
  excepción inventada.
- (+) Las reglas se escribieron contra la estructura real y quedan verdes desde el primer commit;
  ninguna obliga a tocar código de producción.
- (-) **Dos dependencias siguen invertidas** (las dos excepciones). Mientras no se muevan, un
  cambio en `security/cifrado` o en `CorsConfig` puede obligar a recompilar `model` o `security`.
- (-) **`exception`, `config` y `paginacion` no tienen regla propia** (la de ciclos los cubre como
  rebanadas). Se dejó así a propósito: una regla por paquete sin una dirección peligrosa real es
  ruido que se aprende a ignorar.
- (-) **La regla de producción contra pruebas no puede fallar con Maven**; es una red para el IDE y
  el build incremental, y así está escrito. Si el equipo prefiere no tener reglas que no muerden en
  el build canónico, se retira sin perder nada más.
- (-) **La prueba de alcance obliga a mantener el documento al día**: mover el converter o
  `CorsConfig` hará fallar `ArquitecturaDeAlcanceTest` hasta que se actualice la lista de
  excepciones. Es deliberado, pero es trabajo que alguien tiene que hacer cuando llegue el arreglo.
- (-) **ArchUnit no impide la duplicación ni el tamaño**: dice qué puede depender de qué, no si un
  servicio tiene 900 líneas. Eso queda para la revisión de código.

---

## ADR-021 · Una sola guarda de tenant y la organización en el WHERE

**Estado:** Aceptado (10-dic-2026)

**Contexto:** La revisión técnica (H10) señala dos duplicaciones en el aislamiento por tenant
(R-SEG-04, D5). La primera: la regla «el `organizacionId` del path tiene que ser el `tenantId` del
token» estaba escrita **cuatro veces** —una en `TenantAccessGuard` y tres copias privadas en
`OrganizacionService`, `UsuarioService` y `PacienteService`—, idénticas hasta el texto del mensaje.
La segunda: cuatro servicios resolvían sus recursos con `findById` y comparaban la organización
**en memoria** después de cargar la fila, de modo que una petición a un recurso de otra clínica
leía esa fila para descartarla. La forma correcta ya existía y estaba en uso en
`ConsultorioRepository` y `MedicoRepository`: el filtro en el `WHERE` de la consulta.

**Decisión:**

**1. La regla de tenant tiene una sola definición, en `TenantAccessGuard`.** El nuevo
`TenantAccessGuard.exigirMismoTenant(organizacionIdDeLaRuta, tenantId)` compara el valor del path
con el del claim y devuelve el del claim. El método de instancia que usan los controladores
—`exigirTenantDeLaRuta`, que toma el tenant del `SecurityContext`— **delega** en él, y los
servicios lo llaman en su forma estática con el `tenantId` que ya recibieron como parámetro, sin
depender del hilo de la petición. Se eligió la guarda existente y no una clase nueva porque ya es
el punto que los siete controladores usan: la alternativa era un colaborador más en el grafo.
Gana una sola cosa, que es la que importa: **cambiar el criterio, el código o el mensaje es un
cambio en una línea**, y ninguna copia puede quedar desactualizada aceptando lo que otra rechaza.

**2. El contrato de respuesta no cambia.** Organización del path distinta de la del token →
`403` (`AccessDeniedException`, sin consultar la base: el path es una afirmación del cliente y
desmentirla no confirma que la organización ajena exista). Recurso pedido por id, inexistente o de
otra organización → `404` (`ResourceNotFoundException`): un `403` ahí confirmaría que el recurso
existe en otra clínica.

**3. La organización viaja al `WHERE`.** Las operaciones por id de paciente, cuenta de usuario y
bloque de horario ganaron su consulta acotada, con la misma forma y el mismo nombre que las de
consultorio y médico —`buscarPorIdYOrganizacion(id, orgId)`—, y los servicios que las usan dejaron
de comparar en memoria:

| Repositorio | Consulta acotada | Nota |
|---|---|---|
| `PacienteRepository` | `buscarPorIdYOrganizacion` | nueva; sirve a las cinco operaciones por id |
| `UsuarioRepository` | `buscarPorIdYOrganizacion` | nueva; sirve a las cuatro operaciones por id |
| `HorarioMedicoRepository` | `buscarPorIdYOrganizacion` | nueva; la tabla no tiene `organizacion_id`, así que el `WHERE` navega `h.medico.organizacion.id` |
| `MedicoRepository` | `buscarPorIdYOrganizacion` | ya existía; ahora también resuelve el médico de `UsuarioService` y de `HorarioMedicoService`, que lo buscaban con `findById` |
| `ConsultorioRepository` | `buscarPorIdYOrganizacion` | ya existía; sin cambios |
| `OrganizacionRepository` | — | no le hace falta: en este módulo la organización **es** el tenant, y el `findById` de `OrganizacionService` corre después de que la guarda demostró que el id del path es el del claim, así que ya estaba acotado por construcción |

**3.1. Por qué llevar la organización al `WHERE` no mueve el 403 ni el 404.** Son dos
decisiones distintas y no se tocan:

- El **`403`** sigue viviendo **solo en la guarda única** y depende de dos valores que no salen de
  la base: el `organizacionId` del path y el `tenantId` del claim. Si no coinciden, se niega antes
  de consultar nada, así que el código no depende de que la organización ajena exista.
- El **`404`** es el resultado de una **consulta vacía**: `buscarPorIdYOrganizacion(id, orgId)`
  devuelve `Optional.empty()` cuando la fila no existe *o* cuando es de otra organización, y las
  dos cosas producen el mismo `ResourceNotFoundException` con el mismo cuerpo de error. Antes el
  vacío lo producía la comparación en memoria (`findById` + `filter`); ahora lo produce el
  `WHERE`. El observable —código, mensaje, `ruta` y la imposibilidad de distinguir «no existe» de
  «es de otra clínica»— es idéntico, y el recurso ajeno deja de cargarse.

Lo que se pierde al eliminar la comparación en memoria es solo el detalle de implementación de
dónde se descarta la fila; lo que no puede perderse es el contrato, y eso no se afirma: se prueba.
`AislamientoYMatrizRbacTest` fija las dos caras con nombre propio
(`elPathDeOtraOrganizacionResponde403EnPacientesYCuentas`,
`elPacienteYLaCuentaDeOtraOrganizacionPedidosPorIdResponde404`, además de las pruebas que ya
existían para consultorio, médico y cuenta), incluido que el cuerpo del `404` de un recurso ajeno
es el mismo que el de un identificador inexistente. Y se comprobó que la suite **muerde**: en una
copia fuera del árbol, invertir el path ajeno a `404` hace fallar cuatro pruebas con
`Status expected:<403> but was:<404>`, e invertir el recurso ajeno a `403` hace fallar dos con
`Status expected:<404> but was:<403>`.

**4. Los patrones de formato dejan de poder desincronizarse en silencio.** Las reglas de forma
siguen escritas dos veces —Java y TypeScript, no hay forma de compartir una expresión regular
entre los dos sin un servicio—, pero `ParidadDePatronesDeFormatoTest` lee el espejo del frontend,
lo lleva a una forma canónica documentada y lo compara con las constantes de
`PatronesDeFormato`: una regla que solo se ajuste en un lado ahora rompe la suite.

**Consecuencias:**

- (+) Una fila de otra clínica **no se carga**: la consulta no la devuelve. Antes se cargaba para
  descartarla en memoria, así que el coste de un intento ajeno era una lectura completa del
  registro —en pacientes, con sus datos clínicos en el contexto de persistencia—.
- (+) El aislamiento deja de depender de que el servicio se acuerde de comparar: el `WHERE` lo
  aplica quien consulta, y la misma forma se repite en los cinco repositorios.
- (+) La regla de tenant tiene un dueño. Las tres copias que había se borraron sin cambiar una
  sola expectativa de comportamiento: las pruebas existentes siguen verdes y a
  `AislamientoYMatrizRbacTest` solo se le agregaron dos pruebas del contrato de errores, sin
  tocar ninguna de las suyas.
- (+) El `403` y el `404` siguen distinguiéndose exactamente como fija D5, y hay pruebas que lo
  afirman en los dos caminos de la guarda.
- (+) El contrato de errores no se movió y ahora está probado por sí mismo: `403` para el path
  ajeno, `404` —idéntico al de un id inexistente— para el recurso ajeno pedido por id. Invertir
  cualquiera de los dos hace fallar la suite, no solo los casos felices.
- (-) **El precio es una convención que hay que sostener: cada consulta nueva por id tiene que
  nacer acotada o la prueba de aislamiento lo nota.** Si alguien escribe `findById` y compara
  después, el aislamiento se mantiene —la comparación en memoria sigue siendo correcta— pero
  vuelve el coste que este ADR quita, y no hay una regla de ArchUnit que lo impida: una regla
  estática sobre *qué consulta usa cada servicio* exigiría analizar el grafo de llamadas, y hoy no
  está. Se nota en la revisión y en la prueba de aislamiento, que ejerce las rutas por id contra
  dos organizaciones reales.
- (-) La guarda estática acopla `service → security` en cuatro servicios. Es la dirección que
  ADR-020 ya permite (los servicios ya dependían de `security` por `AuthenticatedUser`), así que
  no introduce una arista nueva; se deja escrito para que no sorprenda.
- (-) `TEXTO_SIN_DIGITOS_OPCIONAL` no tiene pareja en el frontend (allí el patrón base ya acepta
  la cadena vacía), así que la paridad cubre cinco expresiones y no seis. La prueba lo declara en
  lugar de fingir que compara todo.

## ADR-022 · Comentarios: qué hace el código, por qué el comentario, y el recorte por módulo

**Estado:** Aceptado (10-dic-2026). Ampliado el 11-dic-2026 con la tanda de `security/`, el traductor
de errores y los patrones de formato, otra vez el 11-dic-2026 con la tanda de las integraciones, la
paginación, la configuración y los mapeos, y una vez más el 11-dic-2026 con la de los módulos de
dominio, el resto de `security/limite`, `security/cifrado` y el paquete `exception/`: la regla es la
misma, cambia el tamaño del módulo. El segundo añade el caso del ADR propio (ADR-013 para la matriz,
ADR-023 para los formatos), el tercero es el primero que incluye paquetes que **no** se recortan
porque ya estaban por debajo de 1.0, y el cuarto es el que cierra la lista de módulos pendientes.

**Contexto:** El backend tiene más líneas de comentario que de código. Medido sobre `src/main/java`
con un criterio único —línea de comentario es la que pertenece a un bloque `//`, `/* */` o `/** */`,
incluidos sus delimitadores y sus líneas en blanco; línea de código es toda línea no vacía que no sea
comentario—, el 10-dic-2026 daba **8,327 líneas de comentario contra 6,313 de código: ratio 1.32**.
La revisión técnica lo señala (H18) y el módulo `paciente` era su ejemplo: 941 contra 696, **ratio
1.35**.

El diagnóstico, archivo por archivo, es siempre el mismo y tiene tres formas:

1. **Duplicación triple.** El Javadoc de un método repetía lo que ya decía su `@Operation`, y a veces
   también su `@ApiResponses`, y a veces también el propio nombre del método. Lo mismo en los DTO,
   donde el `@param` repetía palabra por palabra el `@Schema` del campo.
2. **Razonamiento largo escondido en el código.** Decisiones con contexto, alternativas descartadas y
   consecuencias vivían dentro de un Javadoc de cuarenta líneas, donde nadie las busca y donde
   envejecen sin que nada las revise: la mitad de ese texto ya estaba en un ADR, o debería estarlo.
3. **Referencias internas.** `S3`, `S11`, `D5.7`, `L2`, `R-SEG-04`, `H12`: números que solo el equipo
   de esta sesión puede descifrar y que dentro de seis meses no significan nada. En el módulo
   `paciente` había catorce referencias de ese tipo.

Y una cuarta forma que solo se ve al recortar: **el comentario que ya es falso**. En `paciente` había
tres. El Javadoc del `PacienteController` afirmaba que la cadena de filtros «exige `ADMIN` para crear,
actualizar, dar de baja y reactivar, y admite `MEDICO` solo en las dos lecturas»; `SecurityConfig`
concede además `RECEPCIONISTA` en las cuatro escrituras desde que recepción administra las fichas del
mostrador. El de `buscarPorId` decía que «la comparación la hace el service con la organización del
paciente y el tenant del claim», que dejó de ser cierto cuando ADR-021 llevó esa comparación al
`WHERE`. Y la entidad decía ser «espejo columna por columna de la tabla `paciente` de V1» cuando seis
de sus dieciséis columnas llegaron en V8. Ninguna prueba podía notarlo: un comentario equivocado no
falla, solo desinforma.

**Decisión:**

**1. La regla.** **El código dice qué hace; el comentario dice por qué.** Un comentario útil ocupa una
a tres líneas y responde una pregunta que el código no responde: una restricción externa, una
alternativa descartada, una consecuencia no obvia. Si el razonamiento no cabe en tres líneas, no va
en el código: va en un ADR y se enlaza por su número (`ADR-021`), que es estable y público.

**2. Qué es ruido.** Se elimina, sin sustituirlo por nada:

- Lo que el nombre ya dice. `/** Lista los pacientes activos de una organización, ordenados por
  nombre. */` sobre `listarActivosPorOrganizacion` no añade información.
- Lo que repite el contrato OpenAPI. `@Operation` y `@ApiResponses` **son** el contrato y no se
  tocan; el Javadoc que los parafrasea se borra.
- Lo que repite el `@Schema` de un DTO campo por campo.
- La narración de la implementación («primero se crea la variable, luego se guarda»).
- Las referencias internas de proceso (`S#`, `D#`, `H#`, `R-SEG-#`, `L#`, números de requerimiento
  sueltos). Si la referencia aporta algo, se sustituye por el ADR o el documento que la sostiene.

  **Excepción: las migraciones ya aplicadas.** Una migración que se ejecutó en alguna base no se
  edita, ni siquiera en un comentario: Flyway calcula su suma de comprobación sobre el archivo entero y
  el arranque valida esa suma, así que cambiar una línea de prosa rompe el despliegue de quien ya la
  aplicó. La regla rige para el código y para las migraciones **nuevas**; lo que quedó escrito en las
  anteriores se corrige, si hace falta, cuando esa migración se sustituya por otra, nunca antes.

**3. Qué se conserva.** Todo lo que no está en el código y que alguien necesitaría saber antes de
cambiarlo. En `paciente` sobrevivieron, comprimidas: por qué la CURP se guarda recortada y en
mayúsculas y por qué el vacío se guarda como `NULL`; por qué un path de otra organización responde
`403` y un recurso ajeno pedido por id responde `404`; por qué el listado ordena por nombre y por qué
el `id` cierra el desempate; por qué la baja es lógica y por qué la reactivación es una ruta propia;
por qué la auditoría es fire-and-forget, no espera al `commit` y no registra la traza; por qué
`@ManyToOne` es `LAZY`; por qué `createdAt` es `OffsetDateTime` y `sexo` un `String` que valida el
CHECK; por qué `email` no lleva `@Email`; por qué el mapper lee de la organización solo su `id`.

Los bloques `@param`, `@throws` y `@return` que describen el contrato público **se conservan**: se
recorta la prosa que sobra dentro de ellos, no el dato. Es la parte que fija el suelo del ratio, y por
eso se mide aparte (ver la tabla de medición).

**4. Por qué por módulo y no de golpe.** Dos razones, y las dos se vieron en este módulo.

- **El diff tiene que ser revisable.** Un barrido del repositorio serían unas 8,300 líneas quitadas de
  una vez, sin forma de revisar que el porqué se conservó. Un módulo son unos cientos de líneas de
  comentario, y un revisor puede leerlas y decir «esto explicaba algo que ahora no está».
- **Ninguna prueba detecta el porqué perdido.** La suite no cambia cuando se borra un comentario: en
  este módulo, las 1,161 pruebas quedaron idénticas antes y después. Un recorte grande y silencioso es
  exactamente el cambio que puede llevar a alguien a «arreglar» un `404` que era deliberado. Por eso el
  porqué que se conserva se decide de a un módulo, con su revisión, y por eso este ADR deja escrito qué
  se conservó.

**5. Cómo se comprueba que no cambió el código.** La regla operativa del recorte es que **no se toca una
sola línea de código**: ni firmas, ni cuerpos, ni anotaciones de validación, ni `@Operation`, ni
`@ApiResponses`. La comprobación no es de confianza, es mecánica, y se hace de dos maneras que deben
coincidir:

- `git diff -U0` del módulo: todas las líneas cambiadas empiezan por ` * `, ` */`, ` /**`, ` //` o son
  continuación de esas; ninguna es una línea de código.
- comparar contra `HEAD` la lista de **líneas no comentario** de cada archivo (incluidas las vacías,
  para que ni siquiera la estructura cambie): las siete listas salen idénticas.

**6.1. Primera tanda: `paciente`, el módulo modelo.** `paciente`, antes y después, con el mismo criterio:

| Archivo | Antes (com/cód) | Después (com/cód) |
|---|---|---|
| `controller/PacienteController.java` | 141 / 163 | 80 / 163 |
| `service/PacienteService.java` | 300 / 157 | 142 / 157 |
| `repository/PacienteRepository.java` | 99 / 27 | 64 / 27 |
| `model/Paciente.java` | 186 / 167 | 110 / 167 |
| `mapper/PacienteMapper.java` | 61 / 44 | 39 / 44 |
| `dto/request/PacienteRequest.java` | 122 / 83 | 79 / 83 |
| `dto/response/PacienteResponse.java` | 32 / 55 | 25 / 55 |
| **Módulo** | **941 / 696 = 1.35** | **539 / 696 = 0.77** |

De las 539 líneas que quedan, **122 son `@param`/`@throws`/`@return`** del contrato público —la regla
manda conservarlas—, **105 son estructura** (`/**`, `*/` y las líneas en blanco del bloque) y **312 son
prosa**, es decir el porqué que no está en el código. El backend entero pasó de 8,327 / 6,313 = **1.32**
a 7,925 / 6,313 = **1.26**: el módulo modelo es un 7 % del total de comentarios, así que sirve de vara,
no de resultado. Bajarlo a 0.77 no baja el del backend; lo que fija es **el criterio y el techo**: un
módulo terminado no debería superar 0.8 con este criterio.

**6.2. Segunda tanda: `security/`, el traductor de errores y los formatos.** El mismo criterio,
antes y después. Seis de estos archivos ya estaban medidos en ADR-022; los otros siete —el resto del
paquete `security/`— no se habían nombrado, y cinco de ellos estaban por encima de 1.0. El último es
`PatronesDeFormato`, que la regla de ADR-022 mandaba resolver con un ADR propio.

| Archivo | Antes (com/cód) | Después (com/cód) |
|---|---|---|
| `security/SecurityConfig.java` | 398 / 150 = 2.65 | 183 / 150 = 1.22 |
| `security/TenantAccessGuard.java` | 89 / 28 = 3.18 | 45 / 28 = 1.61 |
| `security/AuthPublicKey.java` | 104 / 99 = 1.05 | 78 / 99 = 0.79 |
| `security/AuthKeyStartupConfig.java` | 35 / 9 = 3.89 | 18 / 9 = 2.00 |
| `security/DenyByDefaultAuthorizationManager.java` | 80 / 58 = 1.38 | 67 / 58 = 1.16 |
| `security/AuthenticatedUser.java` | 33 / 15 = 2.20 | 27 / 15 = 1.80 |
| `security/ResolutorDeTenant.java` | 44 / 20 = 2.20 | 30 / 20 = 1.50 |
| `security/JwtAuthenticationFilter.java` | 128 / 204 = 0.63 | 115 / 204 = 0.56 |
| `security/RestAccessDeniedHandler.java` | 25 / 35 = 0.71 | 22 / 35 = 0.63 |
| `security/RestAuthenticationEntryPoint.java` | 20 / 25 = 0.80 | 16 / 25 = 0.64 |
| `security/SecurityErrorResponder.java` | 37 / 33 = 1.12 | 31 / 33 = 0.94 |
| `validation/PatronesDeFormato.java` | 113 / 12 = 9.42 | 33 / 12 = 2.75 |
| `exception/GlobalExceptionHandler.java` | 355 / 243 = 1.46 | 279 / 243 = 1.15 |
| **Tanda** | **1,461 / 931 = 1.57** | **944 / 931 = 1.01** |

El grupo «`GlobalExceptionHandler` más las excepciones de validación» pasa de 799 / 436 = 1.83 a
723 / 436 = 1.66: el resto son dieciséis clases de excepción de una línea de código que esta tanda no
tocó. El backend entero pasa de 7,925 / 6,313 = **1.26** a 7,408 / 6,313 = **1.17**.

Tres techos que esta tanda no rompe, y por qué:

- **La matriz de autorización vivía en `SecurityConfig`** (35 líneas de tabla) y era el único sitio con
  la versión vigente: la de ADR-013 se había quedado en tres roles y sin horarios. La tabla se movió a
  ADR-013, que es su casa, y allí quedó al día; en el código queda el enlace por número. Sin eso,
  `SecurityConfig` no baja de 1.4.
- **Los `@param`/`@return` de 21 métodos del traductor son 63 líneas idénticas** (`@param peticion`,
  `@return respuesta 409 con {@link ErrorResponse}`), y este ADR manda conservarlas. `GlobalExceptionHandler`
  es el suelo de su propio archivo.
- **Los archivos de menos de veinte líneas de código** (`AuthKeyStartupConfig` 18/9,
  `AuthenticatedUser` 27/15, `ResolutorDeTenant` 30/20, `PatronesDeFormato` 33/12) no llegan a 0.8 sin
  borrar el porqué o el contrato: un Javadoc de tres líneas sobre una clase de nueve ya es 1.0. De
  `PatronesDeFormato` se encarga ADR-023, y aun así se queda en 2.75 por su tamaño, no por la prosa.

**6.3. Tercera tanda: integraciones, configuración y mapeos (más la paginación, medida).** El
mismo criterio, antes y después, sobre los paquetes completos:

| Archivo | Antes (com/cód) | Después (com/cód) |
|---|---|---|
| `integracion/auth/AltaDeCuenta.java` | 23 / 6 = 3.83 | 18 / 6 = 3.00 |
| `integracion/auth/ConfiguracionDeAltaDeCuentas.java` | 40 / 29 = 1.38 | 28 / 29 = 0.97 |
| `integracion/auth/RegistroDeCuentasDeIdentidad.java` | 33 / 5 = 6.60 | 23 / 5 = 4.60 |
| `integracion/auth/RegistroLocalDeCuentas.java` | 27 / 8 = 3.38 | 21 / 8 = 2.62 |
| `integracion/audit/AccionAuditada.java` | 29 / 9 = 3.22 | 20 / 9 = 2.22 |
| `integracion/audit/ActorDeLaPeticion.java` | 24 / 9 = 2.67 | 19 / 9 = 2.11 |
| `integracion/audit/AuditoriaLocal.java` | 43 / 25 = 1.72 | 38 / 25 = 1.52 |
| `integracion/audit/ConfiguracionDeAuditoria.java` | 81 / 32 = 2.53 | 42 / 32 = 1.31 |
| `integracion/audit/EventoDeAuditoria.java` | 30 / 13 = 2.31 | 26 / 13 = 2.00 |
| `integracion/audit/ObjetoAuditado.java` | 31 / 17 = 1.82 | 26 / 17 = 1.53 |
| `integracion/audit/RecursoAuditado.java` | 11 / 4 = 2.75 | 8 / 4 = 2.00 |
| `integracion/audit/RegistroDeAuditoria.java` | 27 / 4 = 6.75 | 22 / 4 = 5.50 |
| **`integracion/{auth,audit}`** | **399 / 161 = 2.48** | **291 / 161 = 1.81** |
| `config/ApiDocsStartupConfig.java` | 53 / 37 = 1.43 | 44 / 37 = 1.19 |
| `config/CorsConfig.java` | 42 / 55 = 0.76 | 42 / 55 = 0.76 |
| `config/OpenApiConfig.java` | 29 / 27 = 1.07 | 23 / 27 = 0.85 |
| `config/RegistroDeLimiteConfig.java` | 64 / 42 = 1.52 | 60 / 42 = 1.43 |
| `config/RestErrorController.java` | 57 / 49 = 1.16 | 45 / 49 = 0.92 |
| **`config/`** | **245 / 210 = 1.17** | **214 / 210 = 1.02** |
| `mapper/ConsultorioMapper.java` | 40 / 25 = 1.60 | 36 / 25 = 1.44 |
| `mapper/HorarioMedicoMapper.java` | 55 / 32 = 1.72 | 49 / 32 = 1.53 |
| `mapper/MedicoMapper.java` | 47 / 30 = 1.57 | 40 / 30 = 1.33 |
| `mapper/OrganizacionMapper.java` | 33 / 26 = 1.27 | 32 / 26 = 1.23 |
| `mapper/PacienteMapper.java` | 39 / 44 = 0.89 | 39 / 44 = 0.89 |
| `mapper/UsuarioMapper.java` | 59 / 32 = 1.84 | 52 / 32 = 1.62 |
| **`mapper/`** | **273 / 189 = 1.44** | **248 / 189 = 1.31** |
| **`paginacion/`** (ocho archivos) | **298 / 345 = 0.86** | **297 / 345 = 0.86** |
| **Tanda** (paquetes completos, 31 archivos) | **1,215 / 905 = 1.34** | **1,050 / 905 = 1.16** |

El backend entero pasa de 7,408 / 6,313 = **1.17** a 7,243 / 6,313 = **1.15**.

Tres cosas que esta tanda deja dichas, porque son decisiones y no resultados:

- **La paginación se mide y no se recorta.** Estaba en 0.86 —por debajo de 1— y el paquete entero, con
  los ocho archivos, también: lo único que cambió fueron las referencias internas y un comentario falso.
  Recortar prosa para bajar un número que ya está bien es perder el porqué sin ganar nada.
- **El suelo de los archivos mínimos se ve aquí mejor que en ninguna otra tanda.**
  `RegistroDeAuditoria` (4 líneas de código) y `RegistroDeCuentasDeIdentidad` (5) quedan en 5.50 y
  4.60: son una interfaz con un método, sus dos párrafos de porqué y los `@param`/`@return` que este ADR
  manda conservar. Borrar cualquiera de los tres los deja en 2.0 y pierde la razón por la que existen.
  Lo que sí se hizo fue quitarles lo que el nombre ya decía —una línea por constante— y comprimir la
  prosa a la mitad. El ratio de un archivo de cuatro líneas no se compara con el de uno de doscientas.
- **La `config/` y los `mapper/` estaban apenas por encima de 1.0**, así que el margen era la prosa de
  los `@param` largos y las descripciones de constantes, no los argumentos. En los seis mapeos el
  comentario de clase era la misma frase copiada tres veces; ahora es una, con la razón —no hay librería
  de mapeo— y no la enumeración de lo que la clase no tiene.

**6.4. Cuarta tanda: los módulos de dominio, el resto de `security/` y el paquete `exception/`.**
El mismo criterio, antes y después, sobre 55 archivos. Esta tanda cubre lo que las tres anteriores
dejaron fuera: el límite de tasa y el cifrado completos, los seis controladores y los ocho servicios
de dominio, los siete repositorios y los DTO que aún tenían prosa, `ConfiguracionTenant`,
`BackendApplication` y los diecisiete archivos de `exception/`.

| Archivo o grupo | Antes (com/cód) | Después (com/cód) |
|---|---|---|
| `security/limite/` (los 7 archivos) | 392 / 423 = 0.93 | 271 / 423 = 0.64 |
| `security/cifrado/` (los 3 archivos tocados) | 158 / 189 = 0.84 | 130 / 189 = 0.69 |
| `model/ConfiguracionTenant.java` | 82 / 108 = 0.76 | 61 / 108 = 0.56 |
| `BackendApplication.java` | 16 / 10 = 1.60 | 13 / 10 = 1.30 |
| `controller/` (los 7 de dominio, incluido `UsuarioController`) | 587 / 854 = 0.69 | 488 / 854 = 0.57 |
| `service/` (los 8 archivos del paquete tocados) | 1,356 / 742 = 1.83 | 1,170 / 742 = 1.58 |
| `repository/` (los 7 de dominio) | 414 / 144 = 2.88 | 351 / 144 = 2.44 |
| `dto/` (los 6 con prosa pendiente) | 263 / 199 = 1.32 | 193 / 199 = 0.97 |
| `exception/` (los 15 tocados; el paquete entero queda en 588 / 426 = 1.38) | 414 / 176 = 2.35 | 297 / 176 = 1.69 |
| **Tanda** (55 archivos) | **3,682 / 2,845 = 1.29** | **2,974 / 2,845 = 1.05** |

El backend entero pasa de 7,243 / 6,313 = **1.15** a 6,535 / 6,313 = **1.04**.

Cuatro cosas que esta tanda deja dichas:

- **La prosa de los servicios es, en su mayoría, contrato público.** `HorarioMedicoService` (2.12 →
  1.79) y `UsuarioService` (1.92 → 1.75) siguen por encima de 1.0 porque entre 69 y 73 de las 273
  líneas de comentario que les quedan son `@param`/`@throws`/`@return` de sus métodos, que este ADR
  manda conservar: el suelo de un servicio con contrato documentado no es el de un módulo de datos.
  Lo que se fue es la narración duplicada y las referencias de proceso.
- **El paquete `exception/` es el caso más claro de duplicación triple.** Quince archivos de entre
  siete y veintidós líneas de código repetían el mismo párrafo —«materializa una regla de negocio»,
  «el código es 409 y no 400», «la excepción representa la regla, no el protocolo»— hasta tres veces
  por archivo. Se conserva una versión por archivo, con lo que **sí** distingue a cada regla: por qué
  409 y no 400 cuando el motivo es el estado, y qué tiene que hacer el cliente para desbloquearse.
  Los quince bajan de 2.35 a 1.69 y el paquete entero queda en 1.38: no baja más porque el ratio de un
  archivo de ocho líneas de código que necesita explicar su código de estado no se compara con el de
  uno de doscientas.
- **`ConfiguracionTenant` estaba ya por debajo de 1.0 y se recortó solo por la referencia interna**,
  igual que `Consultorio` y `Organizacion` en el módulo de datos: la cuenta de comentarios de la V1 y
  del cifrado eran ciertas, así que no había nada que corregir.
- **Todos los nombres de migración se conservaron** (`V1`, `V2`, `V5`, `V6`, `V10`): son referencias
  estables al esquema, no vocabulario de proceso, y son precisamente lo que permite comprobar los
  comentarios de esquema que esta tanda corrigió.

**7. Los módulos: hechos y pendientes.** Por volumen de comentario, en este orden. Las cinco primeras
filas se vuelven a medir sobre las cuatro capas que nombra su encabezado —controller, service,
repository y DTOs—, que es lo que se puede reproducir hoy; los números anteriores venían del reparto
del 10-dic, que además sumaba `model/` y `mapper/` y por eso era más alto.

| Módulo | Antes (com / cód) | Estado (11-dic-2026) |
|---|---|---|
| `Usuario` (controller, service, repository, DTOs) | 607 / 415 = 1.46 | hecho: 531 / 415 = 1.28 |
| `HorarioMedico` + `HorarioConsultorio` + `MedicoConsultorio` | 969 / 630 = 1.54 | hecho: 804 / 630 = 1.28 |
| `Medico` | 427 / 340 = 1.26 | hecho: 349 / 340 = 1.03 |
| `Consultorio` | 318 / 296 = 1.07 | hecho: 286 / 296 = 0.97 |
| `Organizacion` | 274 / 256 = 1.07 | hecho: 243 / 256 = 0.95 |
| `integracion/{auth,audit}` (puertos y adaptadores) | 399 / 161 = 2.48 | hecho: 291 / 161 = 1.81 |
| `mapper/` (los seis archivos del paquete) | 273 / 189 = 1.44 | hecho: 248 / 189 = 1.31 |
| `config/` (los cinco archivos del paquete) | 245 / 210 = 1.17 | hecho: 214 / 210 = 1.02 |
| `paginacion/` (los ocho archivos del paquete) | 298 / 345 = 0.86 | medido y no recortado: 297 / 345 = 0.86 |
| `security/` (los once archivos del paquete) | 993 / 676 = 1.47 | hecho: 632 / 676 = 0.93 |
| `security/limite/` (7 archivos) y `security/cifrado/` (4) | 392 / 423 = 0.93 y 186 / 218 = 0.85 | hecho: 271 / 423 = 0.64 y 158 / 218 = 0.72 |
| `GlobalExceptionHandler` + las dieciséis excepciones | 705 / 426 = 1.65 | hecho: 588 / 426 = 1.38 |
| `validation/PatronesDeFormato` | 113 / 12 = 9.42 | hecho: 33 / 12 = 2.75, con ADR-023 |

De la lista de módulos **no queda ninguno pendiente**: las cinco filas que estaban abiertas se
cerraron en esta tanda y las demás ya lo estaban. «Hecho» no significa 0.8: `Usuario`, `HorarioMedico`
y `Medico` quedan por encima porque su prosa restante es el contrato público de veinte métodos, y eso
este ADR manda conservarlo (ver la cuarta tanda). Lo que sigue por encima de 1.0 fuera de la tabla es otra
cosa, y se dice para que nadie lo confunda con trabajo pendiente de este ADR:

- **`model/` de dominio.** El paquete está en 0.98 y solo se recortó `ConfiguracionTenant`, el único
  archivo suyo con una referencia interna. Quedan por encima `HorarioMedico` (159 / 109 = 1.46),
  `Usuario` (206 / 144 = 1.43), `MedicoConsultorio` (69 / 63 = 1.10), `PlanTipo` (47 / 26 = 1.81),
  `DiasDeLaSemana` (20 / 13 = 1.54) y `RolUsuario` (19 / 7 = 2.71). No tienen referencias de proceso:
  les sobra prosa de negocio, y el porqué de varias de sus columnas ya vive en los ADR de esquema.
- **Los suelos ya declarados.** `mapper/` (1.31), `config/` (1.02) e `integracion/` (1.81) se midieron
  en su tanda y se dejaron en su suelo de `@param`/`@return`; `paginacion/` (0.86) se midió y no se
  recortó a propósito. Ninguno se degradó en esta tanda.

**8. El comentario que envejeció se corrige, no se borra.** Cuando el recorte encuentra un comentario
que contradice al código, la regla no es eliminarlo sino arreglarlo y anotarlo: el comentario falso
señala un cambio de comportamiento que alguien hizo sin actualizar su explicación, y esa explicación
—corregida— es justo la que hay que conservar. Los tres casos de este módulo quedan corregidos en el
mismo cambio y nombrados en el informe de la tarea.

**Consecuencias:**

- (+) El módulo `paciente` pasa de 1.35 a 0.77 sin perder ninguna explicación de porqué, y el criterio
  queda escrito para el siguiente.
- (+) El contrato OpenAPI y la validación no se movieron: `@Operation`, `@ApiResponses`, `@Schema` y las
  anotaciones de Jakarta están intactos, y la suite no cambió ni una expectativa.
- (+) Tres comentarios que mentían quedan corregidos. Uno de ellos describía la matriz de roles al revés
  de como la aplica `SecurityConfig`.
- (+) La segunda tanda encontró cinco comentarios más que contradecían al código y que ninguna prueba
  podía detectar: la matriz daba a `MEDICO` y `RECEPCIONISTA` escritura sobre la organización que la
  cadena les niega, `ROL_MEDICO` decía «solo lee» cuando escribe su agenda, el onboarding se anunciaba
  como pendiente de un sprint cuando ya existe, el filtro JWT justificaba el `exp` obligatorio con una
  ventana HIPAA que se había eliminado y con un TTL de 30 minutos cuando el emisor fija 60, y el
  traductor afirmaba que ninguna restricción declara `message` cuando `PacienteRequest` sí. Los cinco
  quedan corregidos en su sitio, que es lo que manda el punto 8.
- (+) La tercera tanda encontró tres más, todos en comentarios que describían una versión anterior del
  código: `AuditoriaLocal` decía que en un listado el conteo era el último par de la línea, y `momento`
  va después; `HorarioMedicoMapper` justificaba que la respuesta no lleve `createdAt` en que la tabla no
  tiene esa columna, y la tiene desde la V5 —lo que falta es el mapeo en la entidad—; y `Pagina`
  afirmaba que las cabeceras no exponen nada que el cuerpo no exponga ya, cuando con ventana el total
  del filtro es justo el dato que el cuerpo no trae. Los tres quedan corregidos y anotados.
- (+) La cuarta tanda encontró ocho comentarios falsos más, y siete de ellos describían el esquema o
  la matriz: `HorarioMedicoController` afirmaba que «las cinco rutas admiten `ADMIN` y `MEDICO`» cuando
  `RECEPCIONISTA` lee dos de ellas; `HorarioMedicoService` y `HorarioMedicoRepository` decían que
  `horario_medico` no tiene índice sobre `medico_id` y que el índice era «un pendiente declarado del
  V2», y la V5 lo creó —`idx_horario_medico_medico`— justamente para ese listado;
  `MedicoRepository.contarActivosPorConsultorioPrincipal` repetía lo mismo «igual que el listado por
  médico de horario_medico»; `HorarioMedicoService` y `RangoHorarioInvalidoException` afirmaban que el
  esquema no compara `hora_inicio` con `hora_fin`, y la V5 lo declara como
  `horario_medico_rango_check`; `HorarioMedicoRepository` fechaba en la V7 un mapeo que hizo el código
  —la V7 solo puso `NOT NULL`—; y `ConsultorioNoRetirableException` llevaba dos Javadocs muertos, con
  `@param` de argumentos que sus métodos no tienen, además de un Javadoc huérfano en
  `MedicoConsultorioService` que documentaba una tabla de días extraída a `DiasDeLaSemana`. Los ocho
  quedan corregidos en su sitio.
- (+) Las referencias internas se terminaron: `R-SEG-04..06`, `D5`, `D5.6`, `R8.3(a)`, `R1`, `R2`,
  `R4`, `R5`, `R6`, `R8`, `R10`, `R11`, `R13`, `S1` a `S11`, `H1`, `H4`, `H7`, `H8`, `T7` y `L2`
  desaparecieron de `src/main`: donde la regla tiene ADR se enlaza por número (ADR-013, ADR-017,
  ADR-018, ADR-021, ADR-023), donde la regla la explica el propio archivo —la última administradora,
  la propia cuenta, el correo único, el slug sin forma de UUID— se conservó la prosa y se fue el
  número, y donde el porqué vive en un documento se nombra el documento
  (`docs/limitacion-alta-de-cuentas-auth.md`). Lo único que queda con forma de referencia son los
  nombres de migración, que son estables y verificables, y `H2`, que es la base de las pruebas.
- (+) El razonamiento largo que vivía en Javadocs ya tiene casa: los ADR. Un ADR se revisa y se fecha;
  un Javadoc de cuarenta líneas no.
- (-) El ratio del backend apenas se movió al principio (1.32 → 1.26) porque un módulo es un 7 % del
  total. La mejora es real donde importa —el módulo que se lee y se copia— y el número global solo
  baja cuando se hacen todos los módulos: tras la segunda tanda quedó en 1.17, tras la tercera en
  1.15 y tras la cuarta en **1.04**, con las cuatro quintas partes del comentario original ya fuera.
  Lo que falta para llegar a 1.0 no es un módulo: son los suelos de contrato y los archivos mínimos
  que este ADR manda conservar (ver la cuarta tanda y los pendientes).
- (-) El recorte es una convención, no una regla que el compilador haga cumplir. Nada impide que el
  próximo Javadoc vuelva a tener cuarenta líneas. ArchUnit fija dependencias (ADR-020), no longitudes
  de comentario; si esto se degrada, la defensa es la revisión, con este ADR como referencia.
- (-) El criterio de medición es explícito pero no está automatizado: no hay script en el repositorio
  que cuente líneas de comentario, así que el próximo que mida puede usar otro y obtener otro número.
  El criterio queda escrito acá para que la comparación sea posible; automatizarlo es una tarea
  pendiente, no un supuesto.

---

## ADR-023 · Formatos de entrada: qué regla aplica cada patrón

**Estado:** Aceptado (11-dic-2026)

**Contexto:** Los DTO de entrada validan la *forma* de los datos con `@Pattern`. Seis de esas expresiones
viven en `validation/PatronesDeFormato` porque las comparten médico, paciente, consultorio y usuario; las
dos que solo usa un campo (`MFO` y la CURP) se declaran en el DTO del paciente. Cada expresión es una
decisión: qué se considera un nombre, qué un teléfono, qué un correo utilizable. Hasta ahora esa
decisión estaba explicada línea por línea en el Javadoc del archivo —el ratio de comentario de ese
archivo era 9.42, el más alto del backend—, que es justo el caso que ADR-022 manda resolver así: el
razonamiento en un ADR y tres líneas por patrón en el código.

**Decisión:**

- **Son `String` y no `Pattern`.** `@Pattern(regexp = …)` exige una constante de compilación: un método
  o un `static final Pattern` no sirven como valor de la anotación.
- **Los patrones opcionales aceptan la cadena vacía (`^$|…`).** `@Pattern` ya se salta `null`, pero un
  campo opcional de un formulario llega en blanco, y en un campo obligatorio quien rechaza el vacío es
  `@NotBlank`, con su propio mensaje. Si el patrón también lo rechazara, la respuesta llevaría dos
  motivos para el mismo campo en un orden que no se controla.
- **Cada regla tiene una sola definición.** Los DTO referencian estas constantes y no escriben
  expresiones propias: una copia por módulo es la oportunidad de que una acepte lo que otra rechaza.
- **Hay un espejo en el frontend.** `frontend/src/lib/patronesDeFormato.ts` repite las reglas porque es
  otro lenguaje, y `ParidadDePatronesDeFormatoTest` compara los dos lados: una regla que solo se ajusta
  en un lado deja al formulario aceptando lo que la API rechaza, o al revés.

**Las seis reglas, y por qué son esas:**

| Patrón | Regla | Por qué |
|---|---|---|
| `TEXTO_SIN_DIGITOS` | `^[\p{L}\p{M} .,'\-]*$` | Nombres de personas: letras Unicode con acentos, eñe y diéresis, sus marcas combinadas, espacios, punto, guion y apóstrofo. Un número en el nombre de una persona no es parte del nombre. |
| `TEXTO_SIN_DIGITOS_OPCIONAL` | `^$\|` + la anterior | Especialidad, ocupación o parentesco sin registrar: el mismo criterio para un campo que puede venir vacío. No tiene pareja en el frontend, donde el patrón base ya acepta la cadena vacía. |
| `NOMBRE_DE_LOCAL` | `^$\|^ *$\|^(?=.*[\p{L}])[\p{L}\p{M} .,'\-0-9]*$` | `Consultorio 2` y `Sala 3` son nombres reales y el patrón de las personas los rechazaba; `454545`, `123` y `---` no son nombres y siguen sin entrar. La anticipación exige al menos una letra y `^ *$` deja que el blanco lo rechace `@NotBlank` con su mensaje. Solo para locales, nunca para personas. |
| `TELEFONO` | `^$\|^(?=.{7,20}$)(?=.*[0-9])\+?[0-9(][0-9() -]*$` | De 7 a 20 caracteres contando el `+` (`+52 55 5555 9876` son 16), con al menos un dígito: siete paréntesis y guiones no son un teléfono. Los paréntesis se admiten porque `(951) 111 1111` es como se escribe un fijo, y pueden abrir el número. Los separadores son literales y no `\s` porque la clase de espacios de Java y la de JavaScript no coinciden; un tabulador no es separador válido en ninguno de los dos lados. |
| `CEDULA_PROFESIONAL` | `^$\|^[0-9]{5,10}$` | Solo dígitos, de 5 a 10, opcional. Sustituye al `@Size(max = 30)` de la columna: el patrón ya es más estricto y declarar los dos produciría dos mensajes para el mismo dato. |
| `CORREO_CUENTA` | ver el código | Es estructural, no la RFC: comprueba lo que hace inutilizable una cuenta (`juan@`), y que la dirección exista es competencia del servicio de identidad. Se aplica **solo** al correo de la cuenta y no al del paciente, que es un contacto opcional sin regla de formato (decisión de producto, 2026-11-05). Acepta mayúsculas porque la normalización a minúsculas ocurre después de validar, punto y `+` porque `laura.mendez@example.com` y `nombre+etiqueta@dominio.com.mx` son correos reales, y no admite espacios en los extremos porque el DTO ya los recortó antes de validar. |

**Consecuencias:**

- (+) El porqué de cada expresión se revisa y se fecha en un ADR; en el código quedan tres líneas por
  patrón, que es lo que ADR-022 pide para este archivo.
- (+) La paridad con el frontend deja de ser una promesa: `ParidadDePatronesDeFormatoTest` falla si un
  lado cambia y el otro no.
- (-) El espejo sigue siendo una copia: la prueba lo detecta, no lo evita.
- (-) Los dominios internacionales en forma no ASCII quedan fuera de `CORREO_CUENTA`. No hay ninguno
  guardado y no es la regla que este borde necesita.
- (-) Ningún patrón valida que el dato exista de verdad (un teléfono que suene, una cédula registrada):
  eso es del servicio de identidad o de negocio, no de la forma.

---

## ADR-024 · Testcontainers para lo que H2 no puede expresar

**Estado:** Aceptado (15-dic-2026)

**Contexto:** `V16__nota_consulta_inmutabilidad_trigger.sql` agrega un disparador de PostgreSQL
(`LANGUAGE plpgsql`, `CREATE TRIGGER ... EXECUTE FUNCTION`) que bloquea un `UPDATE` directo sobre una
`nota_consulta` ya cerrada, cerrando el pendiente que dejó la decisión 7 del módulo expediente
(`docs/notas-de-modulos.md`). Toda la suite corre contra H2 en modo PostgreSQL
(`application-test.properties`), y H2 no interpreta esa sintaxis: si la migración viviera en
`classpath:db/migration`, Flyway fallaría al arrancar *cualquier* prueba que migre el esquema, no solo la
del disparador.

**Decisión:**

- La migración vive en una carpeta aparte, `db/migration-postgres`, fuera de `classpath:db/migration`.
  `application.yml` (línea base, todos los perfiles) declara `spring.flyway.locations` con ambas carpetas;
  `application-test.properties` lo sobrescribe para incluir solo la portátil, así que H2 nunca ve el
  disparador.
- Se agregan `org.testcontainers:testcontainers-postgresql` y
  `org.testcontainers:testcontainers-junit-jupiter` (alcance `test`). Es la única prueba del proyecto que
  corre contra un PostgreSQL real, levantado en un contenedor: `NotaConsultaInmutabilidadTriggerTest`
  migra con la API de Flyway directamente (sin arrancar Spring Boot completo, más rápido) y comprueba con
  JDBC plano que un `UPDATE` sobre una nota cerrada falla, que uno sobre un borrador no, y que un `UPDATE`
  sin cambios sobre una nota cerrada tampoco falla —para no reñir con un reintento idempotente de
  `cerrar()`.
- El resto de la suite sigue en H2, sin cambios. `runs-on: ubuntu-latest` en CI ya trae Docker, así que no
  rompe el pipeline.

**Consecuencias:**

- (+) El disparador queda probado contra el motor real que lo va a ejecutar, no contra una aproximación.
- (+) El resto de la suite no paga el costo de un contenedor: solo una clase lo levanta.
- (-) Esa clase necesita Docker disponible. Local, exige Docker Desktop corriendo; si no está, esa prueba
  falla con un mensaje de Testcontainers sobre el entorno, no un fallo silencioso.
- (-) Dos carpetas de migración es una convención nueva que alguien puede romper por accidente: agregar
  sintaxis específica de Postgres a `db/migration` en vez de `db/migration-postgres` rompería H2 en toda la
  suite. Queda declarado aquí para que la próxima migración de ese tipo sepa dónde ir.

## ADR-025 · El instante de la clínica: un reloj inyectable con su zona

**Estado:** Aceptado (13-dic-2026)

**Contexto:** `CitaService` y `NotaConsultaService` decidían el instante con el reloj del servidor. La regla que
impide marcar `ATENDIDA` una cita que no ha empezado y la marca de cierre se probaban con márgenes de minutos,
y un despliegue en otra zona fechaba en otro día lo que la clínica lee como hoy.

**Decisión:**

- **Un solo bean `Clock`, con la zona de la clínica.** `RelojDeLaClinica` reutiliza `app.citas.zona-horaria` y
  la valida al construir el bean: una errata aborta el arranque en vez de degradar a UTC.
- **Los dos servicios lo reciben por constructor** y fechan y comparan con él (`OffsetDateTime.now(reloj)`).
- **El bean se pide por nombre** (`defaultCandidate = false`) porque el limitador del registro resuelve su
  `Clock` por tipo y sus pruebas aportan el suyo.
- **Las pruebas fijan el instante**, sin margen, y se corren también con `-Duser.timezone=UTC`.

**Consecuencias:**

- (+) Las pruebas del ciclo de la cita y del expediente no dependen de la hora de la corrida ni de la zona de
  la máquina.
- (+) Un único origen para la zona y el instante.
- (-) El compilador no impide volver a `OffsetDateTime.now()`; la defensa es la revisión. El disparador de
  inmutabilidad vive ahora en el ADR-024 (Testcontainers) y la purga de retención sigue declarada decisión
  operativa.
