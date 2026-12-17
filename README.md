# Microservicio de capacidades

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
