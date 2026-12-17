# Green Services · Backend (Java 21 + Spring Boot 3.5 + Supabase)

Tablero **Comercial**: carga el paquete oficial (`01_Datos`) en Supabase y calcula la vista por cliente, segmentos,
renovaciones, alertas comerciales y la probabilidad de compra, con las reglas de negocio del reto.

> Desde el 25/11/2026 el proyecto es solo Comercial. Se quitaron compras y proveedores (base de datos, migración V5)
> y las secciones de Operaciones y Gerencia Financiera (Trazabilidad, Confiabilidad, Datos y parámetros, exposición a la TRM).

> Datos de prueba. Ninguna cifra es un resultado real de Green Services.

## 1. Arrancar (doble clic)

Requisito: **Java 21**. Haga doble clic en **`iniciar.cmd`**:
- la primera vez abre el Bloc de notas para llenar `.env` con los datos de Supabase;
- la segunda vez arranca y **abre solo el tablero** en `http://localhost:8080`.
- Si la base está vacía, el tablero muestra el botón **Cargar datos ahora**.

A mano (opcional):

1. Copie `.env.example` como `.env` en esta carpeta y llene los datos de Supabase
   (botón **Connect → Session pooler**: host, usuario `postgres.<ref>` y contraseña).
2. Desde esta carpeta:
   ```bash
   # Windows
   mvnw.cmd spring-boot:run
   # Mac / Linux
   ./mvnw spring-boot:run
   ```
3. Tablero: `http://localhost:8080`. API documentada: `http://localhost:8080/swagger-ui.html`.
4. Cargue los datos (una vez): `POST /api/cargas` con cuerpo `{}`.

**Importante:** al arrancar, Flyway **crea las tablas en Supabase** (`db/migration`). Si no quiere tocar
el esquema, ponga `GREEN_FLYWAY_ENABLED=false`. La carga (`POST /api/cargas`) escribe datos; si la base
ya tiene datos responde 409 y solo los reemplaza con `{"reemplazar": true}`.

Pruebas (no necesitan base de datos): `mvnw test`.

## 2. Reglas de negocio implementadas

| Regla | Dónde |
|---|---|
| Importe = cantidad × precio × (1 − descuento/100). COP no se convierte; USD × TRM **del mismo día**. Sin TRM no se asume tasa (rechazo). | `ReglasNegocio` |
| Solo ventas **Confirmadas** ≤ corte suman ingreso y frecuencia. Las anuladas se guardan pero no suman. | `ResumenClientes`, `FichaClientes` |
| Frecuente ≥ 8 transacciones · Frío ≥ 90 días sin compra · Sin compras aparte · Frecuente y frío son independientes. | `ReglasNegocio` |
| Renovación próxima: fecha_fin entre corte y corte + 45 días (incluidos). Vencida: fecha_fin < corte. | `ReglasNegocio` |
| Prioridad por regla: frío → cobertura → seguimiento habitual. | `ReglasNegocio.prioridadRegla` |
| Umbrales de `parametros_prueba.json` → tabla `parametros` (solo lectura, `GET /api/parametros`). | `AnaliticaController` |
| Segmentos del prototipo (Frecuente, Ocasional, En riesgo, Frío, Nuevo) y renovación sobre la instalación más reciente. | `FichaClientes`, `Renovaciones` |
| Alertas: renovación vencida/próxima, cliente valioso en riesgo, reactivación. Cada una cita su evidencia. | `Alertas` |
| Modelo de compra a 30 días: regresión logística con partición temporal (port de `04_Codigo/modelo_compra.py`). | `ModeloCompra` |
| Calidad: lo inválido va a `rechazos` con su motivo; no se corrige ni se inventa. El archivo de incidencias nunca se mezcla. | `LectorPaquete` |
| Trazabilidad: cada fila guarda lote, archivo, fila y huella. Bitácora por archivo y lote. | `CargaRepositorio` |

## 3. Verificado contra 05_Validacion

`PaqueteOficialTest` comprueba, con los CSV reales del paquete:
- 1.371 ventas confirmadas, 5.647.449.456,37 COP (referencia …456,36, diferencia de redondeo), 41 clientes fríos, 26 renovaciones próximas.
- Las 120 filas de `Referencia_resumen_clientes.csv`, columna por columna.
- Las métricas de `Referencia_metricas_modelo.json` (umbral 0,4; matrices de validación, prueba y línea base; pesos).
- Segmentos y renovaciones del prototipo green_mvp (58 frecuentes, 41 fríos, 13 en riesgo, 8 ocasionales; 37 vencidas, 26 próximas, 10 reactivaciones).
- Las 7 incidencias sembradas en `ventas_con_incidencias_OPCIONAL.csv`.

«Cliente valioso en riesgo» da 10 (el prototipo da 25) porque aquí se usa el modelo oficial a 30 días en vez del
modelo de 90 días del prototipo.

## 4. Tablero web (frontend)

Va dentro del mismo backend (`src/main/resources/static`): no hay que instalar Node ni nada más. Secciones,
tomadas del prototipo green_mvp y ajustadas a las reglas oficiales:

| Sección | Para quién | Qué muestra |
|---|---|---|
| Llamada del día (inicio) | Vendedores | Los 5 clientes a llamar primero: razón, qué ofrecer según su base instalada y mensaje de WhatsApp listo; botón para ver los siguientes 5 |
| Resumen comercial | Comercial | Ventas confirmadas, ventas por mes, segmentos, alertas, oportunidades de renovación, tabla de cartera por segmento |
| Clientes y segmentos | Comercial | Mapa días sin comprar × ventas 12 meses, cartera filtrable |
| Ficha del cliente | Comercial | Reglas oficiales, productos, coberturas, alertas, ventas del cliente |
| Alertas del mes | Comercial | Lista priorizada con acción y evidencia; descarga para Excel |
| Renovaciones | Comercial | Coberturas vencidas, próximas y vigentes para vender la renovación |

## 5. Segmentos

Los del documento (informe de la data y prototipo green_mvp), según días sin comprar, antigüedad y frecuencia:
Frecuente, Ocasional, Nuevo, En riesgo, Frío y Sin compras. Con los datos de prueba: 58 Frecuentes, 8 Ocasionales,
13 En riesgo y 41 Fríos. El Resumen muestra la tabla "¿Cómo está la cartera de clientes?" con clientes,
ventas 12 meses, ventas históricas y mediana de días sin comprar por segmento.

## 6. Endpoints

| Método | Ruta | Qué devuelve |
|---|---|---|
| POST | `/api/cargas` | Carga el paquete en la base (`{"reemplazar": true}` para recargar) |
| GET | `/api/llamada-del-dia?cantidad=5&desde=0` | Clientes a llamar primero, con razón, oferta, mensaje y enlace de WhatsApp |
| GET | `/api/resumen` | Totales, segmentos y alertas por tipo |
| GET | `/api/resumen-clientes` | Vista por cliente con reglas oficiales |
| GET | `/api/clientes?segmento=&ciudad=&sector=&baseInstalada=` | Ficha 360 de cada cliente |
| GET | `/api/clientes/{id}` | Ficha + coberturas + alertas + ventas (404 si no existe) |
| GET | `/api/renovaciones?estado=VENCIDA\|PROXIMA\|VIGENTE` | Coberturas por cliente y producto |
| GET | `/api/alertas?tipo=&prioridad=` | Alertas del mes |
| GET | `/api/modelo` | Métricas del modelo frente a la regla base |
| GET | `/api/ingresos/mensual`, `/api/productos` | Consultas de apoyo |
| GET | `/api/parametros` | Umbrales de negocio (solo lectura) |
| GET | `/api/ventas/lineas` | Ventas confirmadas por línea de negocio (Cloud & Data Center, Cybersecurity, End User Solutions, Flex GPT, Professional Services): producto, fecha, monto en dólares, TRM del mismo día y valor en pesos. La línea de cada producto está en la tabla `lineas_producto` (V7), que es una propuesta editable. |
| GET | `/api/segmentos` | Cartera por segmento: clientes, ventas 12 m, históricas y mediana de días sin comprar |

## 7. Supabase

- Tablas: `clientes`, `productos`, `trm`, `ventas`, `base_instalada`, `parametros`,
  `referencia_validacion`, `lotes_carga`, `bitacora_cargas`, `rechazos` y las vistas `v_ventas_confirmadas`, `v_ingreso_mensual`.
- RLS activado en todas las tablas sin políticas: la llave pública (anon) de Supabase **no** puede leer nada.
  Solo el backend, que entra con el usuario de la base.
- Use el **Session pooler** (puerto 5432). La conexión directa `db.<ref>.supabase.co` solo funciona con IPv6.

## 8. Correos y envíos programados

Pantalla **Envíos programados**: los mensajes de la Llamada del día salen por correo con una plantilla HTML de la marca,
a mano (botón «Enviar los correos del día») o solos según un calendario (días de la semana, fechas puntuales, hora y
cantidad de clientes). Todo queda en el historial (tabla `envios`).

Salvaguardas:
- Sin `GREEN_SMTP_HOST` en `.env` no se envía nada.
- Modo **Prueba** (por defecto): todos los correos llegan al correo de prueba, con un aviso.
- Modo **Real**: solo a clientes con correo registrado (tabla `contactos_clientes`, se edita en la pantalla); el botón pide confirmación.
- El calendario arranca **apagado** y dispara una sola vez por día.

Variables en `.env`: `GREEN_SMTP_HOST`, `GREEN_SMTP_PORT`, `GREEN_SMTP_USUARIO`, `GREEN_SMTP_CLAVE`, `GREEN_CORREO_REMITENTE`,
`GREEN_CORREO_NOMBRE`, `GREEN_ZONA_HORARIA`. Gmail necesita una «contraseña de aplicación».
WhatsApp automático no está incluido: necesita la API de WhatsApp Business (Meta) con número verificado y plantillas aprobadas.

| Método | Ruta | Qué hace |
|---|---|---|
| GET | `/api/envios/estado` | SMTP configurado, calendario, próximo envío |
| PUT | `/api/envios/config` | Guarda el calendario y el modo |
| GET | `/api/envios/destinatarios` | Clientes del día con su correo |
| GET | `/api/envios/vista-previa?posicion=1` | Correo HTML tal como lo recibe el cliente |
| POST | `/api/envios/enviar` | Envía ya (`{"confirmarReal": true}` en modo real) |
| PUT | `/api/envios/contactos/{clienteId}` | Guarda el correo de contacto |
| GET | `/api/envios/historial` | Últimos envíos |

## 9. Asesor comercial para Claude (MCP)

El tablero trae un **servidor MCP** en `http://localhost:8080/mcp`: Claude puede consultar los datos y responder en español
("¿a quién llamo hoy?", "voy a ver al cliente 025 mañana", "¿qué pasa si recupero 10 clientes fríos?"). Usa los mismos
cálculos del tablero (`com.greenservices.asesor`), no una copia.

| Herramienta | Para qué |
|---|---|
| `llamar_hoy` | A quién llamar hoy, por qué, qué ofrecer y mensaje listo |
| `renovaciones_por_vencer` | Coberturas que vencen en un mes (AAAA-MM) o en los próximos N días desde el corte |
| `resumen_negocio` | Ventas, segmentos y alertas con dinero en juego |
| `buscar_clientes` | Clientes por segmento, ciudad o sector |
| `preparar_reunion` | Ficha de una página: historial, coberturas, riesgos, qué ofrecer y guion |
| `preparar_correo_cliente` | Correo listo para un cliente (no lo envía) |
| `simular_recuperacion` | Cuánto se ganaría al año recuperando N clientes de un segmento |
| `informe_semanal` / `enviar_informe_semanal` | Informe del lunes (verlo o enviarlo a un correo interno) |
| `preparar_campana_renovacion` → `enviar_campana` | Campaña de renovación en dos pasos: vista previa con código y envío con aprobación |

Salvaguardas de las acciones: nada sale sin la vista previa, el código (vale 30 minutos, un solo uso) y
`aprobado_por_el_usuario = true`; en modo REAL además `confirmar_real = true`. El envío pasa por el módulo de envíos,
así que valen las mismas reglas: sin SMTP no sale nada y en modo PRUEBA todo va al correo de prueba. Queda en el historial.

**Informe del lunes automático:** ponga `GREEN_INFORME_LUNES_PARA=gerente@empresa.com` en `.env` y cada lunes a las 7:00
le llega el informe (necesita SMTP configurado).

### Conectarlo en Claude Desktop (Windows)

1. Arranque el tablero (`iniciar.cmd`) y déjelo abierto.
2. En Claude Desktop: **Configuración → Desarrollador → Editar configuración**. Se abre `claude_desktop_config.json`.
3. Pegue esto (cambie la ruta si su carpeta es otra) y guarde:
   ```json
   {
     "mcpServers": {
       "asesor-green-services": {
         "command": "java",
         "args": ["C:\\Users\\JUAN\\Desktop\\2\\Green_Services_Recursos_de_Prueba\\backend_comercial\\asesor-claude\\PuenteMcp.java"]
       }
     }
   }
   ```
4. Cierre Claude Desktop por completo (también desde el ícono junto al reloj) y ábralo de nuevo.
   En el chat, el botón de herramientas muestra «asesor-green-services».

`PuenteMcp.java` solo pasa los mensajes de Claude al tablero; no necesita instalar nada más que Java 21.

Otras formas: Claude Code → `claude mcp add --transport http asesor-green http://localhost:8080/mcp`.
claude.ai (web) → **Configuración → Conectores → Agregar conector personalizado** con una dirección pública `https://…/mcp`
(claude.ai no puede entrar a `localhost`: hace falta publicar el tablero en internet con inicio de sesión; mientras la API
sea abierta, no lo publique). `GREEN_MCP_TOKEN` protege el asesor cuando se usa desde otro computador de la red (Claude Code o el puente).

## 10. Pendiente

- Pronóstico de ventas a 3 meses del prototipo (no se portó todavía).
- Comerciales y contactos: el paquete no los trae.
- Autenticación de la API (hoy es abierta; úsela solo en local mientras tanto).
