# Validar datos de entrada

**Objetivo:** comprobar que los CSV de 01_Datos tienen claves únicas, relaciones válidas, monedas cubiertas por la TRM y valores coherentes antes de cargarlos o usarlos.

**Entradas:**

| Nombre | Tipo | Origen | Obligatorio |
|---|---|---|---|
| --dir | ruta | carpeta con los CSV (normalmente `01_Datos`) | sí |
| --ventas | nombre de archivo | por defecto `ventas.csv`; usar el OPCIONAL solo para practicar | no |

**Herramientas:**
`node execution/validar_datos.mjs --dir 01_Datos`
`node execution/validar_datos.mjs --dir 01_Datos --ventas ventas_con_incidencias_OPCIONAL.csv`

**Salidas:** JSON en stdout `{ success, data: { conteos, incidencias[] }, error }`. Código de salida 0 si no hay incidencias, 1 si las hay, 2 si falla la lectura.

**Casos extremos:**

| Condición | Qué hacer |
|---|---|
| Hay incidencias en ventas.csv limpio | Detenerse y reportar; no cargar a Supabase |
| Se valida el archivo OPCIONAL | Se esperan 7 tipos de incidencias (ver 05_Validacion/Incidencias_esperadas.md); documentarlas, no corregir inventando valores |
| Falta un archivo | Reportar cuál; no continuar |

**Requiere confirmación:** no. Solo lee archivos.

## Aprendizajes

<!-- append-only, ver reglas en CLAUDE.md -->
