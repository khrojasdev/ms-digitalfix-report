# ms-digitalfix-report

**Proyecto:** DigitalFix - Gestion de ordenes de trabajo para una red de 20 empresas de mantenimiento electrico  
**Componente:** Microservicio  
**Asignatura:** DSY1107 Desarrollo Cloud Native I - Duoc UC  
**Primera entrega (EP1):** 14 de septiembre de 2026

## Descripcion

Reporteria: indicadores de la red construidos a partir de eventos, sin tocar la base transaccional.

## Tecnologias

Spring Boot 3, RabbitMQ, Spring Data JPA, Oracle

## API (solo ADMIN, siempre de su empresa)

| Ruta | Que devuelve |
|---|---|
| `GET /api/reports/indicators?periodo=24h\|7d\|30d` | Total de ordenes, tiempo medio de resolucion (min) y conteo por estado |
| `GET /api/reports/top-services?periodo=` | Servicios mas solicitados |
| `GET /api/reports/orders-by-hour?periodo=` | Ordenes por hora del dia (0 a 23), siempre las 24 horas |

En tiempo real (ADMIN y SUPERVISOR), armado con los eventos de Kafka:

| Ruta | Que devuelve |
|---|---|
| `GET /api/reports/en-vivo` | Ordenes abiertas por estado, lo que paso en la ultima hora (creadas, asignadas, reasignadas, liberadas, cerradas, canceladas), eventos por minuto, tiempo medio hasta asignar, ordenes por reasignar con su motivo, alertas de SLA activas y los ultimos 20 eventos |
| `GET /api/reports/alertas-sla` | Alertas de SLA activas |

## Mensajeria (RabbitMQ)

`ordenes.negocio.exchange` --`ordenes.eventos.*`--> `ordenes.reportes.queue` (DLQ
`ordenes.reportes.dlq`). Nombres en `application.yml` (`amqp.*`), beans en
`config/RabbitMQConfig`, consumidor en `mensajeria.ordenes.OrdenEventoConsumer`.
El consumidor solo lee el mensaje; la proyeccion (`service.ProyeccionDeOrdenes`)
mantiene la tabla `ordenes_reporte`.

| Situacion | Decision (`mensajeria.ProcesadorDeMensajes`) |
|---|---|
| Se aplico el evento | `ACK` |
| Mensaje invalido (JSON ilegible, sin orden, tipo o empresa) | `NACK` sin reencolar: a la DLQ de inmediato |
| Falla transitoria (base de datos o red) | Hasta `amqp.reintentos.maximo` intentos (1 s, 2 s, 4 s...), luego a la DLQ |
| Otro error | `NACK` a la DLQ sin reintentar |

## Streaming (Kafka)

Report consume `digitalfix.ordenes.actividad` y produce `digitalfix.sla.alertas`.
Todo lo de Kafka esta en `streaming` y `config/KafkaStreamingConfig`; la logica
(panel y SLA) en `envivo`, sin dependencias de Kafka.

Consumidor (`streaming.ActividadOrdenListener`, `@KafkaListener`):

- Consumer group `report-tiempo-real` con 3 consumidores (uno por particion).
  Si se levanta otra instancia, el grupo se reparte las particiones con
  rebalanceo incremental (`CooperativeStickyAssignor`).
- `enable-auto-commit=false` y `ack-mode=record`: el offset se confirma despues
  de procesar cada evento.
- `ErrorHandlingDeserializer` + `JsonDeserializer` con DTO propio
  (`ActividadOrdenEvento`, ignora campos desconocidos).
- Al arrancar relee cada particion desde el inicio y rearma el panel (Kafka
  guarda 7 dias); los duplicados se descartan por `eventoId`.

Errores (`DefaultErrorHandler`):

| Situacion | Que pasa |
|---|---|
| JSON ilegible | Directo a `digitalfix.ordenes.actividad.DLT` con los bytes originales |
| Evento que no cumple el contrato (sin orden o empresa, version o estado desconocidos) | `EventoInvalido`: directo al .DLT, sin reintentar |
| Otra falla | 3 reintentos (1 s, 2 s, 4 s) y luego al .DLT |

Cada mensaje en el .DLT lleva en cabeceras el topico, la particion y el offset
de origen y la excepcion, para revisarlo en Kafka UI.

Alertas de SLA (`envivo.DetectorSla`): se revisan al llegar cada evento y cada
30 s. Clave `ordenId:tipo`; el topico es `compact,delete`, asi queda el ultimo
estado de cada alerta. Al salir la orden del estado se publica la misma alerta
con `activa=false`.

| Tipo | Cuando | Limite (variable de entorno) |
|---|---|---|
| `SIN_ASIGNAR` | CREADA sin tecnico | 30 min (`SLA_MINUTOS_SIN_ASIGNAR`) |
| `SIN_TECNICO` | Un tecnico libero la orden | inmediata (`SLA_MINUTOS_POR_REASIGNAR`) |
| `DESPLAZAMIENTO_EXCEDIDO` | EN_DESPLAZAMIENTO | 90 min (`SLA_MINUTOS_EN_DESPLAZAMIENTO`) |
| `EJECUCION_EXCEDIDA` | EN_EJECUCION | 240 min (`SLA_MINUTOS_EN_EJECUCION`) |

Severidad MEDIA al pasar el limite y ALTA al doble (o de inmediato si la orden
quedo sin tecnico). Las consumen ms-digitalfix-notify (aviso al supervisor) y el
BFF (panel en vivo).

El panel vive en memoria: con una sola instancia (y 3 consumidores) ve todas
las particiones. Para escalar a varias instancias el estado tendria que pasar
a un almacen compartido; las alertas y el .DLT no cambian.

## Pruebas

`./mvnw test` (H2 en memoria): eventos con el formato real de workorders de
punta a punta, aislamiento por empresa, ordenes por hora, acceso solo ADMIN y la
politica de ACK/reintento/DLQ.

Streaming: el panel y el SLA con un reloj de prueba (duplicados, eventos fuera de
orden, ventana de una hora, alertas que se agravan y se resuelven) y
`KafkaActividadIntegracionTest` con un broker embebido: evento -> panel -> alerta,
JSON roto al .DLT sin detener al consumidor y evento invalido al .DLT sin reintentos.

## Integrantes

| Integrante | GitHub |
|---|---|
| Kevin Rojas | @khrojasdev |
| Christopher Perez | @ChrisPerezV |
| Diego Lopez | @DiegoLopez-f |

## Repositorios del proyecto

- [`digitalfix-frontend`](https://github.com/khrojasdev/digitalfix-frontend) - Frontend
- [`ms-digitalfix-bff`](https://github.com/khrojasdev/ms-digitalfix-bff) - BFF / API interna
- [`ms-digitalfix-usuarios`](https://github.com/khrojasdev/ms-digitalfix-usuarios) - Microservicio
- [`ms-digitalfix-catalog`](https://github.com/khrojasdev/ms-digitalfix-catalog) - Microservicio
- [`ms-digitalfix-workorders`](https://github.com/khrojasdev/ms-digitalfix-workorders) - Microservicio
- [`ms-digitalfix-notify`](https://github.com/khrojasdev/ms-digitalfix-notify) - Microservicio
- [`ms-digitalfix-report`](https://github.com/khrojasdev/ms-digitalfix-report) - Microservicio **(este)**
- [`ms-digitalfix-audit`](https://github.com/khrojasdev/ms-digitalfix-audit) - Microservicio
- [`digitalfix-infra`](https://github.com/khrojasdev/digitalfix-infra) - Infraestructura


## Tablero

El backlog completo vive en un unico GitHub Project que enlaza los ocho repositorios.
Columnas: Backlog, To Do, In Progress, In Review, Done. Limite de trabajo en curso: 2 tarjetas por persona.

## Como se trabaja aqui

1. Cada tarea del tablero tiene su propia rama, indicada en el cuerpo del issue.
2. `git switch <rama>` - nunca se trabaja directamente sobre `main`.
3. Commits con Conventional Commits: `feat(catalogo): agrega endpoint de servicios`.
4. Pull request hacia `main` con `Closes #<numero del issue>` en la descripcion.
5. Revisa un companero distinto del autor. Recien ahi se hace merge.

Referencias entre repositorios: `khrojasdev/otro-repo#12`.

## Configuracion

Ninguna credencial vive en este repositorio. Todo llega por variables de entorno;
revisa `.env.example` para saber cuales.
