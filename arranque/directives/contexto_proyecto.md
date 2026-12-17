# Contexto del proyecto

**Objetivo:** que el agente entienda el reto, los datos y las reglas antes de construir cualquier cosa.

**Entradas:**

| Nombre | Tipo | Origen | Obligatorio |
|---|---|---|---|
| Guía del reto | Markdown/PDF | `02_Documentacion/` | sí |
| Diccionario de datos | Markdown | `02_Documentacion/Diccionario_de_datos.md` | sí |
| Parámetros | JSON | `02_Documentacion/parametros_prueba.json` | sí |

**Herramientas:** lectura de archivos; no requiere scripts.

**Salidas:** ninguna. Es una directiva de consulta.

## Resumen del reto
Green Services and Solutions SAS (ciclo de vida de la información). **Desde 2026-11-25 el proyecto es solo Comercial:** vista por cliente con ventas, recurrencia, clientes frecuentes/fríos, base instalada y renovaciones para que el equipo comercial sepa a quién llamar. Se quitaron compras, proveedores y lo de Operaciones y Gerencia Financiera (trazabilidad, confiabilidad, parámetros, exposición a la TRM). Usuario: Comercial. Frecuencia: mensual. Stack: **Java + Spring Boot + Supabase**.

## Tablas (01_Datos)
| Tabla | Filas | Clave | Relaciones |
|---|---|---|---|
| clientes | 120 | cliente_id (CLI001) | — |
| productos | 10 | producto_id (PRO01) | — |
| ventas | 1407 | venta_id (VEN00001) | cliente_id, producto_id, fecha→trm |
| base_instalada | 243 | instalacion_id (INS0001) | cliente_id, producto_id |
| trm_prueba | 669 | fecha | — |
| ventas_con_incidencias_OPCIONAL | 81 | — | Solo para practicar calidad. Nunca se mezcla. |

## Reglas de negocio
- Importe = cantidad × precio_unitario × (1 − descuento_pct/100). COP no se convierte; USD × cop_por_usd **de la misma fecha**. Nunca sumar monedas sin convertir.
- Solo ventas `Confirmada`. Las `Anulada` no cuentan ni en ingreso ni en frecuencia.
- Corte: `fecha_corte` de parametros (2026-10-31).
- Frecuente: ≥ 8 ventas confirmadas al corte. Frío: ≥ 90 días sin compra. Sin compras: categoría aparte. Frecuente y frío son independientes.
- Renovación próxima: fecha_fin entre corte y corte+45 días (inclusive). Vencida: fecha_fin < corte.
- Prioridad (regla, no predicción): 1) frío, 2) renovación próxima o vencida, 3) resto.
- No unir ventas×compras por producto (duplica importes). No hay trazabilidad compra→venta: no afirmar margen real.
- Predicción (opcional): compra en 30 días, partición temporal (train mar-2025..abr-2026, ajuste may-jun 2026, prueba jul-sep 2026). Comparar con regla "compró en últimos 30 días".

## Valores de referencia (05_Validacion)
1371 ventas confirmadas · ingreso 5.647.449.456,36 COP · 41 clientes fríos al corte.

## Pendiente con la empresa
Definición real de cliente frío, periodicidad de renovación, indicadores de éxito, permisos de uso de datos, significado de «com».

**Casos extremos:**

| Condición | Qué hacer |
|---|---|
| Una regla de aquí contradice al usuario | Manda el usuario; registrar en APRENDIZAJES.md si es decisión de diseño |

**Requiere confirmación:** no. Es solo lectura.

## Aprendizajes

<!-- append-only, ver reglas en CLAUDE.md -->
