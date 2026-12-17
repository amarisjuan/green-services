# Aprendizajes del proyecto Green Services

<!-- Más recientes arriba. Reglas de registro en CLAUDE.md. -->

- **2026-11-25 — Giro: solo Comercial:** se quitaron de la web Trazabilidad, Confiabilidad y Datos y parámetros, y la exposición a la TRM del Resumen. En la base se borran `compras` y `proveedores` (migración V5). La TRM se queda porque convierte las ventas en dólares.
  **Por qué importa:** no volver a agregar vistas de Operaciones o Gerencia Financiera sin que el usuario lo pida. Respaldo de antes del cambio: `respaldo_antes_de_comercial.zip`.

- **2026-11-21 — Stack del proyecto:** Backend en Java + Spring Boot, base de datos en Supabase (PostgreSQL). Mismo enfoque que el proyecto de la inmobiliaria.
  **Por qué importa:** la lógica de los scripts Python de 04_Codigo se porta a Java; los scripts de execution/ son de apoyo (validación y carga), no el producto.
- **2026-11-21 — Datos de prueba, no reales:** todo lo de 01_Datos es sintético (semilla 212026). La TRM es una serie de prueba, no oficial.
  **Por qué importa:** nunca presentar cifras como resultados reales de Green Services.
- **2026-11-21 — Archivo con incidencias aislado:** `ventas_con_incidencias_OPCIONAL.csv` tiene errores sembrados y nunca se mezcla con `ventas.csv`; va a `ventas_staging`.
  **Por qué importa:** mezclarlo rompe totales y el modelo.
