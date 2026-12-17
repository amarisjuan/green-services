# Green Services · Tablero comercial

Proyecto completo del tablero comercial de Green Services. Todos los datos son de prueba.

| Carpeta | Contenido |
|---|---|
| `backend/` | Versión actual: Java 21 + Spring Boot + Supabase (tablero, analítica, envíos, asesor). Ver `backend/README.md`. |
| `netlify_demo/` | Demo estática del tablero (la misma que está en el repositorio `green-tablero`). |
| `arranque/` | Esquema inicial, directivas y validación de datos de la primera etapa. |
| `archivos_demo_subida/` | Archivos CSV de ejemplo para probar la subida de datos (válidos y con errores). |
| `docs/` | Presentaciones, manual en PDF y esquema SQL propuesto. |
| `capturas/`, `imagenes/`, `mascota/` | Capturas de pantalla, marca y mascota. |

Las claves de Supabase y del correo van en un archivo `.env` local que no se sube (ver `backend/.env.example`).
