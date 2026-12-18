# Microservicio de capacidades

El servidor HTTP escucha en `8082` por defecto. Se puede cambiar con
`SERVER_PORT`; este puerto es independiente de `DB_PORT` para MySQL.

Requiere Java 17 y MySQL. Configure `DB_HOST`, `DB_PORT`, `DB_NAME`,
`DB_USERNAME` y `DB_PASSWORD` como variables de entorno usando una base propia.
El archivo `.env` no se carga automaticamente al ejecutar Spring Boot. La
inicializacion SQL esta desactivada; aplique `src\main\resources\schema.sql`
en la base antes de iniciar. El script no migra tablas existentes.

Para compartir la instancia MySQL de `ms-tecnologia`, use los mismos `DB_HOST`,
`DB_PORT`, `DB_USERNAME` y `DB_PASSWORD`, y configure `DB_NAME=capacidad_db`
en el entorno de este servicio. Las credenciales de los archivos `.env` de
ambos proyectos deben coincidir: no se sincronizan automaticamente.

Un administrador de MySQL debe crear la base y conceder al usuario compartido
los permisos necesarios sobre ella antes de aplicar el esquema. Por ejemplo,
adaptando el nombre y host del usuario a los configurados en MySQL:

```sql
CREATE DATABASE IF NOT EXISTS capacidad_db CHARACTER SET utf8mb4;
GRANT SELECT, INSERT, UPDATE, DELETE ON capacidad_db.* TO 'usuario'@'host';
```

Para crear el esquema, utilice una cuenta con permisos DDL apropiados. Crear la
base o cambiar permisos requiere autorizacion administrativa; este proyecto no
lo ejecuta automaticamente.

El `docker-compose.yml` de este repositorio inicia un MySQL independiente con
`docker compose up -d`. No lo inicie para la configuracion compartida: use el
Compose de `ms-tecnologia`. Si utiliza la instancia independiente, configure
otro puerto para evitar conflictos y tenga en cuenta que su volumen y datos son
separados.

Configure `TECHNOLOGY_SERVICE_BASE_URL` para apuntar a `ms-tecnologia`; por
defecto se usa `http://localhost:8081`. El plazo se configura con
`TECHNOLOGY_SERVICE_TIMEOUT`, por defecto `2s`. La consulta envia
`X-Role: ADMIN`, que no autentica al servicio.

La consulta tiene timeout por intento de `2s`, dos reintentos para errores de
conexion, timeout y respuestas 5xx, con espera exponencial inicial de `200ms`
y variacion aleatoria. Un 404 no se reintenta y representa tecnologia inexistente;
otros errores HTTP no se reintentan y devuelven 503. El circuit breaker cuenta
el resultado final de cada consulta, despues de los reintentos: por defecto
abre con 50% de fallos en una ventana de 10 consultas, tras al menos 5; permanece
abierto 30 segundos y luego permite 2 consultas de prueba. Mientras este abierto,
se devuelve 503 sin llamar al servicio. Los tiempos, reintentos y umbrales se
pueden ajustar en `technology-service` o mediante las variables correspondientes
de `application.yaml`. No se guarda la capacidad si falla la validacion externa.

## Registrar capacidad

### Coordinacion de referencias con HU-6B

Antes de guardar una capacidad, el adaptador crea una intencion durable y
reserva todas sus tecnologias en `ms-tecnologia`. La capacidad, sus asociaciones
y el estado ACTIVE del trabajo se confirman en una unica transaccion local.
Si el resultado de la reserva o del commit es incierto, el trabajo se conserva;
no se liberan referencias que ya pertenezcan a una capacidad confirmada.

Ejecute `src\main\resources\technology-reference-jobs.sql` despues de
`schema.sql`, en una ventana de mantenimiento con TODOS los escritores
pausados y el borrado de tecnologias deshabilitado. El script crea la outbox,
las tablas de idempotencia de HU-6A y un trabajo BOOTSTRAP por capacidad
existente, sin borrar datos.
El reconciliador reserva esas referencias con UUID persistido y las marca
ACTIVE solo al confirmarlas. Verifique la lista completa, no solo el contador
de trabajos. GROUP_CONCAT debe poder contener todos los IDs por capacidad
(el modelo permite hasta 20 IDs); compruebe los datos antiguos antes de migrar.

El reconciliador reactivo corre cada 10 segundos; un fallo conocido deja el
trabajo pendiente y registra su UUID/codigo, sin imprimir credenciales.
Procesa por antiguedad de intento para no bloquear todo el backlog por un
trabajo fallido. `technology-service.references.scheduling-enabled=false`
desactiva su ejecucion automatica, por ejemplo en pruebas.
Las intenciones RESERVING abandonadas durante mas de cinco minutos se
cancelan localmente con una actualizacion que compite por el mismo bloqueo
que confirma el registro. Un guardado tardio debe comprobar ese estado y
falla si ya fue cancelado. Despues se solicita la liberacion idempotente;
la reserva remota NO vence por tiempo. Una liberacion anterior a una reserva
tardia la bloquea mediante una marca durable en tecnologia.

Las eliminaciones de HU-6A se ejecutan mediante `POST /capacidades/eliminaciones`;
el contrato y los reintentos se describen abajo.
Las reservas existentes deben completarse antes de activar la limpieza de
tecnologias, para que las capacidades antiguas no queden sin referencia durable.

No habilite `TECHNOLOGY_CLEANUP_ENABLED` en tecnologia hasta completar la
reconciliacion de ambas bases. No purgue las claves ni vuelva a una version
que guarde asociaciones sin reservas mientras el borrado este activo.
El cliente usa `TECHNOLOGY_SERVICE_BASE_URL` (por defecto
`http://localhost:8081`), timeouts y reintentos con la misma clave.
Se mantiene `X-Role: ADMIN`: es una cabecera simulada, NO autenticacion.

### Contrato de registro

`POST /capacidades`, con `Content-Type: application/json` y una unica cabecera
`X-Role: ADMIN`:

```json
{"name":"Backend","description":"Desarrollo backend","technologyIds":[1,2,3]}
```

Devuelve `201` con `id` y los campos anteriores. El nombre y la descripcion
son obligatorios y tienen un maximo de 50 y 90 caracteres respectivamente.
El nombre es unico; se requiere entre 3 y 20 IDs positivos, diferentes y
existentes en `ms-tecnologia`. Los errores devuelven `code`, `message` y
`param`: `400` para solicitudes invalidas, `404` para tecnologias inexistentes,
`403` si falta la cabecera de rol o es invalida, `409` para nombres duplicados,
`503` si la consulta externa falla y `500` para
errores internos. `415` indica un tipo de contenido no admitido.

El modelo `Capacity` valida sus invariantes al construirse, normaliza los
extremos del nombre y la descripcion, y conserva una copia inmutable de los IDs.
La unicidad y la existencia de tecnologias se comprueban en el caso de uso.

La insercion de la capacidad y sus asociaciones se ejecuta en una unica
transaccion R2DBC: si falla alguna escritura, todas se revierten. Las consultas
a `ms-tecnologia` se realizan antes y no pertenecen a una transaccion
distribuida; el servicio externo puede cambiar despues de la validacion.
La restriccion unica de MySQL protege el nombre frente a registros concurrentes.
El esquema nuevo usa InnoDB; `CREATE TABLE IF NOT EXISTS` no cambia el motor
de tablas existentes, que debe verificarse y migrarse por separado.

Para comprobar commit, rollback y concurrencia contra MySQL, prepare una base
aislada sin datos importantes, con permisos para crear tablas y triggers.
Configure `CAPACITY_TEST_DB_URL`, `CAPACITY_TEST_DB_USERNAME`,
`CAPACITY_TEST_DB_PASSWORD` y `CAPACITY_MYSQL_INTEGRATION_TEST=true`, y ejecute
`.\gradlew.bat test --tests "*CapacityTransactionIntegrationTest" --rerun-tasks`.
Estas pruebas crean tablas si no existen e insertan datos; no use una base
compartida o de produccion.

El filtro comprueba la cabecera `X-Role`, pero esta puede ser enviada por
cualquier cliente: no se ha implementado autenticacion ni autorizacion efectiva.
La cabecera utilizada para consultar tecnologias tampoco garantiza identidad ni
acceso seguro.

## Listar capacidades (HU-003)

`GET /capacidades` con `X-Role: ADMIN`. Parametros opcionales: `page` (por defecto `0`),
`size` (por defecto `10`, entre `1` y `100`), `sortBy` (`name` o `technologyCount`, por defecto
`name`) y `direction` (`asc` o `desc`, por defecto `asc`). El desempate es siempre por `id` ascendente.

Devuelve `200` con `content` (cada capacidad con `id`, `name`, `description` y `technologies`, que
trae solo `id` y `name`), `totalElements`, `totalPages`, `page`, `size`, `sortBy` y `direction`.
Una pagina fuera de rango devuelve `content` vacio.

Los nombres de las tecnologias se consultan a `ms-tecnologia` con la misma politica que
`POST /capacidades/por-ids`: una tecnologia que ya no existe (`404`) se omite de esa capacidad y no
rompe la pagina; si `ms-tecnologia` no responde se devuelve `503` y no se entrega informacion incompleta.
`400` para parametros invalidos y `403` sin `X-Role: ADMIN`.

## Eliminar capacidades (HU-6A)

`POST /capacidades/eliminaciones` requiere `X-Role: ADMIN`, una unica cabecera
`Idempotency-Key` con un UUID canonico y un cuerpo JSON como
`{"ids":[1,2,3]}`. Se aceptan de 1 a 100 IDs positivos; los duplicados se
normalizan y los resultados se ordenan por ID. El rol es un control de cabecera,
no autenticacion entre servicios.

La respuesta `200` indica que la eliminacion local y la limpieza coordinada con
`ms-tecnologia` terminaron. `202` indica que queda trabajo reintentable; repita
el mismo `POST` con la misma clave y los mismos IDs. El cuerpo contiene
`operationId`, `pending` y un resultado por ID (`ELIMINADA`, `INEXISTENTE` o
`PENDIENTE`). `400` indica entrada o clave invalida, `403` rol ausente o
incorrecto, `409` clave reutilizada con otros IDs o conflicto de HU-6B que
requiere revision, `503` transaccion local no confirmada y `500` un error
interno sin detalles sensibles.

La operacion y la eliminacion de capacidades/asociaciones se guardan en una
transaccion local de MySQL. La reserva se libera en `ms-tecnologia` y la
solicitud de borrado usa un UUID persistido distinto de `Idempotency-Key`.
Una respuesta `202`, `503` o un fallo de red conserva el pendiente; solo una
respuesta terminal `200` cierra la operacion. No hay transaccion distribuida
ni una verificacion de referencias a bootcamps en `ms-capacidad`: HU-6 en
`ms-bootcamp` es responsable de enviar solo capacidades exclusivas. No se
ejecuta procesamiento en segundo plano para estas eliminaciones; cada reintento
avanza la misma operacion.

## Swagger

Con el servicio iniciado, Swagger UI esta en `/swagger-ui.html` y el contrato
OpenAPI en `/v3/api-docs`.

## Consultar capacidades por IDs

`POST /capacidades/por-ids` requiere `Content-Type: application/json` y una
unica cabecera `X-Role: ADMIN` (esta cabecera no autentica al consumidor):

```json
{"ids":[1,2]}
```

La lista debe contener entre 1 y 100 enteros positivos. Los IDs repetidos se
deduplican y los inexistentes se omiten. La respuesta `200` es una lista sin
orden garantizado, por ejemplo:

```json
[{"id":1,"nombre":"Backend","tecnologias":[{"id":1,"nombre":"Java"}]}]
```

Una tecnologia con respuesta `404` se omite; otros fallos del servicio de
tecnologias producen `503`. Se devuelve `400` ante entrada invalida, `403`
si falta o es invalida la cabecera y `500` ante errores internos.
