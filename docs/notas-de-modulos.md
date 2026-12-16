# Notas de módulos

Registro de decisiones por módulo. Cada sección responde tres preguntas: qué se
decidió, por qué, y qué queda abierto o sin verificar. Estas notas acompañan al
código; **no sustituyen la review humana ni la review externa**.

**Cómo leer los identificadores.** Donde aparece `R8.1`, `R20` o `S3` es el identificador de una regla o de una unidad en la especificación del módulo correspondiente, que no se guarda en este repositorio; se cita para que la decisión se pueda rastrear, y la frase de al lado dice qué establece.

## Estado de lectura rápida

- Módulo `organizacion`: **referencia de facto de los módulos 1-10**. Las tarjetas 01,
  02 y 03 replican su patrón y están aprobadas por Eduardo. Lo que sigue pendiente es la
  **revisión externa formal** del módulo 00 (revisión línea por línea contra su tarjeta),
  no su uso como patrón.
- La suite completa `sh ./mvnw -q test` pasó en la verificación independiente de T5
  (2026-10-12 01:20 UTC): salida real **0**, **45 tests**, 0 fallos, 0 errores y 0 omitidos.
  Esa cifra es **histórica**: la última corrida completa registrada es de **322 tests**,
  0 fallos, 0 errores, 0 omitidos (reportes Surefire del 2026-10-30). Evidencia:
  `backend/target/surefire-reports/`. `-q` no imprime `BUILD SUCCESS`; no se inventa esa línea.
- Módulo `configuracion-tenant`: alcance parcial (entidad + repositorio + tests de
  integración), replicando el patrón del módulo 00. La aceptación nativa y la review
  externa del módulo 00 siguen pendientes y NO se asumen aprobadas.
- Módulo `registro` (onboarding): alcance **COMPLETO** para la landing. Dos rutas públicas
  —`POST /api/v1/onboarding/registro-clinica` y `GET /api/v1/onboarding/planes`—, una sola
  transacción para la organización y su administrador, y las notas del módulo al final de este
  archivo. Verificación de esta tarea: backend **921 tests**, frontend **267 tests**, `build` y
  `lint` sin errores.
- Módulo `cita`: alcance **COMPLETO** en backend —seis rutas, migración `V12` y auditoría de las cuatro
  acciones del ciclo—; la interfaz sigue sobre el mock hasta que haya una tarea de adaptación aparte. La
  matriz de la tarjeta quedó alineada con el código: el médico lee su agenda y solo registra la atención.
  Verificación de esta tarea: backend **1278 tests**, 0 fallos, 0 errores, 0 omitidos. Notas al final de
  este archivo. **Corregido el 2026-12-12:** la interfaz ya no está sobre el mock —la Agenda usa las seis
  rutas del contrato, con `fechaHora` en `camelCase`—; ver la nota de la fase de frontend al final de la
  sección `cita`.
- Módulo `expediente`: alcance **COMPLETO** en backend —siete rutas, migración `V13` y auditoría de las
  siete operaciones—. La entrega es la nota de consulta de la cita; el diagnóstico, la receta y los adjuntos
  quedan fuera y el paciente todavía no puede leer su propio expediente. Última corrida completa registrada
  en `backend/target/surefire-reports/` (2026-12-11): **1392 pruebas, 100 clases, 0 fallos**. Ratio de
  comentarios del módulo: **0.34**. Notas al final de este archivo.
- Módulo `usuario` (cuentas del personal): alcance **COMPLETO** para el alta administrativa. El
  alta y la edición piden **nombre completo (obligatorio) y teléfono (opcional)**, se persisten en las
  columnas de la V10 —sin migración nueva—, `UsuarioResponse` los devuelve y la lista muestra el
  nombre con el correo como dato secundario. Las cuentas anteriores se muestran por correo, sin
  inventar un nombre. Verificación de esta tarea: backend **942 tests**, frontend **278 tests**,
  `build` y `lint` sin errores.
- Módulo `consultorio`: alcance **COMPLETO** (dominio, repositorio, DTOs, mapper,
  service, controller, tests y notas). Es el molde de los módulos 3-10. Rutas
  anidadas para colección y planas para ítem: desviación justificada de la convención de rutas del proyecto.
- Módulo `medico`: alcance **COMPLETO**. **Cierra los 3 modelos de la rama**
  (`Organizacion`, `Consultorio`, `Medico`). Misma convención de rutas. Incluye la
  primera excepción de negocio del proyecto que responde **400** y la primera
  verificación hecha **a mano contra PostgreSQL** (cascada organización→médicos).
- Fuente de verdad estructural: la tabla `organizacion` de la migración V1. La
  fuente de verdad de negocio es la tarjeta del módulo. Regla rectora:
  **Prohibido texto inventado.**

---

## organizacion

Módulo de referencia estilística (tenant dueño de los datos clínicos). Expone
`/api/v1/organizaciones` con alta, consulta, listado de activas, reemplazo y baja
lógica idempotente. La validación de entrada vive en el DTO de request; la
entidad no lleva validaciones Jakarta.

### Decisión 1 — Paquete `mapper/` nuevo con mapeo explícito y DTO reutilizado

**Contexto.** El skeleton del repo no tenía paquete `mapper/`. Se necesitaba un
único punto de traducción entre entidad y DTOs, sin librerías externas.

**Decisión.**
- Se crea `mapper/OrganizacionMapper`, clase `final` con métodos estáticos
  `aEntidad`, `aResponse` y `actualizarEntidad`.
- El mapeo cubre **exactamente los cuatro campos editables**: `nombre`, `plan`,
  `subscriptionId` y `trialHasta`. Preserva `id`, `createdAt` y `activo`, y nunca
  reactiva una organización inactiva.
- PUT es un **reemplazo total** de esos cuatro campos: un `null` en los opcionales
  (`subscriptionId`, `trialHasta`) borra el valor anterior.
- Se reutiliza el mismo record `OrganizacionRequest` para **POST y PUT**, de modo
  que la validación del cuerpo sea idéntica en ambas operaciones (evita divergencia
  de contratos entre crear y actualizar).

**Por qué.** El módulo 0 se replica en los módulos 1-10; un mapper explícito y un
DTO de entrada único hacen visible qué campos se pueden modificar y cuáles no.

### Decisión 2 — Un solo contrato de error `ErrorResponse` con 400 extendido

**Contexto.** El skeleton no tenía un handler de errores. Se necesitaba un
contrato único para evitar que cada endpoint inventara su propio formato.

**Decisión.**
- Existe **un único** cuerpo de error, `dto/response/ErrorResponse`, con los campos
  `OffsetDateTime marcaTemporal`, `int codigo`, `String error`, `String mensaje` y
  `String ruta`.
- `exception/GlobalExceptionHandler` (`@RestControllerAdvice`) traduce todas las
  excepciones conocidas a ese cuerpo: inexistente → **404**; DTO inválido → **400**.
- El **400 está extendido** a las variantes nombradas por la tarjeta: JSON mal
  formado, enum/fecha inválidos (`HttpMessageNotReadableException`) y UUID de path
  inválido (`MethodArgumentTypeMismatchException`), además de la validación de
  Bean Validation (`MethodArgumentNotValidException`).
- Los mensajes son resúmenes seguros en español: **no exponen stacktraces ni
  detalles internos del parser**.
- El resumen de validación publica el **mensaje que la restricción declara**, cuando declara uno, y
  si no el resumen por código con el nombre del campo al frente (`El campo curp es inválido`). Hoy
  ninguna restricción del proyecto declara `message`, así que ningún texto existente cambia; lo que
  cambia es que una regla de clase —que se reporta sobre el nombre de un método y no sobre un campo
  del contrato— puede explicarse en su propio idioma en lugar de publicar un identificador de Java.

**Por qué.** Un solo cuerpo de error es el contrato de referencia que los módulos
1-10 deben copiar, en lugar de reinventar formatos.

### Limitaciones declaradas del contrato de error

Documentadas, **no** resueltas. Ninguna afecta el comportamiento real de la API: las
respuestas que devuelve son las correctas y están cubiertas por tests.

1. **El «Example Value» de Swagger es el mismo para todos los errores y muestra
   siempre un 404.** `ErrorResponse` declara `example` en sus componentes (`codigo`
   `"404"`, `error` `"Not Found"`, y un `mensaje`/`ruta` que además nombran
   `Organizacion`), y como todos los status comparten el mismo esquema, Swagger UI
   reutiliza ese ejemplo también en los 400 — y también en los endpoints de
   `consultorio`. Comprobado **en vivo** el 2026-10-16:
   `GET /api/v1/organizaciones/abc/consultorios` responde **400** con
   `"error": "Bad Request"` y `"mensaje": "El parámetro 'organizacionId' tiene un
   formato inválido"`, mientras la documentación muestra el ejemplo del 404. **El
   contrato documentado (status + `description`) sí es correcto**; lo que engaña es
   solo el ejemplo autogenerado.
   **Remediación si se decide (opción B):** quitar de `ErrorResponse` los `example`
   que dependen del status y dejar solo `description`, porque **un esquema compartido
   no puede llevar un ejemplo específico de status**. Coste: un archivo, cero cambio
   de comportamiento; a cambio Swagger muestra los valores por defecto del tipo,
   menos ilustrativos pero no falsos. Si un revisor pidiera ejemplos concretos por
   status, la variante acotada es declarar los ejemplos nombrados **una sola vez** y
   referenciarlos por `ref` (una línea por status), en lugar de escribirlos en cada
   `@ApiResponse`.
2. **Una URL no mapeada no pasa por el contrato de error.** Un 404 por ruta
   inexistente —por ejemplo `/api/v1/organizaciones/{id}/consultorio` en singular, o
   cualquier path sin `@RequestMapping`— devuelve la **página por defecto de Spring
   Boot** (`Whitelabel Error Page`, con su propio formato y su propio timestamp) en
   lugar de `ErrorResponse`. Es decir: el contrato único cubre las excepciones que el
   `GlobalExceptionHandler` conoce, **no** los errores de enrutamiento. Observado en
   vivo el 2026-10-16. Remediación posible cuando se aborde el endurecimiento
   (mapear `NoHandlerFoundException` o un `ErrorController` propio); **no** se
   implementa ahora.
   **Corrección (2026-10-29):** la remediación se implementó (`config/RestErrorController`,
   commit `b55e3b7`). Lo que pasa hoy, verificado por test: una ruta inexistente **sin**
   token responde `401` con `ErrorResponse` —la autenticación va antes del enrutado— y
   **con** token válido responde `404` con el mismo contrato; ver
   `ErrorYPreflightRealTest.unaRutaInexistenteSinTokenResponde401` y
   `unaRutaInexistenteConTokenResponde404ConElContrato`. La página de error del framework
   ya no aparece en ningún caso. Lo que el `GlobalExceptionHandler` sigue sin cubrir son
   las excepciones que no conoce, como antes.

### Decisión 3 — `SecurityConfig` abierto y sin estado: temporal, NO de producción

**Contexto.** El filtro JWT y el RBAC están fuera de alcance en esta fase (R8.1).

**Decisión.**
- Se autoriza **únicamente** `security/SecurityConfig.java` como excepción mínima
  de comprobación: `@Configuration @EnableWebSecurity` con
  `authorizeHttpRequests(anyRequest().permitAll())`, `csrf(disable)` y
  `sessionManagement(STATELESS)`, más el Javadoc obligatorio dictado por R8.1bis.
- Los tests de controller importan la clase explícitamente
  (`@Import(SecurityConfig.class)`).
- **No es seguridad de producción ni aislamiento entre tenants.** Los endpoints
  quedan abiertos a propósito.
- Dirección ya decidida para el sprint de seguridad (R8.2, no reabrir): el backend
  **solo valida** tokens RS256 emitidos por el AuthService de InToGlobe con la clave
  pública `AUTH_PUBLIC_KEY`; **nunca** genera tokens ni hashea contraseñas.
  `tenantId` y `role` se extraen de los claims y viven en el `SecurityContext`. No
  existe legado HS256 en este repo.

**Por qué.** Dejar la excepción mínima documentada evita que un módulo futuro
interprete los endpoints abiertos como el modelo de seguridad definitivo.

### Decisión 4 — Deuda de seguridad temporal documentada (`permitAll`)

**Contexto.** R8.1bis (versión final) mantiene `permitAll()` siempre para que
Eduardo pueda verificar Swagger a mano en local; el filtro JWT/RBAC sigue fuera de
alcance en esta fase.

**Decisión (texto dictado).**
> Seguridad temporal: permitAll() en SecurityConfig con deuda documentada. Sprint 1 (RS256) resuelve antes de prod. Pipeline de CI/CD (futuro) debe fallar si detecta permitAll() en rama main/prod.

- La razón de esta apertura es la **verificación manual de Swagger por Eduardo**,
  **no** una garantía de seguridad ni aislamiento entre tenants.
- `SecurityConfig` lleva el Javadoc obligatorio de R8.1bis con la advertencia corta
  y el texto completo, incluido que el Sprint 1 reemplaza la cadena abierta y que el
  backend solo validará tokens del AuthService InToGlobe.
- El **pipeline de CI/CD es trabajo FUTURO y NO está implementado**: hoy ninguna
  compuerta falla al detectar `permitAll()` en `main`/`prod`.

**Por qué.** Documentar la deuda evita que los módulos 1-10 copien la apertura como
si fuera el modelo de seguridad definitivo.

**Hallazgo nativo abierto — review NO aprobada.** La review nativa reportó un
hallazgo **CRÍTICO** de mutaciones anónimas de organizaciones
(`security/SecurityConfig.java:28`: create/replace/deactivate sin autenticación) y su
veredicto fue `correction_required`, **NO aprobado**. Esta decisión es documentación
autorizada por el humano: **no corrige el hallazgo ni hace desaparecer la
vulnerabilidad**, y no debe leerse como aprobación de seguridad. La disposición del
hallazgo sigue pendiente.

### Corrección (2026-10-29) — el sprint de seguridad invalidó esta sección

El registro de arriba es el del módulo 00 y **no se reescribe**. Lo que cambió después,
verificado en el árbol:

- **`SecurityConfig` ya no está abierto.** No existe `anyRequest().permitAll()`: la cadena
  termina en `DenyByDefaultAuthorizationManager`, aplica la matriz por rol y el
  `tenantId` del token es la autoridad del tenant (commits `c74d347`, `fa60195`,
  `b55e3b7`; ADR-013).
- **El hallazgo `permitall-tenant-mutations` quedó cerrado con código**, no con
  documentación: las quince operaciones exigen token (`CadenaDeFiltrosCerradaTest`), la
  matriz y el aislamiento se ejercitan por celda (`AislamientoYMatrizRbacTest`) y el
  `401`/`403`/`404` sale con el contrato `ErrorResponse`.
- **El pipeline de CI/CD ya existe** (commit `fe17340`): `.github/workflows/test.yml`
  corre `sh scripts/verificar-seguridad.sh` antes de compilar y falla si reaparece un
  `permitAll()` no declarado. La afirmación «es trabajo FUTURO y NO está implementado»
  correspondía al momento del módulo 00.
- **La duda R8.3(a) quedó resuelta:** `GET /api/v1/organizaciones` devuelve solo la
  organización del token, no un listado global (`AislamientoYMatrizRbacTest`,
  «GET /organizaciones devuelve exactamente la organización del token»). La hipótesis de
  esta sección se cumplió para el listado; el alta de organizaciones quedó **bloqueada
  con `403` para todos** hasta que exista el flujo de onboarding (ADR-013).
- Los `[ ]` del checklist de abajo describen el estado del módulo 00 y ya no aplican: se
  conservan como registro, no se borran.

### Duda abierta

> **R8.3(a) — ¿Cómo filtrará `listarActivas` por tenant cuando llegue el JWT?**

Las demás operaciones ya tendrán `tenantId` en el `SecurityContext`; el listado
global es el caso a resolver. Hipótesis registrada (pendiente de confirmar, **no
decidida**): para roles MEDICO/PACIENTE el tenant es la organización
(`tenantId == organizacion.id`) y listar se convierte en `buscarPorId(tenantId)`,
quedando el listado global solo para ADMIN. Se resolverá al implementar la
seguridad; no se inventan reglas ahora.

**Contexto de roadmap (no es respuesta a la duda).** R8.3 también menciona la
matriz RBAC de los endpoints (sección b) y si el alta de tenants pasará por este controller
o por un `OnboardingService` dedicado (sección c, Sprint 2). Se documentan solo como
contexto de roadmap: **no están respondidas aquí** y no se inventan reglas para
ellas.

### Alcance y archivos protegidos

| Área | Estado |
|------|--------|
| `src/main/resources/db/migration/**` (V1) | Congelado, sin cambios |
| `src/main/java/com/intoglobe/clinicas/config/**` y su `.gitkeep` | Congelado, sin cambios |
| `security/` salvo `SecurityConfig.java`, incluido `security/.gitkeep` | Congelado, sin cambios |
| `application.properties`, `application-test.properties` | Preservados en el módulo 00. **Corregido el 2026-10-29:** `application-test.properties` se movió de `src/main/resources` a `src/test/resources` para que el perfil de pruebas no viaje en el artefacto (ADR-009, ver «Sprint de seguridad» al final) |
| `BackendApplicationTests` y bootstrap | Sin cambios |
| `pom.xml` | Solo la dependencia de test autorizada; el resto congelado |
| `.gitkeep` de paquetes que ganaron archivos reales | Eliminados (controller, dto/request, dto/response, exception, model, repository, service) |

**Dependencia agregada (única autorizada).**
`org.springframework.boot:spring-boot-starter-data-jpa-test`, `scope=test`, **sin
versión** (la gestiona el BOM). Ninguna otra dependencia fue tocada.

### Límites de verificación

- **Suite completa verificada en T5:** salida 0; reportes actuales de contexto (1),
  controller (21), repositorio (10) y service (13), todos con 0 fallos, 0 errores y
  0 omitidos. La evidencia real de `echo $?` y las líneas Surefire está en
  `backend/target/organizacion-verificacion.txt`; RED/GREEN enfocado en la tarjeta
  de la tarea del módulo (documento de trabajo local, no versionado).
- **No se declara una línea `BUILD SUCCESS` no observada**: `-q` la suprimió.
- Los tests de repositorio cursan sobre H2 en modo PostgreSQL. **H2 no es prueba
  suficiente para PostgreSQL**: la validación con la base real queda pendiente.
- Nota técnica (T2): `hashCode()` se calcula desde `Organizacion.class` y no desde
  `id`, de modo que el hash permanece estable al asignar el UUID. Así la entidad no
  se corrompe ni se pierde dentro de colecciones basadas en hash (por ejemplo
  `HashSet`) al pasar de transitoria a persistida. `equals` sigue comparando solo el
  `id`.

### Checklist de lectura

- [ ] Confirmé que la sección tiene **4 decisiones** y **1 duda**.
- [ ] Confirmé que la duda (tenant en `listarActivas`) queda abierta, con hipótesis
      marcada como tal.
- [ ] Confirmé que `SecurityConfig` se declara temporal y no de producción.
- [ ] Confirmé que el pipeline CI/CD que debe fallar ante `permitAll()` es futuro y
      **NO está implementado**.
- [ ] Confirmé que el hallazgo nativo **CRÍTICO** sigue sin resolver y la review
      **NO está aprobada**: documentar no es corregir.
- [ ] Confirmé que no hay conteos de tests ni éxito de suite completa inventados.

### Nota (2026-11-17) — el nombre de la organización en la cabecera

- **Celda nueva en la matriz:** `GET /api/v1/organizaciones/{id}` admite `ADMIN`, `MEDICO` y
  `RECEPCIONISTA` (S3). La colección `GET /api/v1/organizaciones` sigue siendo solo de `ADMIN` y
  `PACIENTE` queda fuera de ambas. La segunda mitad de «propio tenant» no cambia para nadie:
  `GET`, `PUT` y `DELETE` por id exigen que el id del path sea el del claim y responden `403`
  **sin consultar la base**, también para `ADMIN` (S4, D5). La garantía vive en
  `OrganizacionService.exigirOrganizacionDelTenant`, no solo en una clase auxiliar: el javadoc que
  la atribuía a `TenantAccessGuard` se corrigió porque describía una comprobación que el servicio
  no hacía.
- **El nombre no viaja en el token:** el token es un artefacto de autorización, no de
  presentación (L2). Por eso la sesión pide la organización de su tenant una sola vez al iniciar
  y guarda el `nombre` en el estado junto al `tenantSlug`, que sigue siendo el identificador. Si la
  consulta falla o el rol no tiene la celda —`PACIENTE` recibe `403`—, la cabecera cae al
  identificador del tenant: nunca a un nombre inventado ni a un espacio vacío (S1, S5).

---

## configuracion-tenant

Módulo 01 en **alcance parcial** por decisión de alcance: entidad, repositorio y tests de
integración. **No** hay DTO, mapper, service ni controller: leer las API keys por
organización pertenece a un sprint distinto. La tabla no tiene `activo` ni
`updated_at`, así que el módulo no define borrado lógico ni auditoría de modificación.

### Decisión 1 — Relación 1-1 unidireccional y obligatoria con `organizacion`

**Contexto.** El plan sección 6 pide practicar `@OneToOne` «opcional», pero V1 declara
`organizacion_id UUID NOT NULL` con `UNIQUE` y `FOREIGN KEY ... ON DELETE CASCADE`.

**Decisión.**
- `@OneToOne(fetch = FetchType.LAZY, optional = false)` con
  `@JoinColumn(name = "organizacion_id", nullable = false, unique = true)`.
- La relación vive **solo** en `ConfiguracionTenant`: `Organizacion` no recibe
  colección, ni getter inverso, ni ningún otro cambio.
- La palabra «opcional» del plan se interpreta como **ausencia de navegación
  inversa**, no como relación nullable: la columna es NOT NULL y el mapeo la espeja.

**Por qué.** Una relación unidireccional mantiene acotado el grafo de entidades, y
`LAZY` evita cargar la organización cuando solo se necesita su configuración.

**Corrección registrada.** La verificación independiente detectó que el test de `LAZY`
era vacuo: `Hibernate.isInitialized(null)` devuelve `false`, así que pasaba aunque la
asociación fuera nula. Ahora el test afirma primero que la asociación existe y recién
después que está sin inicializar. Los módulos 2-10 deben copiar esa forma.

### Decisión 2 — Las API keys son datos sensibles

**Contexto.** Las cuatro columnas (`notif_api_key`, `storage_api_key`,
`payment_api_key`, `audit_api_key`) son `TEXT` **nullable**, sin formato ni longitud
declarados en V1.

**Decisión.**
- Mapean a `String` nullable, sin `length` y **sin validaciones Jakarta** en la
  entidad: no se inventan reglas (obligatoriedad, formato, longitud) que V1 no declara.
- `toString()` **no expone ninguna de las cuatro**, ni total ni parcialmente.
  Filtrarlas a un log sería un incidente de seguridad.
- Sus getters existen porque el sprint que consuma las credenciales los necesitará;
  hoy nadie las lee.

**Por qué.** Este módulo es el molde de los módulos 2-10: si aquí una credencial se
filtra en `toString()`, el error se replica diez veces.

### Decisión 3 — Dos constructores de negocio, sin setters ni reflexión

**Contexto.** El módulo 00 ya sentó que la entidad no lleva setters ni validaciones.
Sin setters, los tests solo podían poblar las columnas con `ReflectionTestUtils`, es
decir manipulando campos privados.

**Decisión.**
- `protected ConfiguracionTenant()` (requerido por JPA) y **dos** constructores de
  negocio: `ConfiguracionTenant(Organizacion)` para el alta de un tenant que todavía
  no tiene credenciales, y el de payload completo
  `ConfiguracionTenant(Organizacion, notifApiKey, storageApiKey, paymentApiKey,
  auditApiKey, whatsappConectado, whatsappNumero)`.
- **Prohibido** añadir setters o métodos de dominio de escritura, y **prohibido**
  poblar la entidad por reflexión en los tests.
- El inicializador `whatsappConectado = false` se conserva: es lo que cubre el
  constructor de un argumento.

**Por qué.** Sin una vía legítima de poblar sus columnas, la entidad no es usable ni
testeable sin trampas. El precedente está en el módulo 00, cuyo constructor de
negocio ya incluía el campo opcional `subscriptionId`. Este ajuste se aplicó el
2026-10-14 con aprobación humana explícita (la tarjeta del módulo 01, regla R10).

### Duda abierta

> **(a) ¿`Organizacion` deberá exponer `getConfiguracionTenant()`** cuando exista el
> sprint que lea las API keys? Hoy la relación es unidireccional por decisión, no por
> olvido. **Sin decidir.**

Contexto de roadmap que este módulo **no** responde y para el que no se inventan reglas:
- **(b) Lectura y rotación de las API keys:** no se define si serán cacheables, si se
  rotan, ni si se cifran en reposo. Hoy se guardan tal como llegan.
- **(c) Alta por defecto:** ¿toda organización nueva debería tener su fila de
  `configuracion_tenant` creada automáticamente (trigger, listener o servicio de
  onboarding)? La FK/UNIQUE actual no lo exige.

### Limitación declarada (no se parchea con un test artificial)

El assert de que `whatsappConectado` nace en `false` **no discrimina** el inicializador
de campo: un `boolean` primitivo ya vale `false` sin inicializador, así que el test
pasaría igual si se borrara `= false`. La distinción no es observable en Java. El
inicializador existe porque espeja el `DEFAULT FALSE` de V1 y queda verificado por
lectura de código; se deja registrado en lugar de escribir un test teatral. El assert
de `isNotNull()` sobre la asociación sí se agregó porque ahí el falso verde era real.

### Alcance y archivos protegidos

| Área | Estado |
|------|--------|
| `src/main/resources/db/migration/**` (V1) | Congelado, sin cambios |
| `model/Organizacion.java`, `model/PlanTipo.java` | Sin cambios |
| `security/**`, incluido `SecurityConfig.java` | Sin cambios: el módulo 01 no toca seguridad |
| `config/**` y su `.gitkeep` | Congelado, sin cambios |
| `pom.xml` | Sin cambios: no hizo falta ninguna dependencia nueva |
| `application*.properties` | Sin cambios |
| `docs/notas-de-modulos.md` | Única edición de documentación del módulo |
| `.gitattributes` (raíz) | Unidad S0: normalización de finales de línea |

### Límites de verificación

- Suite completa: `sh ./mvnw -q test` con salida **0**; **54 tests** con 0 fallos, 0
  errores y 0 omitidos (el test nuevo aporta 9). `-q` **no** imprime `BUILD SUCCESS`:
  no se inventa esa línea.
- Verificación independiente: 13/13 comprobaciones en la primera ronda y 6/6 tras
  corregir el test vacuo de `LAZY`.
- Los tests cursan sobre **H2 en modo PostgreSQL**. H2 **no** prueba PostgreSQL: la
  validación contra la base real queda pendiente.
- El UNIQUE de `organizacion_id` se afirma como `DataIntegrityViolationException` a
  través del repositorio (`saveAndFlush`), no con la excepción cruda de Hibernate: así
  se valida la traducción de Spring en lugar del texto del mensaje, que cambia entre
  versiones.

### Estado nativo del módulo

El módulo 01 **no tiene review nativa aprobada**. La compuerta se abrió sobre la rama
completa (`review-4d13340da30650d0`, tier `high`, 30 archivos / 2831 líneas) y su
ejecución quedó bloqueada por indisponibilidad (429) del proveedor del modelo. El
interruptor de RDD se apagó a nivel de clone por decisión de Eduardo, hasta cerrar la
fase de seguridad del backend. **Tests verdes no equivalen a review aprobada.**

### Checklist de lectura

- [ ] Confirmé que la sección tiene **3 decisiones** y **1 duda**.
- [ ] Confirmé que la duda queda abierta y que (b) y (c) son contexto de roadmap, no respuestas.
- [ ] Confirmé que `toString()` no expone ninguna de las cuatro API keys.
- [ ] Confirmé que el ajuste de constructores se hizo con aprobación humana, no por cuenta propia.
- [ ] Confirmé que la limitación del default de WhatsApp está declarada, no maquillada.
- [ ] Confirmé que no hay conteos de tests ni éxito de suite inventados.
- [ ] Confirmé que este módulo **no** tiene review nativa aprobada.

---

## consultorio

Módulo 02 con alcance **COMPLETO**: dominio, repositorio, tests de
integración, DTOs, mapper, service, tests unitarios, controller, tests MVC y estas
notas. Es el molde de los módulos 3-10.

Expone seis endpoints bajo `/api/v1`:

| Método | Ruta | Respuesta |
|---|---|---|
| `POST` | `/api/v1/organizaciones/{organizacionId}/consultorios` | 201 + `Location` |
| `GET` | `/api/v1/organizaciones/{organizacionId}/consultorios` | 200 (solo activos, por nombre; `?incluirInactivos=true` agrega los dados de baja) |
| `GET` | `/api/v1/consultorios/{id}` | 200 |
| `PUT` | `/api/v1/consultorios/{id}` | 200 |
| `DELETE` | `/api/v1/consultorios/{id}` | 204 (baja lógica, idempotente) |
| `POST` | `/api/v1/consultorios/{id}/activar` | 204 (reactivación, idempotente) |

La reactivación es solo de `ADMIN`, como el resto de las escrituras de consultorio, y un
identificador de otra organización responde `404` igual que uno inexistente: la consulta va
acotada por el tenant. [Probada: `ConsultorioServiceTest` (reactiva y repite sin error),
`ConsultorioControllerTest` (204 sin cuerpo, 404), `AislamientoYMatrizRbacTest` (celda de
`ADMIN` y las tres denegadas).]

### Decisión 1 — La baja es lógica porque las FK la obligan

**Contexto.** V1 declara `activo BOOLEAN DEFAULT TRUE NOT NULL` y además:
`medico.consultorio_id UUID NOT NULL → REFERENCES consultorio (id)` **sin
`ON DELETE`**, y lo mismo `cita.consultorio_id`.

**Decisión.** `desactivar()` pone `activo = false`, es idempotente, y **no se expone
ningún borrado físico**. `DELETE` responde 204.

**Por qué.** No es preferencia estética: un `DELETE` físico de un consultorio con
médicos o citas **fallaría con violación de FK**, porque la ausencia de `ON DELETE`
significa `NO ACTION`. La baja lógica es la única opción viable y además preserva la
lectura histórica de las citas y los médicos que lo referencian.

La otra mitad de esa decisión es `activar()`: si la baja existe para poder recuperar el
registro, la vuelta tiene que existir. Es idempotente, conserva a los médicos y el historial de
citas que referencian al consultorio, y no toca ninguna cuenta de usuario. El caso que la motivó
es el consultorio dado de baja por una refacción. [Probada: `ConsultorioServiceTest` y
`ConsultorioControllerTest`.]

**La reactivación necesita puerta de entrada (S8).** El listado por omisión sigue devolviendo solo
activos, que es su contrato; `GET /organizaciones/{id}/consultorios?incluirInactivos=true` agrega
los dados de baja con el mismo orden por nombre, y `ConsultoriosPage` lo pide así. Sin ese
parámetro el consultorio recién desactivado desaparecía de la tabla y no quedaba dónde pulsar
«Reactivar»: la operación estaba construida pero era inalcanzable. La fila inactiva se distingue
con su badge de estado y ofrece «Reactivar» en lugar de «Desactivar» (S9). [Probada:
`ConsultorioRepositoryTest` (la consulta con bajas incluye al inactivo y no cruza organización),
`ConsultorioServiceTest`, `ConsultorioControllerTest` (el parámetro ausente equivale a `false`),
`ConsultoriosPage.reactivar.test.tsx` (la pantalla pide el listado con el parámetro y la fila
inactiva trae su botón) y `AislamientoYMatrizRbacTest` (de punta a punta contra la base).]

### Decisión 1.1 — La baja no deja a un médico activo sin consultorio principal (S6)

**Contexto.** `medico.consultorio_id` es la referencia por defecto de la agenda y de las citas de
un médico. `desactivar()` no comprobaba nada, así que se podía dar de baja el consultorio
principal de una médica activa: su fila seguía diciendo «activo» mientras la agenda apuntaba a
una sala cerrada. El estado era alcanzable **sin tocar la reactivación**.

**Decisión.** `desactivar` cuenta los médicos activos que tienen el consultorio como principal
(`MedicoRepository#contarActivosPorConsultorioPrincipal`, acotado por organización) y, si hay
alguno, responde **409** con `ConsultorioPrincipalConMedicoActivoException`. El mensaje nombra el
motivo y el camino: dar de baja primero al médico. Si el único médico que lo tiene como principal
está inactivo, la baja se permite.

**Por qué 409 y no 400.** La petición está bien formada y el consultorio existe; lo que choca es el
estado del médico. Y por qué no se permite igual: la baja lógica dice «el consultorio deja de
estar disponible», no «el médico activo se queda sin lugar donde atender». La invariante completa
—un médico activo tiene un consultorio principal activo— se cierra con la otra puerta en
`medico` (S7). [Probada: `ConsultorioServiceTest` (bloqueado y permitido),
`ConsultorioControllerTest` (409 con `ErrorResponse`) y `AislamientoYMatrizRbacTest` (las dos
puertas de extremo a extremo contra la base).]

*Precisión de evidencia:* esa consecuencia se **deriva** de la FK de V1 y **no se
ejercitó** con un test, porque `medico` y `cita` todavía no tienen entidades en el
repositorio. El único comportamiento de FK que sí está probado es el inverso:
eliminar la organización borra sus consultorios por el `ON DELETE CASCADE` (caso 9 del
test de repositorio).

### Decisión 2 — `ConsultorioResponse` plano, sin anidar la organización

**Decisión.** La respuesta lleva `organizacionId` (UUID) y **no** la entidad
`Organizacion`.

**Por qué.** Evita depender del `LAZY` durante la serialización —serializar la
asociación dispararía una consulta o un `LazyInitializationException` fuera de
transacción— y no expone la organización completa a quien consulta un consultorio.

**Nota verificada.** El mapper obtiene el identificador con
`getOrganizacion().getId()`. Un test dedicado afirma que **esa lectura no inicializa el
proxy** (`Hibernate.isInitialized(...)` sigue en `false` después del `getId()`), así
que el listado no incurre en N+1. La ausencia de consultas a `organizacion` en ese caso
se reportó con atribución por testcase del XML de Surefire: la **aserción del test es
la evidencia primaria** y el conteo de SQL la corroboración. Si en el futuro el listado se vuelve caliente, la
optimización es una proyección DTO en el repositorio.

### Decisión 3 — `organizacionId` no es un campo del DTO: la inmutabilidad es estructural

**Contexto.** Un consultorio no puede cambiar de organización: sus médicos y citas
quedarían huérfanos.

**Decisión.** `ConsultorioRequest` tiene exactamente tres campos (`nombre`,
`direccion`, `telefono`). La organización **no viaja en el cuerpo**: llega por el
path en la creación y no existe en la actualización. Un único DTO sirve para POST y
PUT.

**Por qué.** Al no existir el campo no existe el caso de discrepancia: no hace falta
un 400 específico, ni ignorar un valor en silencio, ni un DTO separado para el PUT.
La prohibición es *estructural* en lugar de una validación. Y preserva la decisión
del módulo 00 de no diversificar la validación entre crear y actualizar.

*Nota de proceso:* esta decisión no se eligió entre opciones, **se disolvió** al
confirmar la ruta anidada para las colecciones. Las tres alternativas barajadas (400
al discrepar, ignorar en silencio, DTO separado) quedaron descartadas por
innecesarias.

### Decisión 4 — El listado anidado responde 404 si el padre no existe, y la creación también

**Contexto.** Al adoptar rutas anidadas para las colecciones, la validez del padre
pasa a ser parte de la dirección.

**Decisión.** `GET /api/v1/organizaciones/{organizacionId}/consultorios` con un
`organizacionId` inexistente responde **404** (no `200 []`); con una organización
existente y sin consultorios responde `200 []`. **Extensión:** el `POST` con
organización inexistente también responde **404**.

**Por qué.** Un `200` vacío ante un id mal escrito oculta un error del cliente. Y en
la creación hay un motivo obligatorio: sin la comprobación, la FK rechazaría el
`INSERT`, `DataIntegrityViolationException` **no está mapeada** en
`GlobalExceptionHandler`, y el cliente recibiría un **500** en lugar de un 404. Un
`organizacionId` **malformado** sigue siendo 400.

**Costo aceptado.** `ConsultorioService` depende de `OrganizacionRepository`
(`existsById` al listar; `findById` al crear, que además aporta la entidad que el
mapper necesita, así que ahí no es una consulta extra).

### Decisión 5 — Nombre y teléfono con formato; la dirección queda libre

**Decisión.** `ConsultorioRequest` valida el **nombre** (obligatorio; admite letras, espacios,
punto, guion, apóstrofo y **dígitos**, siempre que tenga al menos una letra) y el **teléfono**
(7 a 20 caracteres, con al menos un dígito, `+` inicial opcional y espacios, guiones o paréntesis
como separadores) con los patrones compartidos de `validation/PatronesDeFormato`, los mismos de
médico y paciente: una sola definición por regla y su espejo en
`frontend/src/lib/patronesDeFormato.ts`. La **dirección no lleva regla de caracteres**; solo el
límite que declare su columna.

Los dígitos en el nombre del consultorio son deliberados: `Consultorio 2` y `Sala 3` son nombres
reales de una clínica, y la regla de los nombres de persona —sin dígitos— los rechazaba. Lo que se
exige es al menos una letra, así que `454545` sigue afuera. Los nombres de médico y de paciente
conservan la regla estricta: un número no es parte del nombre de nadie.

**Por qué.** El formulario aceptó y guardó el consultorio `454545` con teléfono `btsbtbrb4554545`.
El nombre y el teléfono sí son datos de formato reconocible y se pueden rechazar en el borde. La
dirección no: `Calle 5 de Mayo 12-B` es una dirección y `454545` no lo es, pero distinguirlas exige
un servicio de direcciones y no una expresión regular, así que aplicarle el alfabeto del nombre
rechazaría direcciones reales sin detectar la falsa.

**Deuda declarada.** `454545` como dirección **sigue entrando** (tiene su test, `crear_shouldReturn201_whenDireccionIsOnlyDigits`).
No es un olvido: validar direcciones de verdad está fuera de alcance, y se registra aquí en vez de
fingir que un patrón lo resuelve. Lo que sí queda cerrado es que ese consultorio no se pueda
**guardar** con nombre `454545` ni con el teléfono con letras, que es lo que la captura mostraba.
La pantalla valida las dos reglas antes de enviar y muestra el mensaje del backend cuando rechaza
por algo que solo él conoce.

### Desviaciones deliberadas respecto del plan

- **Reparto en unidades.** La tarjeta define 3 unidades; el módulo se commitea en **4**.
  Se separó `test(consultorio): el proxy LAZY no se inicializa al leer el id` porque el
  test que cierra ese invariante es de **integración** (vive en
  `ConsultorioRepositoryTest`, archivo de la unidad de dominio) y no encajaba en el
  mensaje `contratos y servicio con tests unitarios`. Separarlo mantiene cada unidad con
  un propósito único y deja el invariante visible en el historial. El caso está
  sancionado por sección 6, dentro del «mínimo 3» que exige el repositorio.
- **Convención de rutas del proyecto:** `@RequestMapping("/api/v1/<recurso>")`. Este módulo usa **dos
  rutas base**: la colección cuelga de la organización y el ítem va plano. Se adoptó
  ADR-005 (*recursos anidados con ID*) porque el tenant es contexto real de la
  colección, porque deja el `organizacionId` del path como el lugar natural para
  validar el `tenantId` del token cuando llegue el JWT (una comprobación por request
  en lugar de un query param falsificable) y porque decidirlo **antes de que exista un
  consumidor** evita necesitar `/api/v2` después.
- **Convención de consultas del proyecto:** el `@Query` del repositorio no lleva `ORDER BY`. Aquí sí lo
  lleva, porque sección 3 de la tarjeta exige «ordenados por nombre» y el caso 4 de sección 6 lo
  afirma. El snippet del plan ilustra la regla (nombre en español + `@Query`
  explícito, sin name-derivation), no el texto exacto de la consulta; el módulo 00 ya
  ordena.

### Duda abierta

> **¿De dónde sale `organizacionId` cuando llegue el JWT?**

Hoy llega por el path. Es la continuación de R8.3(a) del módulo 00. Hipótesis
registrada como tal, **no decidida**: con JWT, el `tenantId` del claim reemplaza al
parámetro para roles MEDICO/PACIENTE (el tenant ES la organización) y el parámetro
queda solo para ADMIN. No se inventan reglas ahora.

**Corrección (2026-10-29):** la hipótesis se confirmó y está implementada. El
`tenantId` del claim es la autoridad; el `{organizacionId}` del path solo se acepta si
coincide con el claim —**sin excepción de rol**— y, si no coincide, responde `403`
(`TenantAccessGuard`, ADR-013). Las lecturas por id se filtran por organización en el
`WHERE` y un recurso de otro tenant da `404`, no `403`.

### Riesgos declarados (documentarlos no los resuelve)

1. **El `POST` no es idempotente y V1 no tiene unicidad que lo frene.** No hay
   `UNIQUE` sobre `nombre` ni sobre `(organizacion_id, nombre)`, así que un reintento
   del cliente por un timeout **crea un consultorio duplicado en silencio**. Salidas
   conocidas: encabezado `Idempotency-Key` respaldado por tabla, o unicidad por clave
   natural. Decisión de fase posterior. Aplica también a `organizacion`, `medico`,
   `paciente`, `cita`, `pago`, `adjunto` y `notificacion`.
2. **`direccion` es `TEXT` sin límite.** El DTO no la acota a propósito (V1 no declara
   límite y fijar uno sería inventar una regla), así que acepta entrada de tamaño
   arbitrario: punto para la fase de endurecimiento. Se evaluaron rangos de referencia
   (~150/250 caracteres, normativa fiscal mexicana) y se descartaron por ahora;
   quedaría para una normalización futura de la tabla.
3. **`organizacion_id` viaja en cada `UPDATE`.** Hibernate incluye la columna porque
   está mapeada, aunque el atributo Java nunca se reasigne. Se evaluó
   `@JoinColumn(..., updatable = false)` y **se descartó**: haría que un cambio
   indebido de organización se **ignore en silencio** (divergencia memoria↔base sin
   error), mientras que sin la anotación el cambio **falla de forma visible** y lo
   frenan la regla de dominio y el review. El valor escrito es el mismo que ya tenía:
   cero efecto sobre los datos.
4. **Una aserción del test unitario es tautológica.** En
   `actualizar_shouldReplaceEditableFieldsAndPreserveImmutableOnes`, las comprobaciones
   de `id` y `createdAt` comparan un valor stubbeado consigo mismo, así que no prueban
   esa inmutabilidad a nivel de valor. Se deja declarado y **no** se corrigió porque la
   aserción no es incorrecta sino redundante: la cobertura real está en el test de
   repositorio (caso 6, con persistencia real y estado releído) y la inmutabilidad es
   además estructural (la entidad no tiene setters).

### Alcance y archivos protegidos

| Área | Estado |
|------|--------|
| `src/main/resources/db/migration/**` (V1) | Congelado, sin cambios |
| `model/Organizacion.java`, `model/PlanTipo.java`, `model/ConfiguracionTenant.java` | Sin cambios |
| `security/**`, incluido `SecurityConfig.java` | Sin cambios: el módulo 02 no toca seguridad |
| `config/**` y su `.gitkeep` | Congelado, sin cambios |
| `ErrorResponse`, `GlobalExceptionHandler`, `ResourceNotFoundException` | **Reutilizados** sin editar: contrato de error único |
| `pom.xml` | Sin cambios: no hizo falta ninguna dependencia nueva |
| `application*.properties` | Sin cambios |

### Límites de verificación

- Suite completa: `sh ./mvnw -q test` con salida **0**; **94 tests** con 0 fallos, 0
  errores y 0 omitidos (15 de controller, 13 de service, 12 de repositorio del módulo
  —40 en total— más los **54 previos** de los módulos 00 y 01: 1 de contexto + 21 de
  controller de organizacion + 9 de configuracion-tenant + 10 de repositorio de
  organizacion + 13 de service de organizacion). `-q` **no** imprime `BUILD SUCCESS`:
  no se inventa esa línea.
- Los tests cursan sobre **H2 en modo PostgreSQL**. H2 **no** prueba PostgreSQL: la
  validación contra la base real queda pendiente.
- La violación de FK se afirma como `DataIntegrityViolationException` **a través del
  repositorio** (`saveAndFlush`), y la violación la produce el motor (`SQLSTATE 23506`),
  no una validación previa de Hibernate.
- Commits del módulo, en orden: dominio y repositorio; contratos y servicio;
  invariante del proxy; API REST y estas notas.

### Estado nativo del módulo

El módulo 02 **no tiene review nativa aprobada**. RDD quedó apagado a nivel de clone
por decisión de Eduardo, tras el bloqueo por indisponibilidad (429) del proveedor del
modelo durante el módulo 01. **Tests verdes no equivalen a review aprobada.**

### Checklist de lectura

- [ ] Confirmé que la sección tiene **4 decisiones** y **1 duda**.
- [ ] Confirmé que la duda (tenant con JWT) queda abierta y con la hipótesis marcada como tal.
- [ ] Confirmé que las desviaciones de las convenciones de consultas y de rutas están justificadas, no silenciadas.
- [ ] Confirmé que los 4 riesgos declarados están declarados y que se dice que documentarlos no los resuelve.
- [ ] Confirmé que la aserción tautológica está declarada y que su cobertura real vive en el test de repositorio.
- [ ] Confirmé que este módulo **no** tiene review nativa aprobada.
- [ ] Confirmé que no hay conteos de tests ni éxito de suite inventados.

---

## medico

Módulo 03 con alcance **COMPLETO**. **Cierra los 3 modelos de la rama**
(`Organizacion`, `Consultorio`, `Medico`).

Expone seis endpoints bajo `/api/v1`, con la convención de rutas del proyecto (**la
colección cuelga de su dueño inmediato**, el ítem va plano):

| Método | Ruta | Respuesta |
|---|---|---|
| `POST` | `/api/v1/organizaciones/{organizacionId}/medicos` | 201 + `Location` |
| `GET` | `/api/v1/organizaciones/{organizacionId}/medicos` | 200 (solo activos, por nombre; `?incluirInactivos=true` agrega los dados de baja) |
| `GET` | `/api/v1/medicos/{id}` | 200 |
| `PUT` | `/api/v1/medicos/{id}` | 200 |
| `DELETE` | `/api/v1/medicos/{id}` | 204 (baja lógica, idempotente) |
| `POST` | `/api/v1/medicos/{id}/activar` | 204 (reactivación, idempotente) |

La reactivación es solo de `ADMIN` (las escrituras de médico lo son) y un identificador de otra
organización responde `404`, no `403`. Devuelve el mismo registro, con sus bloques de horario y
sus asignaciones de consultorio: es el dato que se perdía al crear un médico nuevo. No reactiva la
cuenta de usuario asociada; el acceso se cierra por el `activo` del médico (decisión P5).
[Probada: `MedicoServiceTest` (reactiva y repite sin error), `MedicoControllerTest` (204 sin
cuerpo, 404, 409), `MedicoReactivacionHorariosTest` (los horarios siguen ahí tras la vuelta) y
`AislamientoYMatrizRbacTest` (celda de `ADMIN` y las tres denegadas).]

El listado por omisión sigue devolviendo solo activos; `GET /organizaciones/{id}/medicos`
acepta `incluirInactivos=true` y `MedicosPage` lo pide así, para que el médico recién dado de baja
siga en la tabla con su badge inactivo y su botón «Reactivar» (S8 y S9). Sin esa puerta la
operación era inalcanzable desde la pantalla. [Probada: `MedicoRepositoryTest`,
`MedicoServiceTest`, `MedicoControllerTest` (parámetro ausente = `false`),
`MedicosPage.reactivar.test.tsx` y `AislamientoYMatrizRbacTest`.]

**La columna de consultorio no se vacía por un consultorio de baja (S12).** `MedicosPage` pide
también el directorio de consultorios con `incluirInactivos=true` y toma el nombre de ahí: el dato
sigue existiendo —es *su* consultorio— y el estado del consultorio se comunica en su propio
módulo, no borrando la celda. Esa misma lectura alimenta los selectores de alta y asignación,
que se filtran a consultorios activos: nombrar un consultorio cerrado en una fila es correcto,
ofrecerlo para abrir un médico nuevo no lo es. [Probada: `MedicosPage.inactivos.test.tsx`
(nombre visible en la fila, listado pedido con las bajas y consultorio inactivo fuera del alta),
y las pruebas de alta y asignación que ya existían.]

### Decisión 1 — La baja es lógica porque las FK entrantes lo impiden o destruyen datos

**Contexto.** Varias tablas apuntan a `medico`, y **cada una se comporta distinto**:

| Tabla | Columna | `ON DELETE` | Efecto de un borrado físico del médico |
|---|---|---|---|
| `horario_medico` | `medico_id` NOT NULL | **CASCADE** | sus horarios se borrarían **en silencio** |
| `medico_consultorio` | `medico_id` NOT NULL (V4) | **CASCADE** | sus asignaciones de consultorio se borrarían |
| `cita` | `medico_id` NOT NULL | **NO ACTION** | **falla** si tiene citas |
| `usuario` | `medico_id` (nullable) | **SET NULL** | el usuario sobrevive huérfano |

**Comportamiento real desde la V6.** Un borrado físico de un médico **con bloques de horario
ya no se completa**: falla con violación de clave foránea. El motivo es que cada bloque apunta
dos veces a filas del médico —`horario_medico_medico_id_fkey` (CASCADE, desde V1) y
`horario_medico_consultorio_asignado_fkey` hacia `medico_consultorio (medico_id, consultorio_id)`
(sin cascada, desde V6)—, y las dos cascadas compiten: la fila de la asignación desaparece antes
que el bloque que la referencia, así que la base rechaza el `DELETE`. Lo fija
`HorarioMedicoRepositoryTest#removeMedico_shouldBeRejectedByTheSchema_whenItStillHasHorarios`
(comprobado sobre H2; en PostgreSQL el orden de los disparadores de integridad es igual de
incierto, por lo que la conclusión se deriva del mismo esquema y **no** se ejercitó allí).

**Decisión.** `desactivar()` pone `activo = false`, es idempotente, y **no hay endpoint de
borrado físico**. `activar()` es la vuelta simétrica e idempotente.

**Por qué.** El borrado físico **o está bloqueado o destruye datos sin avisar**. No es una
preferencia: es el esquema. Es el mismo razonamiento que en `consultorio`, pero aquí con varios
comportamientos distintos conviviendo, y uno de ellos (CASCADE sobre horarios) es silencioso — el
peor de todos.

**Reactivación y su límite (S7).** Reactivar un médico cuyo consultorio principal está dado de
baja responde **409** con `MedicoConConsultorioPrincipalInactivoException`, que indica el camino:
reactivar primero el consultorio. Es la otra mitad de la invariante de S6; sin ella, la baja del
consultorio de un médico **inactivo** dejaría abierta la puerta que la baja del consultorio
principal cierra. [Probada: `MedicoServiceTest` (bloqueado y permitido),
`MedicoControllerTest` (409 con `ErrorResponse`) y `AislamientoYMatrizRbacTest`.]

### Decisión 1.1 — La clave de la asignación NO lleva `ON DELETE CASCADE`

**Contexto.** La V6 agregó `horario_medico_consultorio_asignado_fkey`, que exige que el par
`(medico_id, consultorio_id)` de un bloque exista en `medico_consultorio`. Esa clave podría
haberse declarado con cascada, y entonces la cascada del médico volvería a completarse.

**Decisión.** Se deja **sin cascada**.

**Por qué.** `ON DELETE CASCADE` sobre esa clave no significa «borrar el médico borra sus
bloques»: significa que **retirar una asignación borra los bloques** que se dictaban en ese
consultorio. Retirar una asignación es una operación normal del administrador
(`DELETE /medicos/{id}/consultorios/{consultorioId}`); con cascada, ese `DELETE` destruiría la
agenda del médico en silencio. Se prefiere **rechazar antes que destruir**: el servicio comprueba
los bloques primero y responde `409` diciendo cuáles son, y la clave queda como última línea de
defensa. La consecuencia aceptada es que el borrado físico del médico ya no se completa, y por eso
la baja del médico es lógica.

### Decisión 2 — `tarifaBase` en `BigDecimal`, y el mínimo es una regla de APLICACIÓN

**Decisión.**
- `BigDecimal` con `@Column(precision = 10, scale = 2)` (nunca `double`: `0.1 + 0.2 != 0.3`).
- En el DTO: **`@Digits(integer = 8, fraction = 2)`**, que **espeja la precisión declarada** y
  convierte un desborde de **500** (el `INSERT` revienta y `DataIntegrityViolationException`
  no está mapeada) en un **400**.
- **`@DecimalMin("0.0")`**: V1 **no declara** ningún `CHECK` sobre `tarifa_base`, así que una
  tarifa negativa **es válida para la base**. Este mínimo es una **regla de aplicación
  autorizada por Eduardo**, no una regla del esquema, y así queda declarado.
- La tarifa es **nullable** (V1 lo es): sin `@NotNull`.

**Regla de test vinculante.** Las aserciones de `BigDecimal` se escriben con
**`isEqualByComparingTo(...)`**, nunca `isEqualTo(...)`: `equals` compara **escala**, y
`new BigDecimal("500.0").equals(new BigDecimal("500.00"))` es **false**.

### Decisión 3 — El módulo no expone listado de médicos por consultorio

**Decisión.** No existe `GET /consultorios/{id}/medicos`.

**Por qué.** (a) V1 **no tiene índice** sobre `medico.consultorio_id` (el único es
`idx_medico_org`): ese endpoint haría *seq scan*; (b) el plan sección 4.1 dicta únicamente
`listarPorOrganizacion`; (c) sería inventar superficie de API sin demanda comprobada.

**Consecuencia declarada.** Si la UI necesita los médicos de un consultorio, hoy filtra en
cliente sobre el listado de la organización. Si se vuelve necesidad real, entra junto con el
índice en el **V2 agrupado**.

### Decisión 4 — Un 400 de negocio usa excepción propia y un caso nuevo en el traductor

**Contexto.** En el `PUT`, un `consultorioId` distinto del actual debe responder **400**. Esa
condición **depende del estado de la base**, así que no es expresable con anotaciones del
DTO, y el handler no tenía ningún caso de negocio que devolviera 400.

**Decisión.** El service hace la comparación y lanza
`exception/CambioDeConsultorioNoPermitidoException`; `GlobalExceptionHandler` suma **un**
`@ExceptionHandler` que la traduce a 400 reusando el `construir(...)` existente.

**Por qué esta y no otra.** Se evaluaron tres caminos:
- **Elegida:** excepción **específica** + un caso en el traductor único. El service no sabe de
  HTTP, el controller no tiene lógica de negocio, y el status se decide en un solo lugar. El
  criterio decisivo **no es el handler**: es que el tipo propio permite afirmar
  `isInstanceOf(CambioDeConsultorioNoPermitidoException.class)` en el test, lo que distingue
  *esa* regla de cualquier otra.
- **Descartada:** una `ReglaDeNegocioException` genérica. Menos boilerplate, pero el tipo no
  distingue reglas: un test con `isInstanceOf` pasaría **aunque se lanzara la regla
equivocada**, y habría que afirmar el texto del mensaje.
- **Descartada:** validar en el controller. Mete lógica de negocio en la capa web, exige una
  **consulta extra** y construye un `ErrorResponse` **a mano** — un segundo camino de error,
  justo lo que prohíbe la Decisión 2 del módulo 00.

**Alcance de la autorización.** Extender el traductor **no** es crear un camino paralelo;
reestructurarlo o duplicarlo sí. La tarjeta (R20) quedó enmendada para dejarlo explícito.

### Decisión 5 — Las reglas de formato viven en el borde, no en la entidad

**Decisión.** `MedicoRequest` valida el formato de los cuatro campos de datos con `@Pattern`:
nombre y especialidad solo admiten letras (con acentos y eñe), espacios, punto, guion y apóstrofo;
cédula solo dígitos de 5 a 10; teléfono de 7 a 20 caracteres con dígitos, un `+` inicial opcional
y espacios o guiones. Los opcionales aceptan `null` y cadena vacía.

**Por qué.** Antes solo había longitudes y por eso la base guardó un médico llamado `52454255`,
con cédula `ccwcwcc` y teléfono `vvvvvuvu`: una cédula falsa en un directorio médico no es un
detalle estético. La regla va en el DTO —el borde de la API— y no en la entidad ni en la base
porque es una regla de aplicación que debe responder **400 con el contrato de error único y el
campo identificado**, y porque solo así el rechazo ocurre antes de tocar el repositorio. Los
patrones aceptan los datos reales ya guardados (`Dra. Elena Ruiz`, `Medicina general`, cédula
`1234567`, teléfono `9511111111`): impiden guardar datos mal formados, no leer ni corregir los que
ya existen. La pantalla replica las mismas reglas antes de enviar, y el mensaje del backend sigue
mostrándose cuando rechaza por algo que solo él conoce.

**Una sola definición.** Los patrones no se escriben en el DTO: viven en
`validation/PatronesDeFormato` (`TEXTO_SIN_DIGITOS`, `TEXTO_SIN_DIGITOS_OPCIONAL`, `TELEFONO`,
`CEDULA_PROFESIONAL`) y los comparten médico, paciente y consultorio. Tres copias serían tres
oportunidades de que un formulario acepte lo que otro rechaza. El espejo del cliente está en
`frontend/src/lib/patronesDeFormato.ts`, que es el único sitio del frontend con las expresiones; los
módulos por pantalla solo deciden qué campo usa qué regla. **Java y JS cambian juntos**: una regla
que solo se ajuste en un lado no rompe ninguna compilación y deja al formulario aceptando lo que la
API rechaza.

### Duda abierta

> **¿Un médico puede cambiar de consultorio?**

Hoy **no**: el `PUT` responde 400 si el cuerpo trae un consultorio distinto (Decisión 4). Es
la opción coherente con «un 200 que no aplica lo pedido miente», pero **no está decidido** si
la realidad del negocio permite la mudanza. Si la permite, corresponde un método de dominio
`reasignarConsultorio(...)` y un endpoint propio — **fuera** del alcance de este módulo.

*Contexto de roadmap que este módulo no responde:* ¿`cedula` debe ser única? V1 no lo declara.
La cédula profesional identifica a una **persona**, lo que sugeriría unicidad global, pero un
médico que cambie de clínica chocaría si se duplica la fila. Decisión de negocio pendiente; si
es que sí, entra en el V2 agrupado.

### Riesgos y observaciones declaradas (documentarlos no los resuelve)

1. **`medico` no tiene `created_at`** en V1. La entidad **no** lo mapea: agregarlo sin
   migración rompería `ddl-auto=validate`. Va al **V2 agrupado**, y cuando llegue habrá que
   retocar **4 capas** (entidad, `MedicoResponse`, mapper y tests). Un `DEFAULT NOW()` en su
   momento **no** recupera la fecha real de las filas preexistentes.
2. **No se valida que el consultorio pertenezca a la organización del médico.** El esquema no
   lo impide y este módulo tampoco: la API **acepta** esa combinación sin avisar. Es un
   agujero de **integridad de datos** (distinto del aislamiento por autenticación del T8). Con
   la API hoy abierta (`permitAll`), no es peor que el resto; el día que llegue RS256 pasa a
   importar mucho más.
   **Corrección (2026-10-29):** RS256 llegó y la API ya no está abierta, pero **este hueco
   sigue abierto tal como se describió**: el aislamiento por tenant acota a qué organización
   se puede escribir, no que el `consultorioId` del cuerpo pertenezca a esa organización. Lo
   que sí cambió: el consultorio del cuerpo se resuelve con la consulta acotada por
   organización (commit `fa60195`), así que un consultorio de **otro** tenant da `404` y no
   hay oráculo de existencia (`AislamientoYMatrizRbacTest`). Queda el caso dentro del mismo
   tenant, que es el que el V2 agrupado tiene que cerrar.
3. **`cedula` sin `UNIQUE`** (ver la duda de arriba).
4. **Una tarifa negativa sigue siendo válida para el esquema.** El `@DecimalMin` la frena en
   la aplicación, pero un `INSERT` directo la acepta.
5. **El mensaje del 400 de tarifa es genérico.** `@Digits` y `@DecimalMin` no están en el mapa
   `MENSAJES_POR_CODIGO` del handler, así que ambos responden «El campo tarifaBase es
   inválido», sin decir **por qué**. Mejorarlo es agregar dos entradas a ese mapa.
6. **La cascada organización→médicos está VERIFICADA en PostgreSQL** (2026-10-26, con datos
   desechables sobre una base de desarrollo). `DELETE FROM organizacion` **funciona**. Motivo:
   `medico.consultorio_id` es **`NO ACTION` y no `RESTRICT`**, y `NO ACTION` verifica la FK **al
   final de la sentencia**, cuando el médico ya fue borrado por la otra cascada. **H2 diverge**
   (falla por el orden en que aplica las cascadas), y por eso el test coloca el consultorio en
   otra organización: así prueba el cascade `medico.organizacion_id` sin que el orden de H2 lo
   estorbe. La app **nunca** hace ese `DELETE` (todas las bajas son lógicas).
   **Límite de esta evidencia:** la verificación la hizo el humano responsable **a mano** sobre
   su PostgreSQL de desarrollo; **no hay script ni salida versionados en el repo**, así que un
   tercero no puede reproducirla desde el código — la suite automática solo cubre H2. Si en el
   futuro se quiere una prueba reproducible, el camino es un test de integración contra un
   PostgreSQL real en CI (Testcontainers o equivalente), que **hoy no existe**.
7. **Aserciones débiles o tautológicas del test unitario, declaradas:** los `isSameAs(...)`
   sobre `organizacion`/`consultorio` son inviolables por construcción (`actualizarDatos` no
   las recibe); funcionan como **canario de evolución de la firma**, no como prueba de
   comportamiento. `hasMessageContaining("consultorio")` no verifica que se pasen los UUID
   correctos a la excepción. Y el caso «mismo consultorio procede» no afirma que se hayan
   aplicado los 5 campos (la brecha la cubre el caso «actualizar ok»).

### Alcance y archivos protegidos

| Área | Estado |
|------|--------|
| `src/main/resources/db/migration/**` (V1) | Congelado, sin cambios |
| `model/Organizacion.java`, `PlanTipo.java`, `ConfiguracionTenant.java`, `Consultorio.java` | Sin cambios |
| `security/**`, incluido `SecurityConfig.java` | Sin cambios: el módulo 03 no toca seguridad |
| `config/**` y su `.gitkeep` | Congelado, sin cambios |
| `ErrorResponse`, `ResourceNotFoundException` | **Reutilizados** sin editar |
| `GlobalExceptionHandler` | **Extendido**: +1 `@ExceptionHandler`, cero líneas existentes modificadas |
| `pom.xml` | Sin cambios: no hizo falta ninguna dependencia nueva |
| `application*.properties` | Sin cambios |

### Límites de verificación

- Suite completa: `sh ./mvnw -q test` con salida **0**; **139 tests** con 0 fallos, 0 errores y
  0 omitidos. `-q` **no** imprime `BUILD SUCCESS`: no se inventa esa línea.
- Los tests cursan sobre **H2 en modo PostgreSQL**. H2 **no** prueba PostgreSQL: la cascada
  multi-tabla es el caso concreto donde los dos motores **divergen**, y quedó verificado a
  mano contra PostgreSQL el 2026-10-26.
- Las violaciones de FK se afirman como `DataIntegrityViolationException` **a través del
  repositorio**; en los `DELETE` se usa `delete` + `flush`, porque un `DELETE` no tiene
  `saveAndFlush`.
- Commits del módulo, en orden: `dominio y repositorio` · `contratos y servicio` · **`API REST y todas estas notas`** (el tercero se crea junto con esta misma unidad).

### Estado nativo del módulo

El módulo 03 **no tiene review nativa aprobada**. RDD sigue **apagado a nivel de clone** por
decisión de Eduardo. **Tests verdes no equivalen a review aprobada.**

### Checklist de lectura

- [ ] Confirmé que la sección tiene **4 decisiones** y **1 duda**.
- [ ] Confirmé que la duda (¿puede un médico cambiar de consultorio?) queda abierta y con la salida propuesta.
- [ ] Confirmé que el `@DecimalMin` está declarado como **regla de aplicación** y no como regla del esquema.
- [ ] Confirmé que la ausencia de `created_at` está declarada con su costo de 4 capas.
- [ ] Confirmé que el hueco de integridad (consultorio de otra organización) está declarado y NO resuelto.
- [ ] Confirmé que la cascada está declarada como **verificada en PostgreSQL** y que **H2 diverge**.
- [ ] Confirmé que las aserciones débiles están declaradas, no maquilladas.
- [ ] Confirmé que este módulo **no** tiene review nativa aprobada.
- [ ] Confirmé que no hay conteos de tests ni éxito de suite inventados.

---

## Sprint de seguridad (2026-10-29)

Cierre del hallazgo `permitall-tenant-mutations` del módulo 00. Lo que lo cerró fue
código, no esta documentación:

- La cadena de filtros está cerrada y termina en **deny-by-default**: sin token, las
  quince operaciones responden `401`; con token, la matriz por rol y el `tenantId` del
  claim deciden (`c74d347`, `fa60195`, `b55e3b7`).
- El `401`/`403` y el `404` por recurso ajeno salen con el contrato `ErrorResponse`
  único del proyecto, incluida una ruta inexistente (`RestErrorController`).
- La **compuerta de CI** existe: `sh scripts/verificar-seguridad.sh` corre en el job
  `test-java` y falla si vuelve un `permitAll()` no declarado (`fe17340`).
- Las decisiones están en **ADR-008 a ADR-016** de `docs/decisiones.md`: validación
  RS256 y clave pública, contrato de claims, sesión del cliente, vigencia, autorización
  por rol y tenant, auditoría, verificación del frontend y supuestos pendientes.

Lo que **no** queda cerrado y no debe leerse como cerrado: la review nativa del
candidato de seguridad no está aprobada, `iss`/`aud` dependen de supuestos sin respuesta
externa (ADR-016) y sigue sin existir flujo de alta de organizaciones.

---

## horario-medico

Módulo 04 con alcance **COMPLETO**. Tarjeta del módulo 04.
en v2, aprobada por Eduardo el 2026-11-03. Es el primer módulo cuya autorización se decidió
**antes** de escribir el controller, después de que el módulo 03 mostrara el costo de
decidirla al final.

Expone cinco endpoints bajo `/api/v1`. La colección cuelga de su dueño inmediato y el ítem
va plano, la convención que fijaron los módulos 02 y 03:

| Método | Ruta | Respuesta |
|---|---|---|
| `POST` | `/api/v1/medicos/{medicoId}/horarios` | 201 + `Location` (409 si el médico o el consultorio están de baja) |
| `GET` | `/api/v1/medicos/{medicoId}/horarios` | 200 (por día y hora de inicio) |
| `GET` | `/api/v1/horarios/{id}` | 200 |
| `PUT` | `/api/v1/horarios/{id}` | 200 (409 si el médico está de baja o si se mueve a un consultorio de baja) |
| `DELETE` | `/api/v1/horarios/{id}` | 204 (baja física) |

### Decisiones

1. **`dia_semana` usa la convención de JavaScript: `0=Domingo … 6=Sábado`.** El schema
declara el rango 0..6 pero no su semántica. Se eligió la convención que el frontend **ya
asumía** (`features/medicos/medicos.types.ts`), para no introducir una traducción que se
olvide en un `forEach` y corra el calendario un día. [Derivada: la convención vive en el
tipo del frontend y en los mocks.]
2. **Se rechazan los solapamientos con 400.** La detección es **una consulta de conteo**
(`contarSolapamientos`), no una carga en memoria: la base cuenta y devuelve un número. Se
descartó el `EXCLUDE USING gist` de PostgreSQL porque exige migración (V1 congelado) y
porque **H2 no soporta `EXCLUDE`**: la suite no podría probarlo. Va al V2, junto con el
requisito de limpiar los datos que violen la constraint. [Probada: test de bordes de intervalo.]
3. **Rango horario válido, con 400**, y es **prerrequisito** de la decisión 2: un bloque
invertido (12:00–09:00) no solapa con nada según el predicado de intervalos (`10:00 < 09:00`
es falso), así que sin esta regla esquiva la validación. También se rechaza la duración cero.
[Probada: test del servicio y test que demuestra que la base lo acepta igual.]
4. **Baja física.** `horario_medico` no tiene `activo` y **ninguna tabla la referencia**
(`cita` apunta a `medico_id`), así que borrar no rompe FKs ni deja huérfanos. La baja lógica
de `medico` se justificaba por `cita` y por el CASCADE destructivo; acá no ocurre ninguna.
[Probada: búsqueda de referencias en V1 y test de CASCADE.]
5. **El conjunto `{20,30,45,60}` se valida en el service, no en el DTO.** Bean Validation no
expresa un conjunto cerrado sin infraestructura de constraints nueva, así que
`DuracionConsultaInvalidaException` lo rechaza con 400. Es una **desviación declarada** del
borrador de la tarjeta, con el mismo efecto observable. [Decidida en S2.]

### La agenda solo existe donde alguien puede atender (S10 y S11)

Cerrar S6 y S7 dejó una puerta abierta un escalón más abajo: con el médico dado de baja se le
podían **crear o modificar bloques**, y un bloque nuevo podía apuntar a un consultorio **también
dado de baja**. El servicio lo cierra con dos reglas, en este orden dentro de la cadena ya
existente:

1. **médico dado de baja** → **409** con `AgendaDeMedicoInactivoException` (camino: reactivar al
   médico). Se comprueba después del acotamiento por organización (404) y de la propiedad de la
   agenda (403), y antes de las reglas del cuerpo: el estado del dueño de la agenda no depende del
   request.
2. **consultorio destino dado de baja** → **409** con `ConsultorioInactivoParaBloqueException`
   (camino: reactivar el consultorio). Se comprueba al resolver el consultorio del bloque —crear
   siempre, y actualizar solo cuando el cuerpo trae `consultorioId`, es decir cuando el bloque se
   mueve—, antes que la asignación: asignar un consultorio inactivo no arreglaría nada y el
   mensaje de «no asignado» haría perder tiempo.

**Borrar sí se permite**, en los dos casos del médico: `DELETE` no pasa por la comprobación de
estado. Hace falta poder limpiar los bloques de un médico que ya no atiende, y bloquearlo dejaría
registros imposibles de corregir; la creación y la edición alcanzan para que nadie agregue
disponibilidad falsa. En la pantalla, el botón «Horarios» no se ofrece para un médico inactivo, y
un rechazo que llegue igual se muestra con el mensaje del backend en el panel. [Probada:
`HorarioMedicoServiceTest` (los dos bloqueados con su 409, el borrado permitido y el alta permitida
en un consultorio activo y asignado), `HorarioMedicoControllerTest` (409 con `ErrorResponse` en
los dos casos) y `AislamientoYMatrizRbacTest` (crear con el médico activo, 409 con el médico de
baja y borrado permitido, contra la base).]

### Autorización en tres capas

Ninguna capa alcanza sola, y el reparto no es cosmético:

| Capa | Dónde | Qué decide | Respuesta |
|---|---|---|---|
| Rol | `SecurityConfig` | quién entra a la ruta | **403** para `PACIENTE` (deny-by-default) |
| Organización | service | el bloque es de mi tenant | **404** si es de otra organización |
| Propiedad | service | el bloque es de **mi** agenda | **403** si es de un colega |

El **404 para cross-tenant es deliberado**: un 403 confirmaría que el recurso existe en otra
clínica. La propiedad solo restringe a `MEDICO` —con `medicoId` nulo también falla cerrado—
y el `ADMIN` opera cualquier agenda de su organización, porque editar la de un colega es una
función administrativa, no una comodidad del médico (decisión de Eduardo, 2026-11-03).

### Tests

Corte S1–S3 cerrado con **400 tests en la suite completa**, 0 fallos, 0 errores, 0 omitidos
(32 clases). Por clase: `HorarioMedicoRepositoryTest` **13**, `HorarioMedicoServiceTest` **37**,
`HorarioMedicoControllerTest` **22**, `AislamientoYMatrizRbacTest` **57** invocaciones.
[Probada: conteos leídos de `target/surefire-reports/`.]

El camino hasta acá dejó dos lecciones medidas: los 20 casos MVC respondían **403** mientras
la matriz no tuviera las celdas (deny-by-default), y el `@NotNull` sobre un primitivo no
valida nada —omitir `duracionConsulta` llega como `0` y lo rechaza el service, mientras que
omitir `diaSemana` llega como `0`, que **es domingo** y se acepta.

### Estado nativo del módulo

El módulo 04 **no tiene review nativa aprobada**. RDD sigue **apagado a nivel de clone** por
decisión de Eduardo. **Tests verdes no equivalen a review aprobada.**

### Riesgos declarados

- **Sin `created_at`** en `horario_medico`: agregarlo sin migración rompería `ddl-auto=validate`. V2.
- **Sin índice sobre `medico_id`**: el listado por médico recorre la tabla. V2.
- **La garantía de no-solapamiento vive en la aplicación**, no en el schema: la base acepta
tanto solapamientos como rangos invertidos, y un test lo deja probado a propósito.
- **`AislamientoYMatrizRbacTest` no expresa la propiedad** médico-vs-colega: la matriz es por
rol. Esa mitad se ejerce en los tests de service y en el 403 del controller.
- **El Javadoc de `SecurityConfig` sigue describiendo quince operaciones** y solo los módulos
01-03; las celdas de horarios se documentaron en un párrafo aparte. Deuda de redacción.
- **Hoy no se emiten tokens `PACIENTE`**: el rol existe en `usuario_rol_check` y se **conserva**
para una implementación futura, pero no hay cuentas de paciente (decisión de producto,
2026-11-03). Recibe 403 en las cinco rutas por deny-by-default.
- **`RECEPCIONISTA` ya forma parte del contrato de claims** (decisión de producto, 2026-11-16):
  un token con ese rol es válido en el emisor y en el borde. Consulta consultorios, médicos,
  horarios y consultorios asignados, y administra el ciclo completo del paciente; **no** escribe
  agenda, no registra ni da de baja consultorios o médicos, y no accede a cuentas ni a la
  organización. La escritura sobre la agenda queda en administración y en el propio médico.
- **La pantalla de Médicos ofrece «Horarios» solo donde la agenda es legible** (lote de revisión
  visual, 2026-11-18): administración y recepción en todas las filas, y cada médico solo en la
  suya. Antes el botón aparecía en todas las filas y abrir la de un colega terminaba en un 403 que
  la pantalla contaba como «revisa la conexión con el servicio», mandando a buscar el problema al
  lugar equivocado. Un rechazo que sí llegue muestra ahora el mensaje del backend.

### Checklist de lectura

- [ ] Confirmé que `dia_semana` es `0=Domingo … 6=Sábado` y de dónde sale esa convención.
- [ ] Confirmé que el solapamiento se detecta con una consulta de conteo y no en memoria.
- [ ] Confirmé que el rango válido es **prerrequisito** del solapamiento, con el caso del bloque invertido.
- [ ] Confirmé que la baja es física y por qué `medico` sí usa baja lógica.
- [ ] Confirmé que el 404 cross-tenant es deliberado y que el 403 de propiedad es solo para `MEDICO`.
- [ ] Confirmé que los conteos de test salen de surefire y no de este documento.
- [ ] Confirmé que este módulo **no** tiene review nativa aprobada.

---

## paciente

Corte en tres unidades: dominio y repositorio; DTOs, mapper y servicio; y controlador con
pruebas MVC, celdas de autorización y estas notas. Expone seis endpoints bajo
`/api/v1`; la colección cuelga de la organización y el ítem va plano, la convención que
fijaron los módulos 02 a 04 (ADR-005):

| Método | Ruta | Respuesta |
|---|---|---|
| `POST` | `/api/v1/organizaciones/{organizacionId}/pacientes` | 201 + `Location: /api/v1/pacientes/{id}` |
| `GET` | `/api/v1/organizaciones/{organizacionId}/pacientes` | 200 (solo activos, por nombre) |
| `GET` | `/api/v1/pacientes/{id}` | 200 |
| `PUT` | `/api/v1/pacientes/{id}` | 200 |
| `DELETE` | `/api/v1/pacientes/{id}` | 204 (baja lógica, idempotente) |
| `POST` | `/api/v1/pacientes/{id}/activar` | 204 (reactivación, idempotente) |

### Decisiones

1. **Colección anidada y ítem plano, y el frontend es lo que se adapta.** El dueño del
paciente es la organización, así que viaja en el path del alta y la actualización no lo
recibe: el cuerpo no puede expresar un cambio de dueño y un único `PacienteRequest` sirve
para `POST` y `PUT`. La razón es la del módulo 02 (ADR-005): el tenant es contexto real de
la colección y el `organizacionId` del path es el lugar donde se contrasta el claim, en
lugar de un parámetro falsificable. La página de pacientes del frontend habla hoy con el
adaptador de mocks por rutas planas —`api.get('/pacientes')`, `api.post('/pacientes')`,
`api.put('/pacientes/{id}')`—, así que contra el backend real esas llamadas no resuelven a
ningún controlador: la adaptación pendiente es del cliente, no un cambio de contrato.
[Probada: lectura de `frontend/src/features/pacientes/PacientesPage.tsx` y
`frontend/src/lib/axios.ts` frente a las rutas de `PacienteController`.] Los mocks solo se
instalan en `DEV` con `VITE_USE_MOCKS=true`, de modo que la discrepancia no puede llegar a
producción en silencio. [Probada: `debenUsarseMocks()` en `frontend/src/lib/mock/mockAdapter.ts`.]
2. **NOM-004 queda fuera de alcance, con ítem V2 declarado.** El módulo almacena
identificación y contacto (nombre, teléfono, fecha de nacimiento, sexo, correo, notas); no
implementa expediente clínico: ni inmutabilidad de notas clínicas, ni auditoría clínica, ni
SOAP, ni prescripciones. El alcance del expediente está delimitado a `diagnostico` (CIE-10,
descripción, tipo) más una proyección por paciente, y la auditoría clínica está diferida
con disparador explícito. [Derivada: `odd/tasks/cronograma-anteproyecto.md` T7 y
`odd/tasks/seguridad-rs256-auth.md` D8; no se infiere nada más de la norma.]
3. **`email` sin validación de formato, a propósito.** La columna es `VARCHAR(180)` sin
`CHECK` de formato, así que el DTO solo limita la longitud (180). Poner `@Email` sería
inventar una regla que la base no tiene y rechazar datos que hoy se almacenan; el costo
declarado es que un correo con formato inválido se guarda. [Probada: columna
`paciente.email` de `V1__base_schema.sql` y `PacienteRequest`.]
4. **Baja lógica (`DELETE`), idempotente.** `cita.paciente_id` y `adjunto.paciente_id` son
claves foráneas sin `ON DELETE`, es decir `NO ACTION`: la base bloquearía el borrado físico y,
aunque no lo hiciera, se perdería el historial clínico. Repetir la baja sobre un paciente ya
inactivo sigue devolviendo 204. [Probada: FKs de `V1__base_schema.sql`; test de idempotencia
en `PacienteServiceTest`.]
5. **`activar` es una operación propia, no un efecto del `PUT`.** Un paciente que vuelve a
la clínica después de meses debe seguir siendo el mismo registro: reactivar la fila conserva
su historial, mientras que crearlo de nuevo lo partiría entre dos identificadores y dejaría
las citas y adjuntos anteriores colgados del viejo. Por eso `PUT` no reactiva un paciente
inactivo y existe `POST /pacientes/{id}/activar`, idempotente. La simetría que este módulo
abrió ya está también en `medico` y `consultorio`, cada uno con su propia ruta `activar` y sus
propias notas; aquí no queda ninguna deuda que saldar por ellos.
[Probada: `PacienteServiceTest` (reactiva y repite sin error) y `PacienteControllerTest`
(204 sin cuerpo).]
6. **Las dos lecturas de la colección y del ítem admiten `MEDICO` y `RECEPCIONISTA`; las
cuatro mutaciones son de `ADMIN` y `RECEPCIONISTA`.** Editar la ficha de un paciente es
función del mostrador y de la administración; un médico la consulta. `PACIENTE` no tiene
ninguna celda: hoy no se emiten tokens de ese rol.
7. **La ficha administrativa vive en la misma tabla `paciente`** —seis columnas nulables,
migración V8—: CURP, ocupación, domicilio, y nombre, teléfono y parentesco del responsable.
Todas son opcionales a propósito: atender una urgencia, a un menor o a un extranjero sin
documento es el caso diario del mostrador, y un `NOT NULL` obligaría a inventar el dato para
poder registrar a la persona. **La CURP, cuando existe, es única dentro de la organización**,
y esa unicidad se sostiene en dos capas: el servicio comprueba antes de guardar para
responder **409** con un mensaje entendible, y la restricción `paciente_organizacion_id_curp_key`
es la última palabra si dos altas simultáneas pasan las dos la comprobación. Los valores nulos
no colisionan en una restricción única ni en PostgreSQL ni en H2, así que varios pacientes sin
CURP conviven en la misma organización sin índice parcial; y como la clave incluye la
organización, la misma CURP puede existir en dos clínicas, igual que el correo de las cuentas.
La CURP se guarda **canónica** (recortada y en mayúsculas) por una sola función,
`Paciente.normalizarCurp`, que usan el DTO, el mapper, la entidad y el servicio: dos
definiciones distintas de «la misma CURP» es exactamente cómo se cuela un duplicado. El
formato se valida en el borde con una comprobación **estructural** de 18 posiciones; la
validación autoritativa —existencia y dígito verificador— corresponde al registro nacional y
queda **fuera de alcance**. El mensaje del **409 nombra la salida**: como la baja es lógica para
conservar el registro, la causa más frecuente del conflicto es un paciente ya dado de baja, así
que el texto pide **reactivarlo** en lugar de registrar uno nuevo. Las dos ramas que producen ese
409 —la comprobación previa del servicio y la carrera que ataja la restricción única— dicen lo
mismo.
   Esta ficha cierra una **pérdida silenciosa de datos**: la pantalla ya enviaba un objeto
   `ficha` anidado que el backend no declaraba, y Spring descarta por defecto las propiedades
   desconocidas, así que lo que la recepcionista escribía no se guardaba y no había error.
   Con la ficha en campos planos (S6) el dato viaja, se guarda y se devuelve.
8. **Formato de la ficha: nombre, ocupación, responsable y parentesco sin dígitos; teléfonos con
   formato —dígitos, `+`, espacios, guiones o paréntesis—; el domicilio queda libre.** El formulario aceptaba y guardaba `Arturo Beltránñntty354545 5.`
   como nombre, `Jubilado454545` como ocupación, `45454545` como responsable y `54545454` como
   parentesco. Las reglas se aplican con los patrones compartidos de `validation/PatronesDeFormato`
   —los mismos de médico y consultorio, espejo en `frontend/src/lib/patronesDeFormato.ts`—, no con
   copias por módulo: dos patrones que se desincronicen aceptarían en un formulario lo que rechazan
   en otro. El **domicilio es la excepción deliberada**: una dirección lleva número de casa
   (`Av. Juárez 210`), así que solo se le aplica el máximo de la columna. El **parentesco es texto
   libre con sugerencias** (`datalist`, no `select`): «amigo», «vecino» o «institución» son casos
   reales y no se pueden cerrar en una lista. La CURP conserva su regla estructural y su unicidad,
   sin cambios. La pantalla valida antes de enviar y un paciente ya guardado con datos no conformes
   se sigue leyendo —en el directorio y en su ficha—; lo que no se puede es guardar la edición sin
   corregirlos.
   La única regla que cruza dos campos: **un parentesco exige el nombre del responsable.** Cada
   campo por separado es válido —«amigo» es un parentesco real y el responsable es opcional— y aun
   así la fila no describe nada: dice qué es esa persona del paciente sin decir quién es. Vive en
   `PacienteRequest#isResponsableInformadoCuandoHayParentesco` (`@AssertTrue`, un 400 de campo) y en
   `validacionPaciente.ts`, y va en una sola dirección: los dos campos vacíos son el caso normal y
   un responsable sin parentesco sigue permitido.

### Autorización en tres capas

Ninguna capa alcanza sola, y el reparto no es cosmético:

| Capa | Dónde | Qué decide | Respuesta |
|---|---|---|---|
| Rol | `SecurityConfig` | quién entra a la ruta | **403** a `PACIENTE` en todo y a `MEDICO` en las mutaciones |
| Organización | `PacienteService` | la organización del path es la del token | **403** en las dos rutas anidadas |
| Pertenencia | `PacienteService` | el paciente es de esa organización | **404** en las cuatro rutas por id |

**Alineado con D5 (ADR-013), con dos respuestas distintas a propósito.** Las dos
comprobaciones no son el mismo caso y por eso no responden lo mismo:

- **Path de otra organización → 403.** El `organizacionId` de la ruta es una afirmación
del cliente, no un recurso. La comprobación es una comparación pura contra el claim, sin
consultar el repositorio ni la base, así que negarla **no revela si esa organización
existe**: no hay lectura que hacer y nada que filtrar. `PacienteService` la lanza como
`AccessDeniedException` y `GlobalExceptionHandler` la publica con el mismo cuerpo
`ErrorResponse` que el 403 de la cadena, indistinguible del de los módulos 02-04.
- **Recurso pedido por id y de otra organización → 404.** Aquí sí se pide un recurso
concreto: un 403 confirmaría que ese paciente existe en otra clínica. El mensaje de un
paciente ajeno es indistinguible del de un id inexistente, y la decisión se toma con la
fila leída y la organización comparada en memoria.

[Probada: `PacienteServiceTest` (403 sin `findById` ni listado en las rutas anidadas;
404 en las cuatro rutas por id), `PacienteControllerTest` (403 con `ErrorResponse` a través
de la cadena real) y `AislamientoYMatrizRbacTest.elPathDeOtroTenantResponde403TambienParaAdmin`,
que ya incluye las dos rutas anidadas de pacientes.]

### Tests

Corte S3 verificado con la suite completa: **465 tests, 0 fallos, 0 errores, 0 omitidos**
(35 clases). Por clase: `PacienteControllerTest` **22**, `AislamientoYMatrizRbacTest` **68**
invocaciones, `PacienteServiceTest` **20**, `PacienteRepositoryTest` **12**. [Probada:
conteos leídos de `target/surefire-reports/` el 2026-11-05.]

`AislamientoYMatrizRbacTest` pasó de **57** a **68** invocaciones: seis celdas nuevas de
`ADMIN` en el test de las veinticinco operaciones, un test de las dos lecturas de `MEDICO`,
seis celdas de `PACIENTE` denegadas y cuatro de `MEDICO` denegadas (las seis operaciones de
pacientes menos sus dos lecturas). Las celdas existentes no se tocaron.

Lección medida, la misma del módulo 04: con el controller ya escrito y `SecurityConfig` sin
las celdas, **20 de los 22** casos MVC fallaron con **403** por deny-by-default —incluidos
los `400` de validación y los `404` de negocio, porque la cadena corta antes del
controlador—. Por eso el controller y las seis reglas se implementaron en el mismo corte.
[Probada: corrida de `-Dtest='Paciente*'` antes y después de las reglas.]

### Estado nativo del módulo

Este corte **no tiene review nativa aprobada**. **Tests verdes no equivalen a review
aprobada.**

### Riesgos declarados

- **Una sola respuesta de aislamiento mal leída.** Quien venga de los módulos 02-04 y
espere 403 en toda operación con tenant ajeno encontrará 404 en las cuatro rutas por id de
pacientes, y quien espere 404 en el path encontrará 403. El reparto es el de D5 (403 para
el path, 404 para el recurso pedido por id) y vive en `PacienteService`, no en la cadena.
- **`PacienteRequest` describe `PATCH .../desactivar` y `PATCH .../activar`**, pero el
  contrato implementado y probado es `DELETE /pacientes/{id}` y `POST /pacientes/{id}/activar`.
  Deuda de redacción del DTO (S2), fuera del alcance de este corte.
- **NOM-004 no está implementada**: no hay expediente, inmutabilidad ni auditoría clínica.
  El ítem V2 está declarado en la decisión 2.
- **`email` se guarda sin validar formato** (decisión 3). Un dato inválido no se rechaza.
- **La prueba MVC del tenant ajeno usa el servicio simulado**: fija que el controller
  propaga el path y el claim y que el 403 llega con el contrato de error, pero la decisión
  real de responder 403 vive en `PacienteServiceTest`. `AislamientoYMatrizRbacTest` ejerce
  el 403 del path anidado contra la cadena y el repositorio reales, y el 404 cross-tenant de
  pacientes por id solo se prueba en `PacienteServiceTest`, no contra la base.
- **La página de pacientes del frontend sigue en rutas planas sobre el adaptador de mocks**;
  la adaptación a la colección anidada está pendiente y hoy no la cubre ningún test.
- **`PACIENTE` no tiene celdas** porque no se emiten tokens de ese rol. **`RECEPCIONISTA` sí
  las tiene**: las seis operaciones de pacientes —alta, consulta, actualización, baja y
  reactivación— son suyas, además de la lectura de consultorios, médicos y horarios. De ahí que
  la pantalla de cuentas ofrezca tres roles para asignar y no cuatro: una cuenta `PACIENTE`
  quedaría sin una sola operación permitida (decisión de producto, 2026-11-16).

### Checklist de lectura

- [ ] Confirmé que la colección es anidada y el ítem plano, y que el frontend es quien adapta.
- [ ] Confirmé que NOM-004 está fuera de alcance con ítem V2 declarado.
- [ ] Confirmé que `email` no valida formato porque la columna tampoco lo hace.
- [ ] Confirmé que la baja es lógica por las FKs `NO ACTION` de `cita` y `adjunto`.
- [ ] Confirmé que `activar` existe para no partir el historial y que es idempotente.
- [ ] Confirmé que las tres capas de autorización y que el path ajeno responde 403, no 404.
- [ ] Confirmé que el 404 queda para el paciente de otra organización pedido por id.
- [ ] Confirmé que los conteos salen de surefire y que `AislamientoYMatrizRbacTest` no perdió celdas.
- [ ] Confirmé que este corte **no** tiene review nativa aprobada.

---

## usuario

Módulo de cuentas del personal: la colección cuelga de la organización
(`/api/v1/organizaciones/{organizacionId}/usuarios`) y el ítem es plano. Esta nota cubre la forma del
correo y los datos de la persona que el alta y la edición piden desde la entrega de «alta de cuentas»;
el resto de las decisiones del módulo vive en el Javadoc de `UsuarioController` y de
`UsuarioRequest`.

### Decisiones

1. **El correo de la cuenta valida su forma; el del paciente no, y no es una contradicción.**
   `usuario.email` es el **identificador de inicio de sesión**: una cuenta creada con `juan@` nacía
   sin que nadie pudiera entrar con ella, y el sistema no lo avisaba en ningún punto.
   `paciente.email` es un **dato de contacto** opcional: si está mal, no se puede escribir, pero la
   ficha sigue siendo válida y el paciente se atiende igual. Esa es la decisión 3 del módulo de
   paciente (5-nov-2026), que **sigue vigente y no se toca**; lo que se acota ahora es su alcance,
   porque este módulo heredó el párrafo del dato de contacto sin considerar que su propio dato
   había cambiado de función (decisión de producto, 18-nov-2026).
   La regla es **estructural, no la RFC completa**: una parte local, una `@`, un dominio y un punto
   con al menos dos letras después (`algo@dominio.mx`). No comprueba que la dirección exista —eso es
   del servicio de identidad, que es quien autentica— ni impone longitudes de la parte local. Se
   aplica en el alta y en la edición, porque las dos operaciones comparten un único
   `UsuarioRequest`; vive en `PatronesDeFormato.CORREO_CUENTA`, con espejo en
   `frontend/src/lib/patronesDeFormato.ts`, y la pantalla la repite antes de enviar con el error
   junto al campo del correo. Acepta mayúsculas a propósito: la normalización a minúsculas ocurre
   **después** de validar (`Usuario.normalizarEmail`), así que rechazarlas dejaría fuera correos
   válidos. Los correos que ya existen —`admin@dev-auth.local`, `medico@dev-auth.local`,
   `recepcion@dev-auth.local`, `paciente@dev-auth.local`, `ejemplo@gmail.com`— pasan todos, y la
   semilla del emisor con dominio sintético no se queda afuera. [Probada: `UsuarioControllerTest`
   (un 400 por cada caso inválido y un 201/200 por cada válido, en el alta y en la edición) y
   `UsuariosPage.validacion.test.tsx` (un correo inválido no llama a la API; uno válido sale tal
   como se escribió).]
   La pantalla usa `type="text"` con `inputMode="email"` en ese campo: con `type="email"` el
   navegador rechazaba por su cuenta varios de esos correos con un aviso en su propio idioma y la
   regla del proyecto —con su mensaje en español— nunca llegaba a verse. Si el backend rechaza
   igual, su mensaje se muestra con `mensajeDelBackend`, como en los demás formularios.

2. **El alta pide el nombre completo (obligatorio) y el teléfono (opcional) de la persona**
   (S1-S5). El administrador creaba cuentas con correo y rol, sin un solo dato de la persona, y la
   lista del personal mostraba solo el correo: la cuenta se leía como un identificador y no como
   alguien que trabaja en la clínica. Los dos campos van en el **mismo `UsuarioRequest`** del alta y
   de la edición, así que la validación no diverge entre las dos operaciones, y la respuesta los
   devuelve en `UsuarioResponse` para que la pantalla no necesite una segunda consulta (S3).
   - **Formato:** el nombre usa `PatronesDeFormato.TEXTO_SIN_DIGITOS` —la regla de las personas: en
     el nombre de quien administra, recibe o atiende un número no es parte del nombre— y el teléfono
     usa `PatronesDeFormato.TELEFONO`, el mismo de médico y paciente. Las dos son las reglas
     compartidas, con espejo en `frontend/src/lib/patronesDeFormato.ts`, y la pantalla las repite
     antes de enviar con el mensaje junto al campo (S7).
   - **Persistencia:** `usuario.nombre` y `usuario.telefono` existen desde la **V10**, nulables. No
     hay migración nueva y no se tocó ninguna anterior (S2).
   - **Un solo camino de alta:** el nombre viaja dentro del request, así que
     `UsuarioService.crear(organizacionId, tenantId, request)` lo persiste sin parámetros extra y
     **se retiró la sobrecarga de `UsuarioMapper.aEntidad` que creaba la cuenta con `null`**: no
     queda una ruta que pueda crear una cuenta sin nombre por olvido. `crearAdministrador` —el
     camino del registro público— arma el request con el nombre y sin teléfono, de modo que las dos
     rutas escriben la fila por el mismo mapeo. La entidad tiene un único constructor de negocio con
     los dos campos: una cuenta sin nombre solo puede nacer declarando `null` de forma explícita, que
     es el estado de las filas anteriores y lo que los fixtures declaran.
   - **La lista muestra personas (S4):** la columna «Persona» pinta el **nombre** como dato
     principal y el **correo como secundario** —sigue siendo el identificador con el que se inicia
     sesión—. La búsqueda encuentra por nombre y por correo.
   - **Las cuentas anteriores no se rellenan (S4):** las creadas antes de esta entrega tienen
     `nombre` nulo y la lista las muestra **con el correo**, sin derivar un nombre de la dirección
     (`pablo@correo.mx` **no** se convierte en «Pablo»). Un dato inventado es peor que el dato
     ausente, y es la misma regla que la V10 declaró al hacer las columnas nulables.
   - **Editar también lo pide (S5):** el formulario de edición prellena nombre y teléfono, y **el
     nombre es obligatorio para guardar**. Consecuencia asumida: editar una cuenta anterior obliga a
     completarle el nombre, igual que el paciente con CURP duplicada obliga a corregirla al guardar.
     Un nombre nulo guardado en la edición no pisa el anterior: el `PUT` reemplaza los cinco campos.
   - **El registro público no cambia (S6):** sigue pidiendo el nombre de quien administra y no pide
     teléfono; su cuenta nace con `telefono` nulo.
   - **El formulario lleva `noValidate`**, igual que el registro de clínica: con el atributo
     `required` el navegador bloqueaba el envío con su propio aviso —en el idioma del navegador y sin
     llegar al formulario—, y la regla del proyecto quedaba invisible. Con `noValidate` el mensaje es
     el de la pantalla, en español y junto al campo, incluida la obligatoriedad del correo.

### Riesgos declarados

- **Un correo con forma válida que no exista sigue siendo posible**: la forma no es la existencia.
  La cuenta quedará creada y el rechazo lo dará el servicio de identidad al iniciar sesión, fuera de
  este borde.
- **La regla está escrita dos veces** —Java y TypeScript— y solo las pruebas de los dos lados
  detectan un desajuste; los dos archivos tienen que cambiar juntos. Vale también para el nombre de
  persona y el teléfono: `PatronesDeFormato` y `patronesDeFormato.ts` son el mismo contrato.
- **El correo del paciente sigue sin regla de formato** (decisión 3 del módulo de paciente). Quien
  lea este módulo y generalice la validación al dato de contacto revierte una decisión que no es
  suya.
- **La barra lateral sigue mostrando el correo.** Mostrar el nombre ahí exige llevarlo a la sesión, y
  la sesión se arma con el token, que no lo trae. Es la misma conversación que el nombre de la
  clínica: o se consulta, o viaja como claim. Queda **fuera de alcance** de esta entrega, declarado
  en la spec.
- **El nombre no es único ni identificador.** Dos personas con el mismo nombre son dos cuentas; el
  correo sigue siendo lo que identifica la fila y la unicidad por organización no cambió.
- **Toda cuenta nacida por el alta lleva nombre, pero la base no lo impone.** La obligación vive en el
  DTO —una columna `NOT NULL` habría exigido inventar un valor para las filas anteriores—, así que
  una inserción por SQL directo sigue pudiendo dejar `nombre` nulo. La pantalla lo tolera a
  propósito: la muestra por correo.

### Verificación registrada

- Backend: `cd backend && env -u AUTH_PUBLIC_KEY ./mvnw -q test` → **942 tests** (62 clases), 0 fallos,
  0 errores, 0 omitidos (antes de esta tarea: 921).
- Frontend: `pnpm.cmd test` → **278 tests** (antes: 267), `pnpm.cmd build` y `pnpm.cmd lint` sin
  errores.
- Compuerta de seguridad: `sh scripts/verificar-seguridad.sh` → sin cambios (esta entrega no agrega
  rutas ni toca la matriz).

---

## onboarding

Alta pública de una clínica desde la landing: `POST /api/v1/onboarding/registro-clinica` crea la
organización y su primer administrador en **una sola transacción**, y
`GET /api/v1/onboarding/planes` publica las etiquetas y los límites de cada plan. Las dos son las
únicas rutas públicas de la API aparte de la documentación, y la primera es la única escritura
pública que existe.

### Decisión 1 — La ruta y la respuesta las fija el cliente, no el servidor

El formulario de la landing ya existía y ya posteaba a `/onboarding/registro-clinica` esperando
`{ organizacionId, nombreClinica }`. El servidor se implementó **contra ese contrato**, sin renombrar
la ruta ni ampliar la respuesta: `RegistroResponse` tiene exactamente esos dos campos y ningún dato de
autenticación. No se emite cabecera `Location`: el recurso creado está detrás de la matriz
(leer la organización exige un token de su propio tenant y quien se registra todavía no tiene sesión),
así que apuntaría a una ruta que responde `401`.

`POST /api/v1/organizaciones` **sigue en `denyAll()`**. Un endpoint público que crea organizaciones
sueltas permite llenar la base de clínicas sin administración; el alta de la landing crea las dos
filas o ninguna.

### Decisión 2 — Una transacción, con las dos escrituras reutilizando lo que ya existía

`OnboardingService.registrar` es el **único** punto con `@Transactional`. Dentro llama a:

- `OrganizacionService.crearParaRegistro` — la organización, con su plan y su slug. Reutiliza
  `OrganizacionMapper.aEntidad`, el mismo camino del alta de administración.
- `UsuarioService.crearAdministrador` — la cuenta, por el mismo camino que `UsuarioService.crear`:
  rol `ADMIN`, `auth_user_id` nuevo, sin médico y correo comprobado dentro de la organización. **No
  hay una segunda forma de crear un administrador**; el registro público no arma una entidad por su
  cuenta.

`OnboardingRollbackTest` prueba el fallo a mitad: se sustituye solo `UsuarioService` por un doble que
**afirma desde dentro de su propia llamada que la organización ya está escrita** (así se demuestra
que la fila intermedia existió) y después lanza. La aserción final es que la organización desapareció
y que el conteo de organizaciones y cuentas quedó igual: sin la transacción, la clínica habría
quedado sin nadie que pudiera entrar a administrarla.

### Decisión 3 — La celda pública es exacta, y se prueba por lo que **no** abre

En `SecurityConfig` las dos celdas se declaran con verbo y ruta exactos, sin comodines:

| Operación | Celda |
|---|---|
| `POST /api/v1/onboarding/registro-clinica` | `permitAll()` |
| `GET /api/v1/onboarding/planes` | `permitAll()` |

`OnboardingRutasPublicasTest` fija tres cosas, y el orden importa:

1. Las dos celdas responden **sin token** (201 y 200) y el alta escribe de verdad las dos filas.
2. Ninguna otra escritura se abrió: sin token, `POST /organizaciones`, `PUT|DELETE
   /organizaciones/{id}`, `POST /organizaciones/{id}/{consultorios|medicos|pacientes|usuarios}`,
   las cuatro reactivaciones y `PUT /pacientes|usuarios/{id}` responden `401` con el contrato de
   error y no dejan filas. `POST /organizaciones` sigue además `403` para `ADMIN`.
3. La celda no es un prefijo: `GET` sobre la ruta de alta, `POST` sobre el catálogo, un segmento de
   más (`/registro-clinica/otra-cosa`) y la ruta padre (`/api/v1/onboarding`) quedan cerrados.

Las dos rutas viven en su propia constante, `RUTAS_PUBLICAS_DE_ONBOARDING`, y no dentro de
`RUTAS_PUBLICAS`: esa constante se aplica con un matcher único sin verbo, y el onboarding necesita
`POST` solo para el alta y `GET` solo para el catálogo. La compuerta de CI
(`scripts/verificar-seguridad.sh`) acepta el **nombre completo** de la constante como motivo, y
compara identificadores completos y no subcadenas: `RUTAS_PUBLICAS_DE_ONBOARDING` contiene
`RUTAS_PUBLICAS`, así que una búsqueda por subcadena habría aceptado también un invento como
`RUTAS_PUBLICAS_DE_MAS`, es decir una ruta pública abierta sin que nadie lo hubiera decidido. Las
pruebas de la compuerta cubren los dos lados (el nombre exacto pasa; los nombres que solo contienen
un motivo fallan). Ver ADR-008.

### Decisión 4 — El slug se deriva del nombre y la unicidad la sostiene la base

`organizacion.slug` es `VARCHAR(60)` y **ya era única** desde la V2 (`organizacion_slug_key`), así que
no hizo falta migrar nada para eso. `GeneradorDeSlug` compone el texto: descompone los acentos
(`NFKD`), descarta las marcas, pasa a minúsculas, cambia toda racha de caracteres no alfanuméricos por
un guion y recorta a 60 sin dejar un guion colgando. Si el nombre no aporta ninguna letra latina ni
dígito, cae en `clinica`.

`OrganizacionService.slugDisponible` consulta la tabla y, si el base está tomado, prueba `-2`, `-3`…
El sufijo se reserva **antes** de recortar, para que `base-12` quepa completo y el sufijo no se
pierda. La búsqueda no filtra por `activo`: un slug sigue ocupado aunque su organización esté dada de
baja. La restricción única de la base es la última palabra en una carrera entre dos registros
simultáneos (ver riesgos).

### Decisión 5 — El plan se persiste como lo eligió la persona; `ENTERPRISE` ya existía

La spec se contradecía sobre el plan: S2 decía que el endpoint lo recibe y S4 que la organización nace
con `CLINICA`. Se resolvió **respetando la elección** (decisión de producto, 19-nov): el `plan` del
cuerpo se valida contra `PlanTipo` y se persiste tal cual. El Javadoc de `RegistroRequest` lo dice
explícitamente para que nadie lo «simplifique» a una constante.

`ENTERPRISE` **ya estaba** en el enum `PlanTipo` y en el `CHECK organizacion_plan_check` de la V1. No
se agregó ninguna migración para el plan; lo único nuevo es que el enum lleva la etiqueta y los
límites de cada plan —1/1, 10/6, sin tope— y el catálogo público los publica desde ahí. Un límite
`null` significa «sin tope» y se publica como `null`, no como un número enorme.

### Decisión 6 — El nombre y el teléfono del trabajador se guardan (V10)

`V10__usuario_nombre.sql` agrega dos columnas **nulables** a `usuario`:

- `nombre VARCHAR(120)` — el nombre de la persona que administra la clínica. El registro público lo
  pide y lo valida; la obligación vive en el DTO del alta y no en la tabla. El alta administrativa de
  cuentas lo escribe por el mismo camino desde la entrega de «alta de cuentas» (ver la nota del
  módulo `usuario`).
- `telefono VARCHAR(20)` — el contacto del trabajador, con el mismo tipo que el de médico y el de
  paciente. **El registro público no lo pide** (su formulario no tiene ese campo), así que las cuentas
  que crea el onboarding nacen con `telefono` nulo; el alta administrativa de cuentas ya lo captura
  como opcional. La asimetría entre las dos rutas es deliberada y está acotada: el nombre lo piden
  las dos, el teléfono solo la administrativa.

Las dos son nulables porque las cuentas anteriores no tienen esos datos y no hay de dónde derivarlos,
y porque ninguno identifica a la cuenta —ese es el correo— ni participa en una unicidad. No se
modificó ninguna migración anterior. Los `COMMENT` de las columnas describen **la regla** («nulo en
las cuentas anteriores a la V10», «obligatorio en las altas nuevas»), no el estado pasajero del
código: un comentario que dice «todavía no» envejece y nadie vuelve a corregirlo.

Las dos reglas de nombre son distintas a propósito: el **nombre de la clínica** usa la regla de los
locales (`NOMBRE_DE_LOCAL`, renombrada desde `NOMBRE_DE_CONSULTORIO` porque ya no es solo del
consultorio) y admite dígitos si hay al menos una letra; el **nombre de la persona** usa la regla de
las personas (`TEXTO_SIN_DIGITOS`). Aplicarlas al revés dejaría entrar «Administrador 123» o echaría
fuera «Consultorio 2».

### Decisión 7 — La contraseña se pide, se valida en el cliente y no viaja

El formulario conserva contraseña y confirmación y valida que coincidan, pero **no las envía**:
`cuerpoDeRegistro` arma solo `{ nombreClinica, plan, nombreAdmin, correoAdmin }` y una prueba afirma
que el cuerpo no tiene `password`, `confirmarPassword`, `maxMedicos` ni `maxConsultorios`. El DTO del
backend tampoco las declara, así que no hay campo que las reciba ni log que las escriba. Después de
registrar, la pantalla dice con qué entrar —su correo y `DEV_AUTH_PASSWORD` del entorno— y aclara que
la contraseña escrita no se guardó, porque quien la escribió va a intentar usarla.

Los campos que la base no puede guardar salieron del formulario (S2 bis): `maxMedicos` y
`maxConsultorios` se muestran en solo lectura según el plan, y `nombreCompleto` pasó a
`nombreAdmin`, que sí se persiste.

### Deuda declarada: abuso del endpoint público (S9)

**Un endpoint público que crea filas es un objetivo evidente de spam.** Por decisión de producto
queda **fuera de alcance** para esta entrega: no hay captcha, ni límite de tasa, ni verificación de
correo, ni cuota por origen. Cualquiera puede llamar `POST /api/v1/onboarding/registro-clinica` en
bucle y crear organizaciones y cuentas `ADMIN` con correos inventados.

Consecuencias conocidas, para que no se lean como sorpresas:

- La base puede llenarse de clínicas basura; no hay purga ni panel de moderación.
- Como el correo es único **por organización**, un mismo correo puede repetirse sin límite entre
  clínicas.
- El slug único hace que un ataque con nombres repetidos genere sufijos crecientes (`-2`, `-3`, …),
  cada uno con su propia consulta.

Mitigación mínima cuando se priorice: límite de tasa por origen en el proxy, captcha en el formulario
y verificación de correo antes de habilitar el acceso. **No está hecho y no se declara como hecho.**

### Límites del plan: publicados, todavía no aplicados

Los límites se publican y la pantalla los muestra, pero **ningún punto del sistema los hace cumplir**
hoy: crear un médico o un consultorio no comprueba la cuota del plan. Esta tarea publica el dato y
retira los campos del formulario; el control de cuotas es una tarea aparte y no se simuló con una
validación a medias.

### Riesgos declarados

- **Carrera de slug.** Dos registros simultáneos con el mismo nombre pueden pasar los dos la
  comprobación y el segundo choca contra `organizacion_slug_key`: recibe un error de integridad, no
  un slug duplicado. No hay reintento automático; el caso es improbable y el fallo es seguro (no
  corrompe nada).
- **`usuario.nombre` lo escriben las dos rutas de alta** —el registro público y el alta
  administrativa de cuentas—, y el teléfono solo la administrativa, que lo pide como opcional. La
  barra lateral sigue mostrando el correo: llevar el nombre a la sesión exige el token o una consulta
  aparte, y queda fuera de alcance (declarado en la nota del módulo `usuario`).
- **El nombre del administrador no se devuelve** en `RegistroResponse` —el formulario ya lo conoce y
  ampliar la respuesta de un endpoint público no aportaba nada—, pero **sí viaja en
  `UsuarioResponse`**, que es la respuesta de la administración de cuentas (S3 de la entrega de alta
  de cuentas).
- **La asimetría de la V10 quedó cerrada**: los `COMMENT` de las columnas y la nota de esta decisión
  describen la regla («nulo en las cuentas anteriores», «obligatorio en las altas nuevas») y ya no un
  estado pasajero del código.
- **La regla de nombre de local está escrita dos veces** —Java y TypeScript— igual que la del correo;
  los dos archivos tienen que cambiar juntos.
- **`MigracionV9SqlDirectoTest` cambió de «exactamente 9 migraciones» a «al menos 9»**: la serie crece
  con cada migración nueva y una igualdad la rompía sin que el esquema de la V9 hubiera cambiado.

### Verificación registrada

- Compuerta de seguridad: `sh scripts/verificar-seguridad.sh` → OK, 5 ocurrencias de `permitAll()`
  revisadas; `sh scripts/verificar-seguridad.test.sh` → 29 casos, 0 fallos.
- Backend: `cd backend && env -u AUTH_PUBLIC_KEY ./mvnw -q test` → **921 tests** (62 clases), 0 fallos, 0 errores,
  0 omitidos (antes de esta tarea: 882). Los conteos de las entregas siguientes están en sus propias
  notas; el número de esta entrada es el de este corte.
- Frontend: `pnpm.cmd test` → **267 tests** (antes: 258), `pnpm.cmd build` y `pnpm.cmd lint` sin
  errores. El detalle por comando está en la entrega de la tarea.

### Checklist de lectura

- [ ] Confirmé que `POST /organizaciones` sigue cerrado y que ninguna otra escritura quedó pública.
- [ ] Confirmé que la organización y el administrador se crean en una transacción, y vi la prueba del
      rollback.
- [ ] Confirmé que las únicas migraciones nuevas son la V10 y que no se tocó ninguna anterior.
- [ ] Confirmé que la contraseña no viaja y que la pantalla explica con qué entrar.
- [ ] Confirmé que la deuda de abuso (S9) está declarada y **no** resuelta.

---

## cita

Módulo 07, el primero de la fase H5. Cubre el ciclo de la cita —alta, consulta, agenda por médico, cambio
de estado, cancelación con motivo y reprogramación— y **no** el expediente ni la nota clínica (módulo 08),
ni pagos, adjuntos, notificaciones o interfaz. La fuente de negocio es la tarjeta 07 v2, revisada y
aprobada el 2026-12-10; lo que sigue dice qué se decidió, por qué y qué queda abierto o sin verificar.

### Alcance: seis rutas y la migración V12

| Método | Ruta | Respuesta |
|---|---|---|
| `POST` | `/api/v1/organizaciones/{organizacionId}/citas` | 201 + `Location: /api/v1/citas/{id}` |
| `GET` | `/api/v1/medicos/{medicoId}/citas?desde=…&hasta=…` | 200 (agenda del médico, rango semiabierto obligatorio) |
| `GET` | `/api/v1/citas/{id}` | 200 |
| `PATCH` | `/api/v1/citas/{id}/estado` | 200 |
| `POST` | `/api/v1/citas/{id}/cancelar` | 200 |
| `POST` | `/api/v1/citas/{id}/reprogramar` | 201 + `Location` de la cita nueva |

La colección cuelga de su dueño inmediato y el ítem va plano (ADR-005): el alta cuelga de la
**organización** —una cita toca paciente, médico y consultorio, y ninguno es su dueño único—, la agenda del
**médico** —como `/medicos/{id}/horarios`— y los cuatro verbos del ciclo sobre el ítem.
`V12__cita_estado_atendida_cancelacion_y_origen.sql` es la única migración del módulo: amplía los dos
`CHECK` (estado y `cancelada_por`), agrega `motivo_cancelacion` y `cita_origen_id`, y es **aditiva en
datos** —solo acepta valores nuevos y añade columnas nulables, sin reescribir una sola fila—. Los `CHECK`
se reemplazan con `DROP` + `ADD` porque ni PostgreSQL ni H2 los amplían en sitio.

### Decisión 1 — `ATENDIDA` llega por migración aditiva, no como estado derivado

**Contexto.** El `CHECK` de V1 cerraba el ciclo en cinco valores y una cita atendida solo podía quedar como
`CONFIRMADA`: la agenda no distinguía una consulta que ocurrió de una que sigue pendiente.

**Decisión.** Sexto valor en el `CHECK`, columna nueva ninguna, y `EstadoCita` como espejo exacto del
`CHECK` **en el orden en que la migración lo declara**. `ATENDIDA` lo escribe `PATCH /estado`; nada lo
deduce.

**Por qué no un estado derivado.** Derivarlo de la fecha (`fecha_hora` en el pasado ⇒ atendida) marcaría
como atendida toda cita que nadie registró, que es justo la que hay que ver; y derivarlo de una columna
nueva (`atendida_en`) obligaría a repetir la regla en cada lectura, en cada respuesta y en cada listado.
El `CHECK` es la fuente de verdad del conjunto de estados y la migración aditiva lo amplía sin tocar filas:
una cita `CONFIRMADA` de ayer no cambia de estado por migrar.
[Probada: `CitaRepositoryTest.migracion_shouldWidenBothChecksAndAddTheTwoNullableColumns` y
`CitaServiceTest` (el cambio `CONFIRMADA → ATENDIDA` y el rechazo de las aristas que no salen de la matriz).]

### Decisión 2 — Los terminales son inmutables, y por dos caminos distintos

**Contexto.** `ATENDIDA`, `NO_ASISTIO`, `CANCELADA` y `REAGENDADA` cierran el ciclo: la cita ya ocurrió, ya
se canceló o ya fue reemplazada.

**Decisión.** La matriz de transiciones es un mapa cuyas **claves son los orígenes**: los terminales no
figuran como origen, y un estado ausente devuelve el conjunto vacío en vez de admitir una arista por
omisión. `PATCH /estado` con `CANCELADA` responde **400 en cualquier estado** —esa arista solo la ejecuta
`POST /{id}/cancelar`, que exige un motivo que el cambio de estado no transporta— y cualquier otra arista
fuera de la matriz responde **409**. Cancelar una cita muerta y reprogramar una cancelada o ya reagendada
responden **409** sin tocar la fila. `REPROGRAMAR` sí admite una original **atendida** o **no asistida**: la
cita nueva se crea y la original **se queda tal cual**, que es la otra mitad de la decisión 3.

**Por qué.** Un estado terminal no es un estado más: es el registro de lo que pasó. Permitir volver atrás
borraría la historia que el expediente va a necesitar, y el 400 del `PATCH` no es un tecnicismo —cancelar
sin motivo deja una fila que no explica nada a quien tenía la cita—. El 409 en cambio dice «la petición
está bien, el recurso ya no admite esto». [Probada: `CitaServiceTest` (las cuatro aristas rechazadas, el
`CANCELADA` por `PATCH` y la reprogramación de una terminal) y `CitaControllerTest` (400 y 409 con
`ErrorResponse`).]

### Decisión 3 — Reprogramar crea una cita nueva enlazada; la original no se mueve

**Contexto.** Cuatro tablas referencian `cita` y el expediente cuelga de ella: mover `fecha_hora` en la fila
reescribe lo que ocurrió y deja al expediente apuntando a una consulta que cambió de día.

**Decisión.** `POST /{id}/reprogramar` crea otra fila con `cita_origen_id` hacia la original. Paciente,
médico y motivo se **copian** del origen —el cliente solo elige fecha y consultorio— y la duración se hereda
del bloque de horario de la fecha nueva. La original pasa a `REAGENDADA` si estaba viva (`SIN_CONFIRMAR` o
`CONFIRMADA`) y se queda tal cual si ya era terminal. `fecha_hora` es `updatable = false` en la entidad y
`cita_origen_id` se fija en el constructor: el vínculo no se puede corregir después sin reescribir la
cadena de atenciones.

**Por qué.** La fila original *es* el registro de lo que pasó; la nueva es la cita vigente. `cita_origen_id`
**no es única** a propósito: la cadena de reemplazos es un árbol —una cita no asistida puede volver a
reprogramarse— y una restricción única habría convertido el árbol en una lista. [Probada:
`CitaServiceTest` (crea la nueva, deja la original `REAGENDADA` sin moverla y conserva intacta una terminal)
y `CitaRepositoryTest` (el vínculo persiste, la columna es nulable y un origen inexistente viola la FK).
Que el vínculo no sea único es una decisión de la migración —declara la FK y ningún `UNIQUE`—, no una
aserción de las pruebas.]

### Decisión 4 — El motivo de la cancelación tiene columna propia

**Decisión.** `motivo_cancelacion` (`TEXT`, nulable, V12), separada de `motivo`, que sigue siendo el motivo
clínico de la consulta y que la cancelación **no toca**. El cuerpo de la cancelación lleva un único campo
obligatorio (`@NotBlank`) y sin límite de longitud, porque la columna es `TEXT`.

**Por qué.** Concatenar la razón de la baja dentro de `motivo` mezclaba dos datos con dueños distintos: el
motivo clínico lo escribe quien agenda y sobrevive a la cancelación; la razón de la baja la escribe quien
cancela y solo tiene sentido con `cancelada_en` y `cancelada_por`. Una columna compartida impediría además
leer «por qué se canceló» sin parsear texto libre. [Probada: `CitaServiceTest` («escribe su motivo, la
fecha y la categoría sin tocar el motivo clínico») y `CitaRepositoryTest` (la columna existe y es nulable
tras migrar).]

### Decisión 5 — La fila guarda la categoría; la bitácora, el usuario

**Contexto.** `cancelada_por` guardaba tres categorías (`PACIENTE`, `ADMIN`, `MEDICO`) y el mostrador no
tenía ninguna: una cancelación de recepción se guardaba como `ADMIN` y **la fila mentía sobre el papel de
quien canceló**.

**Decisión.**

- V12 amplía el `CHECK` con **`RECEPCIONISTA`** y el enum `CanceladaPor` es su espejo exacto. **No** se
  agrega `cancelada_por_usuario_id`.
- La categoría se deriva **del rol del token**, nunca del cuerpo; un rol sin categoría en el `CHECK`
  responde **403** con su propio mensaje, no revienta como `IllegalArgumentException` y llega como 500.
- El usuario concreto vive en la **bitácora** (ADR-014): `AccionAuditada` y `RecursoAuditado` se
  extendieron con las cuatro acciones del ciclo —alta, cambio de estado, cancelación y reprogramación— y
  cada operación con éxito emite un evento con actor, tenant, recurso e identificador. La reprogramación
  emite **un** evento, por la cita nueva, con la reemplazada como segundo id (`ObjetoAuditado.Reemplazo`):
  sin él, la bitácora diría que se reprogramó una cita sin decir cuál. Un rechazo no emite, y el fallo del
  destino lo absorbe `EmisorDeAuditoria`.
- La categoría `MEDICO` del `CHECK` **se conserva** aunque hoy ninguna ruta la produzca: la cancelación es
  del mostrador y la administración (decisión 9), y el valor queda para el día que el médico cancele la
  suya. `CitaService` la sigue derivando del rol porque esa función es una tabla de rol a categoría y no una
  regla de autorización; retirarla dejaría el enum y el `CHECK` sin su espejo.

**Por qué.** Dos preguntas distintas, dos sitios: la fila responde **qué papel** canceló —lo que se lee en
la agenda y en el reporte— y la bitácora responde **quién** —lo que se consulta cuando hay que reconstruir
un hecho—. Duplicar la identidad de la cuenta en la fila habría dejado dos verdades sobre el mismo hecho y
un `JOIN` a `usuario` en cada lectura de agenda. [Probada: `AuditoriaDeCitasTest` (11 casos: las cuatro
acciones, el rechazo que no emite, el 404 y el 403 que no emiten, el registrador que falla sin romper la
operación y la línea sin datos del paciente ni motivos), `CitaServiceTest` (la categoría sale del rol y el
rol sin categoría responde como permiso denegado) y `CitaRepositoryTest` (el `CHECK` ampliado acepta
`RECEPCIONISTA`).]

### Decisión 6 — 400 para los datos, 409 para el estado del recurso

| Respuesta | Casos |
|---|---|
| **400** | fecha que no es futura; fecha fuera de todo bloque de horario del médico; solapamiento con otra cita viva; rango de agenda invertido o vacío; `CANCELADA` por `PATCH /estado`; motivo vacío; formato inválido |
| **409** | paciente, médico o consultorio dados de baja; transición fuera de la matriz, incluidas todas las que parten de un estado terminal; cancelar una cita que ya terminó su ciclo; reprogramar una cancelada o ya reagendada |

**Por qué.** La misma regla que fijaron los módulos 02 a 05: el 400 dice «la petición está mal» y el 409
dice «la petición está bien y el recurso no admite esto ahora». Poner 409 en el solapamiento o en la fecha
pasada obligaría al cliente a distinguir un conflicto transitorio de un error suyo; poner 400 en un
consultorio dado de baja le pediría corregir un cuerpo que ya está correcto. El orden de las
comprobaciones también es contractual: fecha → bloque → solapamiento → recursos activos, porque el bloque
es el que dicta la duración que el solapamiento necesita, y porque un fallo de datos no debe depender de
lecturas de estado. [Probada: `CitaControllerTest` (cada status con su `ErrorResponse`) y
`CitaServiceTest` (los seis rechazos **sin guardar**).]

### Decisión 7 — La franja se interpreta en la zona de la clínica

**Decisión.** El instante se guarda tal cual, pero al buscar el bloque de horario que lo contiene se
convierte a la zona de la clínica (`app.citas.zona-horaria`, por omisión `America/Mexico_City` en la
configuración versionada) y el día de la semana se traduce a la convención del esquema, `0=Domingo …
6=Sábado`. La propiedad ausente toma la zona del despliegue; la propiedad **en blanco o inválida aborta el
arranque** en vez de caer a UTC, y el mensaje nombra la propiedad y la decisión.

**Por qué.** Los bloques de horario están en hora local, en `TIME` sin zona: compararlos contra el instante
en UTC rechazaría una cita de las 09:00 como si fuera de las 15:00, y con el horario de verano la misma
cita caería en el bloque equivocado dos veces al año. Una zona mal escrita es un error de despliegue, no un
caso de negocio: degradar a UTC en silencio produciría una agenda corrida sin que nada falle. La conversión
vive en el servicio y no en el DTO porque un record de transporte no conoce la configuración del
despliegue. [Probada: `CitaServiceTest` («la franja se interpreta en la zona de la clínica y respeta su
horario de verano», «sin la propiedad… zona del despliegue» y «una zona horaria inválida o en blanco aborta
la construcción»).]

### Decisión 8 — Precedencia del médico: claim → vínculo → 403

**Contexto.** El rol `MEDICO` dice qué puede hacer, no **a qué médico** pertenece: sin eso, cualquier médico
podría operar la agenda de un colega.

**Decisión.** Una sola función resuelve al médico del actor con precedencia declarada: el claim `medicoId`
del token —lo que ya comparan horarios y consultorios asignados—, y si no viene, `usuario.medico_id` acotado
a la organización; sin ninguna de las dos fuentes, **403** con su propio mensaje. El orden de las capas es
tenant del path (403, sin leer la base) → pertenencia del recurso (**404**, nunca 403, para no confirmar que
existe en otra clínica) → propiedad de la agenda (403).

**Por qué.** La resolución por claim es una decisión de autorización y el vínculo es un dato de la clínica:
corregirlo surte efecto sin esperar a que caduque un token, y el emisor de staging todavía no confirma que
emita el claim. El 404 antes del 403 es deliberado: un 403 sobre un id ajeno confirmaría su existencia. Y
sin ninguna fuente se falla cerrado en vez de asumir que el médico es el primero de la organización.
[Probada: `CitaServiceTest` («el claim manda sobre el vínculo de la base», «con claim, la agenda de otro
médico sigue respondiendo 403 sin consultar la base», «un médico sin vínculo… 403 con su propio mensaje») y
`AislamientoYMatrizRbacTest` (las celdas de los tres roles contra la cadena y la base).]

### Decisión 9 — El médico registra la atención; el ciclo lo decide el mostrador

**Contexto.** La tarjeta fija la matriz: `ADMIN` y `RECEPCIONISTA` operan la agenda completa, `MEDICO` lee
la suya y **solo** marca `ATENDIDA`/`NO_ASISTIO`, y `PACIENTE` queda cerrado. La primera implementación le
dio al médico las seis operaciones sobre su propia agenda: leer y registrar, pero también agendar,
confirmar, cancelar y reprogramar.

**Decisión.** Dos capas, cada una donde puede decidir:

| Verbo | `ADMIN` | `RECEPCIONISTA` | `MEDICO` |
|---|---|---|---|
| `POST /organizaciones/{id}/citas` | sí | sí | **403** |
| `GET /medicos/{id}/citas` | sí | sí | solo la suya |
| `GET /citas/{id}` | sí | sí | solo las suyas |
| `PATCH /citas/{id}/estado` | toda la matriz | toda la matriz | solo `ATENDIDA`/`NO_ASISTIO`, solo las suyas |
| `POST /citas/{id}/cancelar` | sí | sí | **403** |
| `POST /citas/{id}/reprogramar` | sí | sí | **403** |

- La **cadena** cierra el alta, la cancelación y la reprogramación a `ADMIN` y `RECEPCIONISTA`; la agenda,
  la consulta por id y el cambio de estado siguen con los tres roles.
- El **servicio** cierra el estado: un `MEDICO` que pide otro destino en su propia cita recibe **403** con
  `OperacionDeCitaNoPermitidaParaElRolException`, cuyo mensaje nombra los dos estados que sí registra.
- La propiedad se comprueba antes que el rol (decisión 8): el 403 de una cita de un colega es el de la
  **agenda**, no el del rol, con su propio motivo.

**Por qué 403 y no el 409 de la matriz.** El estado pedido puede ser válido —`CONFIRMADA` lo es para
administración y recepción—, así que lo que falta no es una arista sino el permiso: un 409 diría «el recurso
no admite esto» y mandaría a corregir el estado en lugar de la cuenta. Y por qué en el servicio y no solo en
la cadena: la celda del `PATCH` es compartida por los tres roles, así que la única capa que puede distinguir
**qué estado** pide un médico es el servicio, que es donde ya vive la propiedad de la agenda.

**Consecuencia asumida, y deliberada.** Como `SIN_CONFIRMAR → CONFIRMADA` deja de ser una operación del
médico, marcar `ATENDIDA` exige que la cita esté confirmada antes. La agenda del médico registra lo que
ocurrió; no mueve la cita de estado por su cuenta.

Se evaluó permitir `SIN_CONFIRMAR → ATENDIDA` para el médico, porque hoy nadie más que administración o
recepción confirma, y se decidió **no** hacerlo (2026-12-10): en la fase siguiente **el paciente confirma su
propia cita**, y con ese rol activo la matriz estricta deja de ser un hueco y pasa a ser el flujo correcto —
el paciente confirma, el médico registra la atención. Abrir la arista ahora obligaría a cerrarla después, y
el cambio de criterio quedaría en el historial como una corrección en vez de como una decisión. [Probada: `CitaControllerTest` (403 al agendar,
cancelar y reprogramar, sin llegar al servicio, y 403 con el motivo del rol al pedir `CONFIRMADA` y
`CANCELADA`), `CitaServiceTest` (el médico marca `ATENDIDA` y `NO_ASISTIO` en la suya; cualquier otro
destino lanza el tipo del rol sin guardar) y `AislamientoYMatrizRbacTest` (las tres celdas del médico de
extremo a extremo, las tres denegadas y los conteos de la matriz).]

### Decisión 9bis — Se revierte a propósito: el médico sí se salta `CONFIRMADA` (2026-12-15)

**Contexto.** Al probar el módulo de expediente apareció el caso que la decisión 9 ya había previsto:
una cita del día nunca fue confirmada por recepción y su hora pasó, así que quedó atascada en
`SIN_CONFIRMAR` para siempre — el médico tenía al paciente enfrente y no podía registrar la atención
ni documentar la consulta.

**Decisión.** Se revierte a propósito el criterio de la decisión 9: la fase donde el paciente confirma
su propia cita no está en curso, y la fricción de depender de que recepción confirme a tiempo es real
hoy, no hipotética. Se abre `SIN_CONFIRMAR → ATENDIDA` **solo para `MEDICO`**, como una excepción puntual
en `CitaService.cambiarEstado` (no en `ARISTAS_DEL_CAMBIO_DE_ESTADO`, que sigue siendo un mapa sin rol):

```java
var aristaValida = ARISTAS_DEL_CAMBIO_DE_ESTADO.getOrDefault(cita.getEstado(), Set.of()).contains(estado)
        || (ROL_MEDICO.equals(actor.role()) && cita.getEstado() == EstadoCita.SIN_CONFIRMAR
                && estado == EstadoCita.ATENDIDA);
```

`RECEPCIONISTA` y `ADMIN` no cambian: siguen sin poder saltarse `CONFIRMADA`, y siguen recibiendo el 409
de la matriz si lo intentan. La decisión 10 (`ATENDIDA` no se marca antes de que la cita empiece) sigue
aplicando sin tocarla: `exigirQueLaCitaYaHayaEmpezado` se evalúa igual para esta arista nueva, así que
una cita de mañana sin confirmar tampoco se puede marcar atendida hoy.

**Por qué se documenta como reversión y no como corrección silenciosa.** El criterio de la decisión 9
("abrir la arista ahora obligaría a cerrarla después") se abandona explícitamente — se prefirió resolver
la fricción real de hoy en vez de esperar una fase que no está planificada. Si la autoconfirmación del
paciente llega más adelante, esta arista se revisa otra vez con ese contexto.

[Probada: `CitaServiceTest` (`cambiarEstado_unMedicoMarcaAtendidaUnaCitaSinConfirmarQueYaEmpezo`: el
médico marca `ATENDIDA` una cita `SIN_CONFIRMAR` ya empezada; `cambiarEstado_unMedicoNoMarcaAtendidaUnaCitaSinConfirmarQueTodaviaNoEmpieza`:
la decisión 10 sigue vigente sobre la arista nueva; `cambiarEstado_unAdminTampocoSeSaltaConfirmada` y la
reescritura de `cambiarEstado_rechazaUnaAristaFueraDeLaMatrizSinGuardar` con `RECEPCIONISTA`: ese rol no
cambió) y `conductaDeLaAgenda.test.tsx` (el botón "Atendida" aparece para `MEDICO` en una cita
`SIN_CONFIRMAR` ya pasada, y no aparece si todavía no empieza; `RECEPCIONISTA` sigue sin verlo en
ninguno de los dos casos).]

### Decisión 10 — `ATENDIDA` no se marca antes de que la cita empiece (2026-12-11)

**Contexto.** Los tres roles que cambian estado podían marcar `ATENDIDA` una cita de la semana siguiente, y el
expediente acepta la nota **porque** el estado ya dice que la consulta ocurrió: sin esta regla, la historia
clínica documenta atenciones futuras y nada lo delata.

**Decisión.** `PATCH /estado` a `ATENDIDA` exige que la hora de **inicio** ya haya pasado en la zona de la
clínica, y responde **409** (`CitaAtendidaEnElFuturoException`) sin tocar la fila. `NO_ASISTIO` y la
cancelación **no** cambian: no presentarse decide algo de una cita que puede no haber empezado, y esa
decisión es de recepción. La guarda vive dentro de la rama `ATENDIDA`, después del 403 del rol, del 400 de
`CANCELADA` y del 409 de la matriz, así que la matriz sigue decidiendo qué aristas existen.

**Por qué contra el instante y no contra el día, y por qué no reabre el agendamiento.** Una cita de hoy a las
17:00 no ha ocurrido a las 09:00: comparar días dejaría pasar media mañana como atendida. Y no se reaplican
las validaciones del alta —horario, solapamiento, recursos activos—: una cita de ayer se sigue marcando
`ATENDIDA` hoy, porque lo que se impide es declarar ocurrida una atención que no ha ocurrido. [Probada:
`CitaServiceTest` (ayer, hoy ya empezado, hoy por empezar, mañana y las dos operaciones que no cambian),
`CitaControllerTest` (el 409 con el contrato de error de la casa) y `CitaAtendidaEnElFuturoTest` (el mensaje
sin datos del paciente y la forma de la excepción).]

### Lo que queda abierto o sin verificar

- **La interfaz sigue usando el mock.** Este módulo entrega el contrato real documentado en Swagger; la
  pantalla se adapta en una tarea aparte. No es un olvido y no se declara hecho.
- **`MEDICO` sin claim y sin vínculo recibe 403.** Es el fallo cerrado de la decisión 8, y hoy es simétrico
  en los cuatro servicios: la resolución del médico del actor es compartida —claim del token y, si falta, el
  vínculo `usuario.medico_id`— y la usan citas, expediente, horarios y consultorios. El 403 sobre la propia
  agenda de un médico cuyo emisor no emite el claim ya no se produce. *(Historia: hasta el 2026-12-10 horarios
  y consultorios resolvían solo por el claim y negaban de más; quedó cerrado al unificar la resolución.)*
- **El margen de solapamiento es de un día y la comprobación es de aplicación.** `MARGEN_DE_SOLAPAMIENTO`
  (24 h) amplía la ventana de la consulta y el predicado de intervalo se completa en Java sobre ese conjunto
  acotado: la garantía de no-solapamiento **no vive en el esquema**. La base tampoco limita `duracion_min`
  (`SMALLINT NOT NULL`, sin `CHECK`), así que la duración heredada del bloque es la única que acota; un
  `INSERT` directo puede dejar una cita de cualquier tamaño. El margen de un día cubre una agenda diaria
  —un bloque no cruza el día—, no una cita que excediera ese margen. Ítem declarado para el endurecimiento.
- **La regla del inicio compara con el reloj del sistema, no con un reloj inyectable.** El servicio no recibe
  `Clock`, así que la guarda usa el ahora del despliegue convertido a la zona de la clínica —la forma que ya
  usaba el módulo para fechar la cancelación— y las pruebas derivan sus instantes del reloj real con margen de
  minutos, que no depende de la hora de la corrida pero tampoco la fija. Inyectar un reloj queda como deuda
  declarada, no como olvido.
- **La migración solo se ha probado en H2 en modo PostgreSQL, no en PostgreSQL real.** El caso que la
  ejercita (`CitaRepositoryTest.migracion_shouldWidenBothChecksAndAddTheTwoNullableColumns`) corre sobre H2
  con `ddl-auto=validate`, que detecta divergencias de mapeo pero no el comportamiento del motor. El `DROP`
  + `ADD` de los dos `CHECK` sobre una tabla con datos es exactamente la clase de sentencia donde los dos
  motores pueden divergir; la validación contra PostgreSQL queda pendiente.

### Nota (2026-12-12) — la Agenda ya habla el contrato real

El primer punto de «Lo que queda abierto o sin verificar» quedó vencido y se corrige aquí sin borrarlo: la
pantalla ya no está sobre el mock, y adaptarla dejó de ser «una tarea aparte».

**Qué quedó conectado.** La Agenda usa las seis rutas del `CitaController` desde
`frontend/src/features/citas/citas.service.ts`, con el cuerpo y la respuesta del contrato publicado:
`CitaResponse` plano —ids, `fechaHora`, `duracionMin`, `estado`, `canceladaEn`, `canceladaPor`,
`citaOrigenId`— y **sin** `paciente`, `medico`, `consultorio` ni `pago` embebidos. Los nombres que la
tabla muestra se resuelven en la pantalla contra las colecciones de pacientes, médicos y consultorios que
ya carga, no en el servicio, que devuelve el contrato tal cual llega. Los parámetros viajan con los
nombres del backend (`medicoId`, `desde`, `hasta`, `fechaHora`): un `paciente_id` en estos flujos es un
error, no una variante aceptada. `ATENDIDA` está en el selector, la regla de la atención futura se ve en el
detalle de la cita —no se ofrece marcar atendida ni «no asistió» una cita que todavía no empieza— y el 409
del servidor se muestra tal cual. `AusenciasPanel` dejó de pedir `GET /citas`, que no existe, y su aviso de
solapamiento va por la agenda del médico y su rango. [Probada:
`test/features/agenda/conductaDeLaAgenda.test.tsx`, `test/features/citas/citas.service.test.ts`,
`test/features/agenda/mockDeCitas.test.ts` y `test/features/medicos/AusenciasPanel.agenda.test.tsx`.]

**El mock no se retiró.** Sigue siendo el conmutador de desarrollo: con `VITE_USE_MOCKS=true` y servidor de
desarrollo, el adaptador responde con datos de prueba alineados al contrato —las seis rutas de citas y las
siete del expediente, con los rechazos que el backend aplica—; en build, o con la variable apagada, la
pantalla va al backend. En producción la rama del mock es código muerto y el bundler la descarta. [Probada:
`frontend/src/lib/mock/mockAdapter.ts`, `test/lib/mock/mockAdapter.expediente.test.ts` y
`test/lib/mock/mockAdapter.test.ts`.]

**Qué sigue siendo demostración.** Nada del flujo de citas: las cifras de la agenda —el total, los
contadores por estado y el resumen del día— se calculan sobre las citas del contrato, no sobre datos de
prueba. Lo que sigue siendo demostración es el expediente: el catálogo CIE-10, los diagnósticos, las
prescripciones y las recetas que se imprimen de ellas. Está declarado en la nota que cierra la sección
siguiente.

### Medición del ratio de comentarios (ADR-022)

Mismo criterio del ADR —línea de comentario es la que pertenece a un bloque `//`, `/* */` o `/** */`,
incluidos sus delimitadores y sus líneas en blanco; línea de código es toda línea no vacía que no sea
comentario— aplicado a los 21 archivos de producción del módulo, y **esta vez también a la migración** (en
un `.sql` el comentario es la línea que pertenece a un bloque `--`):

| Archivo | Comentario / código | Ratio |
|---|---|---|
| `controller/CitaController.java` | 26 / 175 | 0.15 |
| `service/CitaService.java` | 106 / 300 | 0.35 |
| `model/Cita.java` | 49 / 155 | 0.32 |
| `repository/CitaRepository.java` | 20 / 40 | 0.50 |
| `mapper/CitaMapper.java` | 7 / 38 | 0.18 |
| `dto/request/CancelacionDeCitaRequest.java` | 7 / 9 | **0.78** |
| `exception/OperacionDeCitaNoPermitidaParaElRolException.java` | 13 / 14 | **0.93** |
| `model/CanceladaPor.java` | 5 / 7 | **0.71** |
| `model/EstadoCita.java` | 6 / 9 | **0.67** |
| `resources/db/migration/V12__…sql` | 8 / 10 | **0.80** |
| **Módulo sin la migración** | **296 / 958** | **0.31** |
| **Módulo con la migración** | **304 / 968** | **0.31** |

Las nueve clases de excepción, los cinco DTO y el resto de los archivos quedan por debajo de 0.6 (de 0.08 a
0.46), y en el código nuevo no hay **ninguna referencia interna de proceso**: ni un `S#`, `D#` ni `H#`.

La verificación independiente había medido **681 / 902 = 0.755** antes del recorte y **0.286** después; esta
medición de cierre, aplicada a los veintiún archivos de producción más la migración, da 0.31. Los valores
coinciden dentro de la diferencia de conjunto contado —el criterio es el mismo— y ninguno se acerca al techo
de 0.6, que es lo que el módulo tenía que cumplir.

**Qué archivos quedan por encima de 0.6 y por qué.** Los cinco son mínimos, y el techo no viene de la prosa
sino del tamaño: **un Javadoc de contrato de tres o cuatro líneas ya supera 1.0 en un archivo de siete a diez
líneas de código**. Es el mismo suelo que ADR-022 declara para los archivos de menos de veinte líneas, con la
diferencia de que aquí no hay prosa que recortar:

- `CancelacionDeCitaRequest` (7/9): el Javadoc dice por qué el motivo es obligatorio, por qué no tiene
  límite de longitud y **quién pone la fecha y la categoría**. Es el contrato del cuerpo, no una narración;
  borrarlo deja un record de un campo cuyo `@Schema` ya no explica por qué el servidor ignora lo que el
  cliente mande.
- `OperacionDeCitaNoPermitidaParaElRolException` (13/14): el Javadoc de la clase existe para lo único que el
  tipo tiene que decir —el estado sería válido y lo que falta es el permiso, así que es 403 y no el 409 de la
  matriz—, y el de la fábrica es `@param`/`@return`, que ADR-022 manda conservar. En catorce líneas de código
  no queda margen: el mensaje de la excepción es su valor.
- `CanceladaPor` (5/7) y `EstadoCita` (6/9): la mitad del valor de esos dos enums es **decir que son espejo
  exacto de un `CHECK`** y que no se agrega una constante sin migrar el constraint. Sin esa frase, el enum
  parece una lista de nombres y el siguiente valor que alguien agregue romperá el `INSERT` en producción y
  no en la suite.
- `V12` (8/10): los cuatro comentarios explican **por qué** cada bloque existe —qué mentía antes, por qué el
  vínculo no es único, por qué se reemplazan los `CHECK` en lugar de ampliarlos—. Un archivo de migración
  sin ese porqué es más caro de revisar que de leer.

### Verificación registrada

- Backend: `cd backend && ./mvnw -q test` → salida **0**. Reportes de `target/surefire-reports/`: **94
  archivos XML, todos de esta corrida** (ninguno obsoleto: los 94 con fecha del 2026-12-11, hora local),
  **1278 tests**, 0 fallos, 0 errores, 0 omitidos, 94 clases. `-q` **no** imprime `BUILD SUCCESS`: no se
  inventa esa línea.
- Del módulo: **102 tests** —`CitaControllerTest` 34, `CitaServiceTest` 45, `CitaRepositoryTest` 12 y
  `AuditoriaDeCitasTest` 11— más las celdas de `AislamientoYMatrizRbacTest`, que pasó a **160**
  invocaciones.
- Corrida enfocada de esta alineación: `cd backend && ./mvnw -q
  -Dtest='CitaControllerTest,CitaServiceTest,AislamientoYMatrizRbacTest,*Arquitectura*' test` → salida **0**,
  **258 tests** en **8 clases**, 0 fallos. Las tres clases de citas, corridas contra el código anterior,
  daban **239 tests con 5 fallos y 2 errores**: la matriz le concedía al médico las seis celdas y el
  `PATCH` le dejaba cualquier estado.
- La **verificación independiente** cubrió permisos, zona horaria, migración y contrato, y es la que sostiene
  las afirmaciones de estas notas sobre autorización, franja horaria y esquema; la medición de la suite y del
  ratio es la del cierre documental.
- Los tests cursan sobre **H2 en modo PostgreSQL**. H2 **no** prueba PostgreSQL: ver el límite declarado
  arriba sobre la migración.

### Checklist de lectura

- [ ] Confirmé que el alcance son seis rutas y la migración `V12`, y que la interfaz sigue en el mock.
- [ ] Confirmé que `ATENDIDA` llega por migración aditiva y que la fila original de una reprogramación no se mueve.
- [ ] Confirmé que la categoría de quien cancela va en la fila y el usuario en la bitácora, sin columna de usuario.
- [ ] Confirmé el reparto 400/409 y el orden de las comprobaciones.
- [ ] Confirmé que la franja se interpreta en la zona de la clínica y que una zona inválida aborta el arranque.
- [ ] Confirmé la precedencia claim → vínculo → 403 y que el 404 va antes que el 403.
- [ ] Confirmé la precedencia del médico en horarios y consultorios (corregido el 2026-12-12: ya está aplicada).
- [ ] Confirmé la matriz final: `ADMIN` y `RECEPCIONISTA` con las seis, `MEDICO` con agenda, consulta y solo `ATENDIDA`/`NO_ASISTIO`, y el 403 del rol distinto del 409 de la matriz.
- [ ] Confirmé que la migración solo está probada en H2 y que el 403 por rol lleva su mensaje, no el genérico de seguridad.
- [ ] Confirmé que los conteos y el ratio salen de la corrida y del criterio de ADR-022, y que los cinco archivos por encima de 0.6 son los mínimos declarados.

## expediente

Módulo 08, el segundo de la fase H5. Cubre la nota de consulta de una cita —alta, lectura por id, lectura por
cita, lectura del expediente de un paciente, edición del borrador, cierre y corrección—, los signos vitales
y el diagnóstico/tratamiento estructurado de esa misma nota (`V14`, 2026-12-14), la historia clínica y el
catálogo CIE-10 que la acompañan, y la receta estructurada por medicamento (`V15`, 2026-12-14). **No** cubre
los adjuntos, que siguen diferidos a una etapa siguiente, ni la lectura del expediente por el propio
paciente. La entrega añade las migraciones `V13`–`V16` y las rutas que se listan abajo; estas notas dicen
qué se decidió, por qué y qué queda abierto o sin verificar.

### Alcance: siete rutas y la migración V13

| Método | Ruta | Respuesta |
|---|---|---|
| `POST` | `/api/v1/citas/{citaId}/notas` | 201 + `Location: /api/v1/notas/{id}` |
| `GET` | `/api/v1/citas/{citaId}/notas` | 200 (la original y sus correcciones) |
| `GET` | `/api/v1/notas/{id}` | 200 |
| `GET` | `/api/v1/pacientes/{pacienteId}/notas?desde=…&hasta=…` | 200 (expediente del paciente, rango semiabierto) |
| `PUT` | `/api/v1/notas/{id}` | 200 (solo el borrador) |
| `POST` | `/api/v1/notas/{id}/cerrar` | 200 (idempotente) |
| `POST` | `/api/v1/notas/{id}/correcciones` | 201 + `Location` de la nota nueva |

La colección cuelga de la cita, que es el ancla clínica, y el ítem va plano (ADR-005): el alta escribe la nota
de una cita, la consulta va por el id de la nota y el listado por el de la cita, y el cierre y la corrección son
verbos propios. El paciente no es dueño escribible de nada —no redacta contenido clínico— y por eso aparece
solo como punto de lectura de su expediente. [Probada: `controller/NotaConsultaController.java`.]

`V13__nota_consulta.sql` es la única migración del módulo: crea `nota_consulta` con
`uq_nota_consulta_cita_original UNIQUE (cita_id)`, el `CHECK` de exclusividad mutua entre `cita_id` y
`correccion_de`, tres claves foráneas **sin `ON DELETE`** y un índice sobre `cita_id` —ninguno sobre
`correccion_de`—. [Probada: la migración y
`NotaConsultaRepositoryTest.migracion_shouldLeaveTheUniqueTheCheckTheThreeForeignKeysAndTheIndex`, que además
comprueba que la tabla no tiene columna `activo`.]

**Lo que no entra, y por qué (actualizado 2026-12-15).** Diagnóstico y receta, que estas notas marcaban como
fuera de alcance el 11-dic, ya se construyeron: `V14` agrega `diagnostico_cie10`/`diagnostico_texto` y
`tratamiento` a la propia `nota_consulta`, no a la tabla `diagnostico` de `V1` —que sigue sin mapear y sin
usarse—, y `V15` crea `prescripcion` para la receta por medicamento. Solo **adjuntos** sigue fuera: la tabla
`adjunto` de `V1` sigue sin mapear y ningún archivo de producción la nombra. [Probada: `V1__base_schema.sql`
(tabla `adjunto`, sin mapear), `model/` (sin clase `Adjunto`), `V14__historia_clinica_y_nota_consulta_
estructurada.sql` y `V15__prescripcion.sql`.]

### Lo que el esquema no puede expresar, y por eso vive en el servicio

La `V13` no declara disparadores ni columna `activo`, así que dos reglas del módulo no tienen respaldo en la
base y las aplica `NotaConsultaService`:

- **La inmutabilidad al cerrar.** `cerrada_en` nula es borrador editable; con valor, el `PUT` responde **409**.
  `cerrar` no reescribe una marca existente, así que el verbo es idempotente y la fecha sobre la que se cuenta
  la retención no se corre.
- **La corrección como fila nueva.** El original nunca se actualiza: la corrección es otra fila con
  `correccion_de` y su propio contenido, y el `CHECK` impide la fila sin dueño y la que lleva cita y original a
  la vez.

**Consecuencia declarada:** un `UPDATE nota_consulta SET contenido = …` ejecutado por SQL directo sigue siendo
posible y se salta las dos reglas, porque la base no las conoce. Cerrarlas en el esquema exige un disparador,
y esa es la migración siguiente. [Probada: la `V13` no declara disparadores; `NotaConsultaService` y
`NotaConsultaServiceTest.unRechazoNoEscribeNiMutaElRegistro`.]

### Decisiones

1. **Alcance de la primera entrega: la cita y su nota de consulta (2026-12-10).** El módulo escribe la nota de
   la consulta y **no** el diagnóstico, la receta ni los adjuntos. [Probada: las siete rutas del controlador y
   la `V13` como única migración.]
2. **La nota es inmutable al cerrar (2026-12-10).** `cerrada_en` marca el cierre; una nota cerrada no se
   edita, no se reescribe y no se borra, y cualquier cambio es un registro nuevo. [Probada:
   `NotaConsultaServiceTest.actualizar_rechazaUnaNotaCerradaSinGuardar`,
   `cerrar_dosVecesConservaLaPrimeraMarca` y `cerrar_sobreUnaNotaYaCerradaNoMueveLaMarca`.]
3. **La corrección es un registro nuevo (2026-12-10).** Nace en borrador, con su propio `contenido` y su propio
   cierre, y no hereda nada del original salvo el vínculo. La firma cualquier médico de la cita y no hace falta
   ser el autor del original: el expediente pertenece al paciente, y el `autor_id` de la fila nueva y el evento
   de auditoría dicen quién la firmó. Corregir un borrador responde **409**. [Probada:
   `corregir_creaLaFilaNuevaFirmadaPorElMedicoDeLaCitaSinTocarElOriginal` y
   `corregir_rechazaUnBorradorSinGuardar`.]
4. **Una sola nota original por cita (2026-12-11).** La original lleva `cita_id`; la corrección lo deja nulo y
   deriva la cita de `correccion_de`. La unicidad la impone `uq_nota_consulta_cita_original` y los nulos no
   compiten entre sí, así que el mecanismo funciona igual en PostgreSQL y en H2 y no necesita índice parcial —el
   precedente es el de la CURP de la V8—. La segunda original responde **409** con el tipo del expediente,
   traducido del nombre de la restricción. [Probada:
   `save_shouldRejectASecondOriginalForTheSameCita`, `save_shouldAcceptTwoCorrectionsUnderTheSameOriginal`,
   `elCheckDeExclusividadRechazaLaFilaSinDuenioYLaQueTieneLosDosValores` y
   `crear_traduceLaSegundaOriginalEnElConflictoDelExpediente`.]
5. **El alta exige una cita `ATENDIDA` (2026-12-11).** Cualquier otro estado responde **409**
   (`CitaNoAtendidaException`) sin persistir nada: el estado es una regla propia del alta y no un efecto de
   otra comprobación. La corrección no la repite, porque `ATENDIDA` es terminal en el ciclo de la cita.
   [Probada: `crear_rechazaUnaCitaQueNoSeAtendioSinGuardar`.]
6. **Contenido libre en esta entrega (2026-12-11).** Un `TEXT` con `@NotBlank` y sin `@Size`: la columna no
   declara límite y fijar uno sería inventar la regla. Sin secciones SOAP; si entran después, entran como
   decisión de modelo con sus columnas, nunca escondidas dentro del texto. [Probada: la `V13`,
   `NotaConsultaRequest` y `CorreccionNotaRequest`.]
7. **Orden de la inmutabilidad: el servicio ahora, la base después (2026-12-11; cerrada 2026-12-15).** La
   regla se aplicó primero en el servicio y el pendiente quedó declarado como «la migración siguiente». Ya
   no es un pendiente: `V16__nota_consulta_inmutabilidad_trigger.sql` agrega un disparador `BEFORE UPDATE`
   que rechaza cualquier cambio sobre una fila con `cerrada_en` no nula, así que un `UPDATE` directo por SQL
   ya no se salta la regla. Vive en una carpeta de migración aparte
   (`db/migration-postgres`, fuera de `db/migration`) porque usa `LANGUAGE plpgsql` y `CREATE TRIGGER ...
   EXECUTE FUNCTION`, sintaxis que H2 —la base de toda la suite— no interpreta: meterlo en `db/migration`
   habría roto Flyway en el arranque de cada prueba, no solo en la del disparador. `application-test.
   properties` excluye esa carpeta; el resto de los perfiles la incluye. [Probada:
   `NotaConsultaInmutabilidadTriggerTest`, la única prueba del proyecto que corre contra un PostgreSQL real,
   levantado con Testcontainers.]
8. **Retención de cinco años desde la última actividad del expediente (2026-12-11).** El plazo (R18) se
   **deriva** del máximo entre `created_at` y `cerrada_en` de las notas del paciente y no lleva columna nueva;
   ningún camino borra —no hay verbo de borrado y las tres claves son `NO ACTION`—; la purga posterior al plazo
   es una decisión operativa que no existe en el código. **Sin `activo`:** una bandera de borrado lógico es
   justo lo que la retención prohíbe. [Probada: la `V13` (sin `activo`, tres claves `NO ACTION`) y
   `NotaConsultaController` (sin `DELETE`).]
9. **La lectura del paciente queda diferida (2026-12-11).** Que el paciente lea su propio expediente es un
   pendiente de producto y no una celda olvidada: hoy `PACIENTE` no tiene cuenta ni tokens y las siete rutas lo
   rechazan por deny-by-default (ADR-013). [Probada: `SecurityConfig` (seis celdas de `ADMIN` y `MEDICO`) y
   `NotaConsultaControllerTest.lasSieteRutas_shouldReturn403_whenTheRoleIsPaciente`.]
10. **Rutas y parámetros en `camelCase`, con el refactor del cliente pendiente (2026-12-11).** El contrato usa
    `{citaId}`, `{pacienteId}`, `desde` y `hasta`; el `snake_case` de la pantalla no entra al backend porque
    aceptarlo exigiría un alias por parámetro. Adaptar el cliente es una tarea aparte, y el mismo pendiente rige
    para el módulo de la cita. [Probada: `NotaConsultaController`.]
11. **La cadena de correcciones ya está abierta (2026-12-11, segunda tanda; reabierta 2026-12-15).** Esta
    decisión decía que corregir una corrección respondía **409** y que un error ya firmado no se podía
    arreglar dentro del sistema. Dejó de ser cierto: `corregir` resuelve la **raíz** de la cadena —`var raiz
    = original.getCorreccionDe() != null ? original.getCorreccionDe() : original`— y guarda ahí la fila
    nueva, sin importar la profundidad. No hizo falta tocar el esquema: `correccion_de` de toda corrección ya
    apuntaba a la original, así que las consultas de una sola unión (`buscarPorIdYOrganizacion`,
    `listarPorCita`, `listarPorPaciente`) siguen funcionando igual para cualquier profundidad. [Probada:
    `NotaConsultaServiceTest.corregir_sobreUnaCorreccionLaAgregaDirectoALaRaiz` y
    `corregir_unaTerceraCorreccionTambienApuntaALaRaiz`.]
12. **La auditoría incluye las lecturas (2026-12-11, segunda tanda).** Se auditan las siete operaciones, no solo
    las que escriben, con el emisor único de la casa (ADR-014); el detalle está en la auditoría de las siete
    operaciones.
13. **La lectura por paciente exige rango y es semiabierta (2026-12-11, segunda tanda).** `desde` y `hasta` son
    obligatorios —sin uno de los dos, **400** y no un 200 con todo— y el intervalo es `[desde, hasta)`, para que
    dos consultas consecutivas no cuenten dos veces la nota del borde. La excepción es propia del módulo
    (`RangoDeHistorialInvalidoException`, **400**): reutilizar la de la agenda hacía que el mensaje hablara de
    bloques horarios al pedir un expediente. [Probada: `listarPorPaciente_rechazaElRangoAusenteSinLeer`,
    `listarPorPaciente_rechazaElRangoInvertidoSinLeer`,
    `listarPorPaciente_shouldFilterByTheSemiOpenRangeOfTheCreation` y
    `listarPorPaciente_shouldReturn400_whenTheDesdeIsMissing`.]
14. **El 403 del expediente tiene mensaje propio (2026-12-11, segunda tanda).** La propiedad se resuelve con la
    precedencia de la tarjeta de la cita —el claim del token y, si falta, el vínculo `usuario.medico_id`—, pero
    el rechazo de una nota ajena no puede hablar de la agenda: responde `NotaDeOtroMedicoException`, que nombra
    el expediente. [Probada: `crear_shouldReturn403_whenTheCitaIsFromAnotherMedico` y
    `corregir_rechazaLaNotaDeOtroMedicoSinGuardar`.]
15. **Signos vitales opcionales y diagnóstico/tratamiento estructurado en la propia nota (2026-12-14, `V14`).**
    `V14` agrega siete columnas de signos vitales (talla, peso, temperatura, las dos tensiones, frecuencia
    cardiaca y respiratoria), todas nullable, y `diagnostico_cie10`/`diagnostico_texto`/`tratamiento` a
    `nota_consulta`, no a la tabla `diagnostico` de `V1`. El código CIE-10 es opcional —no toda consulta cierra
    en un diagnóstico catalogado— pero el texto libre y el tratamiento son obligatorios en el DTO de una
    original; como `cita_id`, ninguno de los tres viaja en una corrección, y por eso la columna es nullable
    aunque el DTO los exija. La historia clínica (antecedentes del paciente) y el catálogo CIE-10 son capas de
    datos propias, separadas de la nota. [Probada:
    `NotaConsultaRepositoryTest.migracion_shouldLeaveTheStructuredClinicalColumns`.]
16. **Receta por medicamento, con suspender/reactivar en vez de borrar (2026-12-14, `V15`).** `prescripcion`
    guarda un medicamento, dosis, frecuencia y duración por fila, vinculada a la nota que la emitió —no a la
    cita—, exclusiva de `MEDICO` igual que el resto del expediente. No hay `DELETE`: una prescripción que ya no
    aplica se suspende, no desaparece, siguiendo el mismo principio de no-borrado que rige la retención
    (decisión 8).
17. **Inmutabilidad reforzada en la base con un disparador (2026-12-15, `V16`).** Ver la decisión 7, que queda
    cerrada con esta migración.
18. **Candidatos a purga por retención: solo lectura, sin verbo de borrado (2026-12-15).** La decisión 8 fijó el
    plazo de cinco años como una regla declarada, sin nada que la ejecutara. Esta entrega agrega
    `GET /api/v1/retencion/candidatos-a-purga`, exclusivo de `ADMIN` —es la única ruta del expediente que
    **no** es de `MEDICO`, porque decidir qué hacer con un expediente vencido es una operación administrativa,
    no clínica—, que lista los pacientes cuyo expediente completo (el máximo de `created_at`/`cerrada_en` de
    todas sus notas, no por nota individual) quedó cerrado antes del límite. **No agrega un verbo de
    borrado**, a propósito: NOM-004-SSA3-2012 fija un *mínimo* de conservación desde el último acto médico, no
    un máximo ni una obligación de destruir, y una fuente secundaria señala que la destrucción anticipada
    puede ser sancionada. Automatizar un `DELETE` no cumple ningún mandato de la norma y sí agrega un riesgo
    sancionable si el cálculo de un solo expediente fuera incorrecto; decidir qué hacer con cada candidato
    queda en manos de una persona, con su propia política y posiblemente asesoría legal, fuera de este
    sistema. [Probada: `RetencionServiceTest`, `RetencionControllerTest`,
    `NotaConsultaRepositoryTest.listarPacientesConExpedienteVencido_*` y la celda nueva de
    `AislamientoYMatrizRbacTest`.]

### Auditoría de las siete operaciones

| Operación | Objeto auditado |
|---|---|
| alta, edición, cierre, corrección y consulta por id | `RegistroUnico(id de la nota)` |
| listado por cita | `RegistroUnico(id de la cita)`: lo que se expone es la atención |
| listado por paciente | `ConjuntoDeRegistros(conteo)`: es una consulta masiva |
| `LISTADO_DE_CANDIDATOS_A_PURGA` (2026-12-15, decisión 18) | `ConjuntoDeRegistros(conteo)`: mismo criterio que el listado por paciente, con `RecursoAuditado.RETENCION` en vez de `PACIENTE` |

- **Emisor compartido.** El servicio inyecta `EmisorDeAuditoria` —el de pacientes y citas— en vez de construir el
  suyo, y la conversión del actor se queda en el servicio porque `integracion/audit` es una frontera de salida
  que no depende de `security` (ADR-020). [Probada: el constructor de `NotaConsultaService` y ADR-020.]
- **El cierre idempotente emite una sola vez:** el evento sale solo cuando el cierre ocurrió, y el reintento
  devuelve el mismo estado sin registrar de nuevo. [Probada:
  `AuditoriaDeExpedienteTest.elCierreIdempotenteEmiteUnaSolaVez`.]
- **Un rechazo no emite:** **400**, **403**, **404** y **409** no dejan evento. [Probada:
  `elAltaRechazadaNoEmiteEvento`, `laEdicionRechazadaNoEmiteEvento`, `elRangoInvertidoNoEmiteEvento`,
  `laNotaDeOtraOrganizacionNoEmiteEvento` y `elRolQueNoEscribeNoEmiteEvento`.]
- **El evento no lleva contenido:** la línea registrada tiene acción, actor, organización, recurso e
  identificador, y ningún texto de la nota. [Probada:
  `laLineaRegistradaNoContieneElContenidoDeLaNota`.]

### Riesgos declarados (documentarlos no los resuelve)

1. **La inmutabilidad no la garantiza el esquema.** Un `UPDATE` directo sobre `contenido` sigue siendo posible.
   Lo que se acepta: quien tenga acceso SQL puede reescribir un registro cerrado sin dejar rastro. Lo que lo
   mitiga: ningún verbo de la API lo permite, la corrección agrega una fila en lugar de reemplazar, y el
   disparador llega en la migración siguiente.
2. **La corrección no reemplaza nada.** Convive con el original y quien lee el expediente tiene que saber que la
   cadena manda en orden de `createdAt`. Lo que lo mitiga: el vínculo `correccionDe` viaja en la respuesta y el
   listado por cita devuelve la original con sus correcciones ordenadas, así que nada se oculta. [Probada:
   `NotaConsultaResponse`, `listarPorCita` y
   `listarPorPaciente_shouldReturnItsNotesIncludingCorrectionsAndNotCrossPatientsOrTenants`.]
3. **La fila no lleva `paciente_id` ni `organizacion_id`.** Se derivan de la cita, así que toda lectura por
   paciente pasa por el `join` con `cita` —y en una corrección por un segundo salto a través de
   `correccion_de`— y no hay columna propia de la nota con la que leer el expediente sin pasar por la cita. Lo
   que lo mitiga: el acotamiento por organización viaja en el `WHERE` de las tres consultas (ADR-021), el
   paciente de la respuesta sale de la cita en el mapper y el cliente no reconstruye nada. [Probada:
   `repository/NotaConsultaRepository.java`, `mapper/NotaConsultaMapper.java` y
   `buscarPorIdYOrganizacion_shouldScopeTheTenantAndResolveTheCorrection`.]
4. **`correccion_de` no tiene índice.** Es el camino obligado de toda corrección y de su lectura. Lo que se
   acepta: la consulta resuelve por el índice de `cita_id` y el salto por el vínculo se paga en cada lectura. Lo
   que lo mitiga: queda declarado como deuda y el índice se añade con la migración siguiente, no en esta
   entrega. [Probada: la `V13` declara un solo índice.]
5. **La retención es una regla documentada y no la ausencia accidental de un `DELETE`.** Lo que se acepta: no hay
   borrado porque no hay verbo ni `ON DELETE`, no porque alguien lo impida cada día. Lo que lo mitiga: los tres
   hechos son verificables —sin endpoint de borrado, tres claves `NO ACTION` y la cronología en `created_at` y
   `cerrada_en`— y la purga posterior al plazo es una decisión operativa que no se implementa aquí. [Probada: la
   `V13` y `NotaConsultaController`.]
6. **El paciente todavía no puede leer su expediente.** Lo que se acepta: `PACIENTE` queda fuera de las siete
   rutas hasta que se emitan sus tokens y el producto decida la lectura. Lo que lo mitiga: la celda está cerrada
   de forma explícita y probada, no por omisión. [Probada: `lasSieteRutas_shouldReturn403_whenTheRoleIsPaciente`.]
7. **La receta no tiene tabla.** Lo que se acepta: no hay nada que mapear y la etapa siguiente no puede empezar
   por código. Lo que lo mitiga: la etapa empieza por su propia migración, no por un DTO ni por un verbo
   provisional. [Probada: `V1__base_schema.sql` no crea ninguna tabla de receta.]

### Hallazgos del módulo

- **El claim `sub` es el `auth_user_id` de la cuenta, no la clave primaria de `usuario`.** El código lo buscaba
  por `id`, así que con una cuenta real el alta y la corrección respondían **404** nombrando un recurso que
  nadie pidió, y la prueba unitaria no lo veía porque su doble hacía que el `sub` fuera la clave. La consulta
  nueva resuelve por `auth_user_id` y organización, hermana de la que ya usa la resolución del médico, y una
  cuenta sin provisionar responde **403** con el motivo en el registro, sin el `sub`. [Probada:
  `UsuarioRepository.buscarPorAuthUserIdYOrganizacion` y
  `NotaConsultaServiceTest.laCuentaSinProvisionarNoEscribeElExpediente`.]
- **Una cuenta `MEDICO` sin vínculo `usuario.medico_id` recibe un 403 que habla de «agenda propia».** La
  propiedad de la nota se resuelve con `MedicoDelActor`, que cuando no hay claim ni vínculo lanza
  `AgendaDeOtroMedicoException.porFaltaDeVinculo`, y ese texto nombra la agenda: es el 403 correcto por status y
  el mensaje equivocado por dominio. Queda como deuda de `security/` —el mensaje por módulo de esa comprobación
  compartida— y no se corrige aquí. [Probada: `security/MedicoDelActor.java` y
  `AgendaDeOtroMedicoException`.]

### Lo que queda abierto o sin verificar

- **La migración solo se ha probado en H2 en modo PostgreSQL, no en PostgreSQL real.** El caso que la ejercita
  corre sobre H2 con `ddl-auto=validate`, que detecta divergencias de mapeo pero no el comportamiento del motor;
  la validación contra PostgreSQL queda pendiente. [Probada: `src/test/resources/application-test.properties` y
  `NotaConsultaRepositoryTest`.]
- **Los dos listados no paginan.** Devuelven el arreglo completo del rango pedido, mientras los listados de
  padrón que ADR-019 paginó llevan ventana y cabeceras. El rango obligatorio acota la consulta, no el tamaño de
  la respuesta: paginar el expediente queda declarado, no hecho. [Probada: `NotaConsultaController` devuelve
  `List` y el repositorio no recibe `Pageable`.]
- **El cierre fecha con el reloj del sistema, porque el módulo no recibe un `Clock` inyectable.** `cerrar` usa
  `OffsetDateTime.now()` del despliegue —la forma que ya usa el módulo de la cita para fechar la cancelación— y
  la regla de la que depende el alta, que la cita esté atendida, también se decide contra ese reloj. Las pruebas
  del cierre afirman que la marca existe y que no se mueve, no un instante fijo, y las de la cadena derivan el
  instante real para no depender de la hora de la corrida. Inyectar un reloj queda como deuda declarada, no como
  olvido. [Probada: `NotaConsultaService.cerrar` y `AislamientoYMatrizRbacTest`, que siembra la cita atendida en
  un día anterior de la semana.]

### Nota (2026-12-12) — el expediente ya habla el contrato real

La decisión sobre `camelCase` y el refactor del cliente decía que adaptar la pantalla era una tarea aparte
y dejaba el `snake_case` como pendiente. Quedó pagada, y se anota aquí sin borrar el registro: la pantalla
del expediente usa las siete rutas del `NotaConsultaController` desde
`frontend/src/features/expediente/expediente.service.ts`, con `NotaConsultaRequest` (`contenido`) y
`NotaConsultaResponse` de ocho campos —`cerradaEn` y `correccionDe`, sin secciones SOAP ni correcciones
anidadas—, en `camelCase`. La edición solo toca el borrador, el cierre es idempotente y la corrección es
una fila nueva. `ExpedientePage` quedó como orquestador de 231 líneas y cada pestaña carga lo suyo: un
fallo de la demostración ya no vacía las notas reales, ni al revés. [Probada:
`test/features/expediente/expediente.service.test.ts`, `NotasPanel.test.tsx`,
`ExpedientePage.pestanas.test.tsx` y `ExpedientePage.historial.test.tsx`.]

**El corte entre lo real y lo demostrado sigue en pie.** El catálogo CIE-10, los diagnósticos y las
prescripciones no tienen backend: viven en el mock de desarrollo y en su propia capa
(`expedienteDemo.service.ts`, `expedienteDemo.queries.ts`), con su aviso en pantalla
(`AvisoDeDemostracion.tsx`). Las recetas que se imprimen desde una prescripción salen de esos mismos datos
—con sus cifras de dosis, frecuencia y duración—, y el PDF del expediente rotula «datos de demostración»
las secciones de diagnóstico y de prescripción. **Los cuerpos de esas rutas de demostración conservan el
`snake_case` con el que los inventó el mock**: es deliberado, porque no hay contrato al que alinearlas y el
refactor a `camelCase` cubrió los dos flujos reales.

**Límite operativo declarado.** La cita sobre la que se escribe la nota se elige entre las citas
`ATENDIDA` del paciente que están en la agenda del médico de la sesión y en los últimos 90 días. Si la
atención no está ahí —la de otro médico, o una de hace más de 90 días— la pantalla no la ofrece y desde el
expediente no se puede escribir la nota. Es una decisión de pantalla y no una regla del contrato: está pendiente de
validación de producto. [Probada: `frontend/src/features/expediente/citasParaLaNota.queries.ts` y
`NotaFormModal.tsx`, sobre el 409 de «cita no atendida» de `POST /citas/{citaId}/notas`.]

### Medición del ratio de comentarios (ADR-022)

Criterio del ADR: línea de comentario es la que pertenece a un bloque `//`, `/* */` o `/** */`, con sus
delimitadores y sus líneas en blanco; línea de código es toda línea no vacía que no sea comentario. En la
migración, el comentario es la línea que pertenece a un bloque `--`.

| Archivo | Comentario / código | Ratio |
|---|---|---|
| `controller/NotaConsultaController.java` | 25 / 187 | 0.13 |
| `service/NotaConsultaService.java` | 99 / 223 | 0.44 |
| `repository/NotaConsultaRepository.java` | 22 / 40 | 0.55 |
| `model/NotaConsulta.java` | 41 / 101 | 0.41 |
| `mapper/NotaConsultaMapper.java` | 15 / 33 | 0.45 |
| `dto/request/NotaConsultaRequest.java` | 5 / 11 | 0.45 |
| `dto/request/CorreccionNotaRequest.java` | 5 / 10 | 0.50 |
| `dto/response/NotaConsultaResponse.java` | 5 / 35 | 0.14 |
| `resources/db/migration/V13__…sql` | 4 / 21 | 0.19 |
| **Módulo sin la migración** | **217 / 640** | **0.34** |
| **Módulo con la migración** | **221 / 661** | **0.33** |

Las seis clases de excepción del módulo quedan entre 0.31 y 0.50, así que **ningún archivo del módulo llega a
1.0**, que es el techo que ADR-022 pide para un módulo nuevo. El código nuevo tampoco lleva referencias internas
de proceso: no hay `S#`, `D#`, `H#` ni `R#` en sus archivos.

### Criterios de aceptación

- **La migración existe y está aplicada**, y su prueba afirma la restricción única, el `CHECK` con sus dos
  columnas, las tres claves en `NO ACTION`, las nulabilidades y el índice. [Probada:
  `migracion_shouldLeaveTheUniqueTheCheckTheThreeForeignKeysAndTheIndex`.]
- **Una sola original por cita y dos correcciones conviviendo** sobre la misma cita, más el `CHECK` con la fila
  sin dueño y con los dos valores. [Probada: `save_shouldRejectASecondOriginalForTheSameCita`,
  `save_shouldAcceptTwoCorrectionsUnderTheSameOriginal` y `elCheckDeExclusividadRechazaLaFilaSinDuenioYLaQueTieneLosDosValores`.]
- **Las siete celdas de autorización existen y están probadas por rol**, incluida la columna del paciente como
  **403**. [Probada: `SecurityConfig`, `AislamientoYMatrizRbacTest.matrizDelExpedienteSegunLaMatrizS7`,
  `medicoOperaLasSieteCeldasDelExpedienteDeSuPropiaCita`, `elAdminLeeElExpedienteYNoLoEscribe` y las dos pruebas
  de `NotaConsultaControllerTest` que recorren las siete rutas con recepción y con paciente.]
- **Cero código de diagnóstico y de receta**, y la `V13` como único archivo nuevo de `db/migration/`. [Probada:
  `model/` sin `Diagnostico` y ausencia de la tabla de receta en las migraciones.]
- **La retención queda documentada como regla y no como ausencia de `DELETE`**, en los términos de su decisión y
  de su riesgo. [Derivada: las tres decisiones y el riesgo de la retención de estas notas.]

### Verificación registrada

- Reportes de la última corrida completa en `backend/target/surefire-reports/`, todos del 2026-12-11 entre las
  16:16 y las 16:18 (hora local): **100 clases, 1392 pruebas, 0 fallos, 0 errores, 0 omitidos**. `-q` no imprime
  `BUILD SUCCESS`: no se inventa esa línea. [Probada: los XML de Surefire en disco.]
- Del módulo: **75 pruebas** —`NotaConsultaServiceTest` 29, `NotaConsultaControllerTest` 22,
  `AuditoriaDeExpedienteTest` 14 y `NotaConsultaRepositoryTest` 10—, más las celdas de
  `AislamientoYMatrizRbacTest`, que suma **180** invocaciones con las del expediente. [Probada: los mismos
  reportes.]
- Los tests cursan sobre **H2 en modo PostgreSQL**. H2 no prueba PostgreSQL: ver el límite declarado arriba
  sobre la migración.

### Checklist de lectura

- [ ] Confirmé que el alcance son siete rutas y la `V13`, y que diagnóstico, receta y adjuntos quedan fuera.
- [ ] Confirmé que la inmutabilidad y la corrección como fila nueva viven en el servicio, con la consecuencia
      declarada de que un `UPDATE` directo se las salta.
- [ ] Confirmé las catorce decisiones con su fecha y su fuente, y que la corrección única deja un error firmado
      sin arreglo dentro del sistema.
- [ ] Confirmé los siete riesgos, la auditoría de las siete operaciones y que un rechazo no emite.
- [ ] Confirmé los dos hallazgos: `sub` es `auth_user_id`, y el 403 sin vínculo habla de la agenda y queda como
      deuda de `security/`.
- [ ] Confirmé que los conteos y el ratio salen de los reportes y del criterio de ADR-022.
