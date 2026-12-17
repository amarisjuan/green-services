-- Líneas de negocio de Green (greencss.com): a qué línea pertenece cada producto.
-- Los datos de prueba no traen este dato: esta es una PROPUESTA para revisar con el equipo comercial.
-- Se puede cambiar aquí (o en Supabase) sin tocar código. Sin llave foránea a propósito,
-- para que la asignación se conserve aunque se recargue el paquete.
create table lineas_producto (
  producto_id     varchar(10) primary key,
  linea           text not null check (linea in
                    ('Cloud & Data Center','Cybersecurity','End User Solutions','Flex GPT','Professional Services')),
  actualizado_en  timestamptz not null default now()
);
alter table lineas_producto enable row level security;

insert into lineas_producto (producto_id, linea) values
  ('PRO01', 'Flex GPT'),               -- Licencia de gestión documental
  ('PRO02', 'Cybersecurity'),          -- Servicio de respaldo
  ('PRO03', 'End User Solutions'),     -- Soporte operativo
  ('PRO04', 'Professional Services'),  -- Implementación documental
  ('PRO05', 'Cloud & Data Center'),    -- Migración de información
  ('PRO06', 'Cloud & Data Center'),    -- Almacenamiento de información
  ('PRO07', 'End User Solutions'),     -- Capacitación de usuarios
  ('PRO08', 'Flex GPT'),               -- Licencia de consulta
  ('PRO09', 'Cybersecurity'),          -- Revisión de continuidad
  ('PRO10', 'Flex GPT');               -- Digitalización
