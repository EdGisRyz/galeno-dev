# Limitación: el registro público no verifica el correo ni distingue personas de scripts

**Estado:** abierta y acotada (verificada el 11-dic-2026 sobre `feat/revision-stg` @ `a79ee97`).
**Afecta a:** H7 (`protección del registro público`) del feedback.
**Resuelve:** `com.intoglobe.clinicas.security.limite` (límite de tasa) y `docs/decisiones.md`
(ADR-018, decisión anti-abuso).

Este documento existe para que nadie confunda «el registro público está protegido» con «el registro
público está resuelto». Hoy hay una defensa real y verificable —límite de tasa por IP en dos
dimensiones y una **cuota global de altas por día**, que es el techo de clínicas nuevas mientras no
haya verificación de correo— y quedan dos piezas que **no se pueden implementar desde este
repositorio**: la verificación del correo antes de activar la clínica y un captcha. La primera está
bloqueada por un contrato que falta; la segunda es una decisión de producto con proveedor. Nada de lo
que hay aquí distingue una clínica real de una fila falsa: solo topa cuántas pueden entrar.

## 1. Qué queda protegido hoy

`POST /api/v1/onboarding/registro-clinica` es la única escritura anónima de la API: crea una
organización, su primer administrador y consume un slug. Un script podía llenar la base de clínicas
falsas y agotar los nombres disponibles en una tarde. Desde este cambio, no:

- **Límite de tasa por IP, en dos dimensiones.** Una ventana corta de un minuto frena el pico (cien
  altas en un segundo) y una cuota de 24 horas frena la suma (el mismo script espaciado para no hacer
  ruido). Valores por omisión: 5 por minuto y 20 por día, configurables con
  `app.seguridad.limite.registro.intentos-por-minuto` y `...intentos-por-dia`.
- **Cuota global de altas por día.** El techo del servicio, sin importar cuántas IP participen: 100
  altas por día por omisión, configurable con `app.seguridad.limite.registro.cuota-de-altas-por-dia`.
  Es la única dimensión que no se esquiva repartiendo intentos entre muchas IP, y mientras no exista
  verificación de correo **es lo único que topa el número de clínicas nuevas en un día**. Cuenta
  altas admitidas por el limitador, no filas verificadas: no hay verificación que contar. El rechazo
  por esta cuota responde `429` con un mensaje propio que la nombra y nombra esta limitación.
- **El rechazo ocurre antes de la base.** El límite se aplica en un filtro de servlet que corre antes
  de la cadena de seguridad; si responde `429`, `OnboardingService` no se ejecuta: no hay organización,
  ni administrador, ni slug consumido.
- **La respuesta es la del contrato de error de la casa.** `429` con `ErrorResponse` (el mismo cuerpo
  que el resto de los errores, no el del framework) y la cabecera `Retry-After` con los segundos que
  faltan. El rechazo pasa por la misma política CORS que el resto de la API, así que el formulario del
  frontend puede leer el estado y el plazo en vez de ver un error de red.
- **La IP no se puede falsear por omisión.** Se usa la dirección de la conexión. `X-Forwarded-For`
  solo se lee si `app.seguridad.confiar-en-proxy=true`, que es `false` por omisión: creer esa cabecera
  sin un proxy delante deja que cualquiera ponga una IP distinta en cada petición y el límite deja de
  existir.
- **Las demás rutas no gastan cuota.** Solo cuenta el `POST` del alta: entrar al listado de pacientes,
  pedir el catálogo de planes o un preflight `OPTIONS` no son intentos de registro. Dentro del alta, en
  cambio, cuenta toda petición que llega —también la que luego responde `400` por datos inválidos—: si
  solo contaran las altas exitosas, un script tendría intentos infinitos con cuerpos inválidos.
- **Escribir la ruta de otra forma no esquiva el límite.** La ruta se compara **decodificada y
  normalizada**, como la normaliza el contenedor: `%61`, `%2D`, `;x=1`, `%3Bx=1`, una barra final o una
  query string consumen cupo igual que la ruta canónica. La primera versión de este cambio comparaba la
  ruta tal como llega (codificada) y cinco variantes crearon cinco organizaciones con el cupo agotado;
  el caso está en la verificación manual de este documento, para que nadie tenga que descubrirlo otra vez.
- **La memoria del limitador tiene techo.** Como mucho se rastrean `maximo-de-ips` IP a la vez (10 000
  por omisión): al llegar, se descarta la entrada menos usada. Un diluvio de IP distintas no puede
  hacer crecer la memoria hasta tumbar el proceso.

La decisión, el porqué de cada dimensión y lo que cuesta están en el ADR-018 de
`docs/decisiones.md`. Las pruebas que lo fijan están en
`src/test/java/com/intoglobe/clinicas/security/limite/`.

## 2. Qué falta

### 2.1 Verificación del correo antes de activar la clínica

Hoy el alta crea la organización **activa** y su administrador en una sola transacción, sin comprobar
que `correoAdmin` exista ni que su dueño haya pedido el alta. Las consecuencias:

- Cualquier correo inventado sirve para crear una clínica. La cuenta no puede iniciar sesión —el
  emisor de tokens no la conoce hasta que exista contra la plataforma—, pero la fila existe, ocupa su
  slug y cuenta para las métricas.
- El correo de otra persona se puede usar para reservar el nombre de una clínica. La unicidad de
  `usuario.email` es global, así que el dueño real del correo no puede registrarse después.

Mientras eso no exista, lo que topa el daño es la cuota global de altas descrita al principio de este documento: 100 clínicas nuevas por
día como máximo, en lugar de las que un script alcance. No impide que entren filas falsas; impide que
entren sin freno. Y no distingue una clínica real de una falsa, porque sin verificación de correo no hay
nada que las distinga.

Lo que falta no es código, es **contrato**: el envío del correo de verificación.

### 2.2 Captcha

Un límite por IP no detiene a quien reparte sus intentos entre muchas IP (una botnet, o un proxy
residencial de alquiler); lo único que hace es que no obtenga altas ilimitadas, porque la cuota global
del día lo topa. Pero esa misma cuota la puede consumir él: con suficientes IP puede dejar el registro
cerrado hasta mañana sin llenar la base. Un captcha sí lo detiene, porque encarece **cada intento
individual** y no permite gastar el cupo ajeno gratis. Elegirlo es una decisión de producto: implica un
proveedor, una clave que se despliega, un coste por verificación y una dependencia externa en el camino
crítico del alta. No se implementa aquí.

### 2.3 Límite global entre instancias

El estado del límite vive en el proceso (ver los límites conocidos, más abajo). Con varias réplicas, el cupo efectivo es el
configurado multiplicado por el número de réplicas.

## 3. Por qué la verificación de correo está bloqueada

Enviar el correo es trabajo del servicio de notificaciones de la plataforma
(`NOTIF_SERVICE_URL`), y su contrato **no está disponible**:

- `services/notifications/docs/INTEGRACION.md`, que es donde el propio equipo lo ubica, no está en el
  repositorio ni lo entregó la plataforma.
- Lo único documentado de notif es que su envío es *fire-and-forget* y que un fallo suyo **no** bloquea
  la respuesta (las reglas de la plataforma). Eso sirve para la auditoría, no para la
  verificación: aquí el fallo del envío **sí** tiene que cambiar el desenlace del alta, porque si el
  correo no sale, la clínica queda activa sin que nadie haya demostrado nada.

Falta, en concreto:

| Dato | Por qué se necesita |
|---|---|
| Ruta y verbo del envío | No se puede inventar un endpoint: fallaría en el primer alta real. |
| Cabeceras de autenticación | La casa usa `X-Api-Key` por tenant para audit; para notif no está confirmado. |
| Cuerpo y plantilla | El texto y el enlace de verificación los decide la plataforma, no el backend. |
| Cómo se verifica el token | El backend no puede validar un enlace que no sabe cómo se firma. |
| Estados y errores | Sin ellos no se distingue «enviado» de «encolado» ni se puede fallar cerrado. |

Inventar ese contrato sería peor que no tenerlo: se documentaría como si fuera real y se descubriría
en el peor momento, en el registro de una clínica real. Es la misma regla que dejó declarado el alta de
cuentas en `docs/limitacion-alta-de-cuentas-auth.md`.

## 4. Cómo se verifica a mano lo que sí hay

Con el backend arrancado en local (perfil de desarrollo, sin proxy delante):

1. **El límite corta y dice cuándo volver.** Seis altas seguidas desde la misma máquina; la sexta
   debe responder `429`:

   ```bash
   for i in $(seq 1 6); do
     curl -s -o /dev/null -D - -X POST http://localhost:8080/api/v1/onboarding/registro-clinica \
       -H 'Content-Type: application/json' \
       -d "{\"nombreClinica\":\"Clínica $i\",\"plan\":\"SOLO\",
            \"nombreAdmin\":\"Administración\",\"correoAdmin\":\"clinica$i@example.com\"}" \
       | grep -E 'HTTP/|Retry-After'
   done
   ```

   Esperado: cinco `201` y un `429` con `Retry-After: <segundos>`. Los primeros cinco valores son
   `20` y menos; el rechazo dice lo que falta de la ventana (`60` o menos con los valores por omisión).

2. **El cuerpo del `429` es el contrato de la casa.** Sin `-o /dev/null`:

   ```bash
   curl -s -X POST http://localhost:8080/api/v1/onboarding/registro-clinica \
     -H 'Content-Type: application/json' \
     -d '{"nombreClinica":"Clínica Seis","plan":"SOLO","nombreAdmin":"Administración","correoAdmin":"seis@example.com"}'
   ```

   Esperado: `{"marcaTemporal":...,"codigo":429,"error":"Too Many Requests","mensaje":"Se alcanzó el
   límite de intentos de registro. Vuelve a intentarlo más tarde","ruta":"/api/v1/onboarding/registro-clinica"}`.

3. **El rechazo no escribió nada.** Antes y después del rechazo:

   ```bash
   psql "$DATABASE_URL" -c 'SELECT count(*) FROM organizacion;'
   psql "$DATABASE_URL" -c 'SELECT count(*) FROM usuario;'
   psql "$DATABASE_URL" -c "SELECT slug FROM organizacion WHERE slug = 'clinica-seis';"
   ```

   Esperado: los dos conteos suben solo con las altas aceptadas, y el slug de la clínica rechazada no
   existe.

4. **Otras rutas no gastan cuota.** Repetir veinte veces un `GET` autenticado (o un `GET` sin token,
   que responde `401`) y después intentar un alta: el alta debe pasar.

5. **La cabecera reenviada no sirve para saltarse el límite.** Con `confiar-en-proxy=false` (el valor
   por omisión), seis altas con un `X-Forwarded-For` distinto en cada una siguen cortando en la sexta.
   Repetir con `APP_SEGURIDAD_CONFIAR_EN_PROXY=true` y una misma IP en la cabecera: también corta; con
   IP distintas en la cabecera: no corta, porque cada una tiene su cupo. Ese contraste es la prueba de
   que la confianza en la cabecera es una decisión de despliegue y no un descuido.

6. **La ventana se repone.** Esperar un minuto sin reiniciar el proceso: el alta vuelve a responder
   `201` hasta agotar la cuota del minuto (la diaria sigue descontada).

7. **Escribir la ruta codificada no esquiva el límite.** Este es el caso que un revisor no probaría y
   que produjo un bypass real en la primera versión. Con el cupo del minuto ya agotado (paso 1), probar
   cada variante y comprobar que **todas** responden `429` y que el conteo de organizaciones no cambió:

   ```bash
   for ruta in \
     '/api/v1/onboarding/registro-clinic%61' \
     '/api/v1/onboarding/%72egistro-clinica' \
     '/api/v1/onboarding/registro%2Dclinica' \
     '/api/v1/onboarding/registro-clin%69ca' \
     '/api/v1/%6Fnboarding/registro-clinica' \
     '/api/v1/onboarding/registro-clinica;x=1' \
     '/api/v1/onboarding/registro-clinica%3Bx=1' \
     '/api/v1/onboarding/registro-clinica/' \
     '/api/v1/onboarding/registro-clinica?x=1'; do
     printf '%s -> ' "$ruta"
     curl -s -o /dev/null -w '%{http_code}\n' -X POST "http://localhost:8080$ruta" \
       -H 'Content-Type: application/json' \
       -d '{"nombreClinica":"Clínica Variante","plan":"SOLO","nombreAdmin":"Administración","correoAdmin":"variante@example.com"}'
   done
   psql "$DATABASE_URL" -c 'SELECT count(*) FROM organizacion;'
   ```

   Esperado: nueve `429` y el mismo conteo de organizaciones que antes del bucle. Si alguna devuelve
   `201`, el límite se está esquivando y esa es la avería que hay que corregir.

8. **La cuota global corta el servicio aunque las IP sean distintas.** Con
   `APP_SEGURIDAD_LIMITE_REGISTRO_CUOTA_DE_ALTAS_POR_DIA=3` y los límites por IP holgados, registrar
   tres clínicas desde tres IP distintas (o tres redes) y comprobar que la cuarta responde `429` con el
   mensaje que nombra la cuota y la falta de verificación de correo, y `Retry-After` de casi un día.

9. **Una propiedad en blanco no arranca.** Arrancar con
   `APP_SEGURIDAD_LIMITE_REGISTRO_INTENTOS_POR_MINUTO=` (vacía) y comprobar que el contexto **falla**
   nombrando la propiedad: un blanco no es «usa el default».

Las pruebas automatizadas del mismo comportamiento, con un reloj inyectable para no esperar, están en
`src/test/java/com/intoglobe/clinicas/security/limite/` (`LimiteDeRegistroPublicoTest`,
`LimiteDeRegistroConProxyDeConfianzaTest`, `LimiteGlobalDeAltasTest`, `LimiteDeIntentosPorIpTest`,
`LimiteDeLaDireccionDeOrigenTest`, `LimiteDeLaRutaDelRegistroTest`, `PropiedadesDelLimiteTest`).

## 5. Límites conocidos del propio límite

### 5.1 El cupo es por instancia

El estado es un mapa en memoria del proceso, con ventana deslizante. Con tres réplicas detrás de un
balanceador, cada una lleva su cuenta y el cupo efectivo es tres veces el configurado. Para que fuera
global haría falta un almacén compartido —Redis o equivalente— con la misma operación atómica
«contar y anotar», o un límite en el balanceador o el gateway. No se elige aquí porque implica una
infraestructura que el proyecto todavía no tiene y una dependencia nueva que hoy no hace falta para
frenar el ataque que el feedback señaló.

### 5.2 La memoria tiene techo, y el techo tiene un precio

Solo se guardan IP con intentos en las últimas 24 horas y, como mucho, tantos instantes como la cuota
diaria por IP; una purga periódica descarta las inactivas. Además el mapa está acotado por
`app.seguridad.limite.registro.maximo-de-ips` (10 000 por omisión): al llegar, se descarta la entrada
**menos usada** para hacer sitio a la nueva.

Eso resuelve el agotamiento de memoria —un diluvio de IP distintas ya no puede hacer crecer el mapa
indefinidamente— con un precio que hay que decir: al techo, quien rote IP recicla su propia entrada y
la cuota **por IP** deja de morderle. Lo que sigue en pie es la cuota **global**, que vive en un
contador aparte y nunca se descarta: el número de clínicas nuevas por día sigue topado. Elegir «no
rastrear más IP» en vez de descartar la menos usada habría sido peor: un atacante con muchas IP podría
ocupar el mapa y bloquear a todo cliente nuevo (un `429` para todos), que es negarse el servicio a uno
mismo.

Por encima de esto, un ataque volumétrico de verdad se frena en la capa que ve el tráfico (balanceador,
CDN, firewall), no en un filtro de aplicación.

### 5.3 Una IP no es una persona

Detrás de un NAT (una oficina, una red móvil, un café) muchas personas comparten IP, así que el cupo es
compartido y una clínica legítima puede recibir `429` si su vecino de red abusa. Los valores por omisión
(5 por minuto, 20 por día) están elegidos para que eso no ocurra en un flujo real.

Y al revés: quien tenga muchas IP disponibles ya no obtiene altas ilimitadas —lo topa la cuota global—,
pero **sí puede consumir la cuota global del día** y dejar el registro cerrado hasta mañana. Ese es hoy
el hueco real, y no lo cierra un límite de tasa: lo cierra encarecer el intento individual, es decir un
captcha (ver lo que falta, más arriba).

### 5.4 La cuota global topa también al cliente legítimo

Es el precio de no tener verificación de correo: sin ella no hay forma de distinguir una clínica real de
una fila falsa, así que el único tope posible es un número de altas por día. Si se agota, una clínica
real que llegue después no puede registrarse hasta el día siguiente, y lo único que el sistema puede
hacer es decírselo con claridad (`429` con el mensaje de la cuota y `Retry-After`). Cuánto apretarla es
una decisión de operación: subirla deja entrar más filas falsas por día, bajarla cierra antes la puerta
a una clínica legítima.

### 5.5 No hay lista de bloqueo ni reputación

Una IP que abusó ayer no está marcada más que por la cuota diaria. No hay una tabla de IPs baneadas ni
una lista de correos desechables: sería otro almacén con datos personales y otra decisión de producto.

## 6. Qué se descarta

- **Inventar el envío de correo.** Falta el contrato de notifications; queda declarado en el apartado de lo que falta, más arriba.
- **Guardar las IPs en la base para «tener historial».** Es un dato personal, no hace falta para
  limitar y multiplicaría el coste de una ruta pública. El límite se resuelve en memoria y el rastro
  queda en el log de una línea por rechazo.
- **Un captcha casero.** Un captcha propio se resuelve en una hora con un script; aparentaría una
  protección que no existe.
- **Bajar el límite a «uno por día» para que nadie abuse.** Rompería el caso legítimo (una clínica que
  corrige un dato mal escrito y vuelve a registrarse) sin detener a quien reparte IPs.
