# Cargar datos en Supabase

**Objetivo:** crear el esquema en Supabase y cargar los CSV validados de 01_Datos.

**Entradas:**

| Nombre | Tipo | Origen | Obligatorio |
|---|---|---|---|
| Esquema | SQL | `supabase/esquema_propuesta.sql` | sí |
| CSV validados | CSV | `01_Datos/` | sí |
| SUPABASE_DB_URL | variable | `.env` | sí |

**Herramientas:** pendiente. Script previsto: `node execution/cargar_supabase.mjs --dir 01_Datos --esquema supabase/esquema_propuesta.sql` (aún no existe; crearlo cuando se apruebe el esquema). Orden de carga: productos, clientes, trm, ventas, base_instalada, parametros. (Compras y proveedores ya no se cargan: el proyecto quedó solo en Comercial.)

**Salidas:** JSON en stdout con filas insertadas por tabla. Log en `.tmp/carga_supabase.log`.

**Casos extremos:**

| Condición | Qué hacer |
|---|---|
| validar_datos devuelve incidencias | No cargar; reportar |
| La tabla ya existe con datos | Detenerse y preguntar; nunca DROP/TRUNCATE sin permiso |
| Falla de conexión | Revisar variable por nombre, sin imprimir su valor; máximo 3 intentos |

**Requiere confirmación:** sí. Antes de ejecutar el DDL (crear tablas) y otra vez antes de insertar datos, porque son escrituras en la base de datos.

## Aprendizajes

<!-- append-only, ver reglas en CLAUDE.md -->
