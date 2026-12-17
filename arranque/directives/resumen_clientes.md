# Resumen por cliente

**Objetivo:** obtener por cliente transacciones confirmadas, ingreso en COP, última compra, días sin compra, frecuente, frío, renovaciones próximas, coberturas vencidas y prioridad.

**Entradas:**

| Nombre | Tipo | Origen | Obligatorio |
|---|---|---|---|
| Datos | CSV o tablas Supabase | `01_Datos/` o vista `v_resumen_clientes` | sí |
| Parámetros | JSON | `02_Documentacion/parametros_prueba.json` | sí |

**Herramientas:** en Supabase, `select * from v_resumen_clientes`. En la app, un servicio Spring Boot que replique `04_Codigo/ejemplo_operaciones.py`.

**Salidas:** `.tmp/resumen_clientes.csv` (o endpoint REST en la app).

**Casos extremos:**

| Condición | Qué hacer |
|---|---|
| Cliente inexistente (ej. CLI999) | Responder "cliente no encontrado"; no inventar historial |
| Venta en USD sin TRM para su fecha | Error explícito; no asumir tasa |
| Totales distintos a 05_Validacion (1371 / 5647449456.36 / 41) | El cálculo está mal; revisar antes de entregar |

**Requiere confirmación:** no. Solo lectura.

## Aprendizajes

<!-- append-only, ver reglas en CLAUDE.md -->
