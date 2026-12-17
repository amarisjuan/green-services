-- Segmentación de negocio pedida por Green: Empleados, Inactivos, Gran reserva y Regulares.
-- Umbrales editables (no vienen en parametros_prueba.json).
alter table parametros add column inactivo_dias int not null default 180 check (inactivo_dias > 0);
alter table parametros add column gran_reserva_percentil numeric(4,2) not null default 0.80
  check (gran_reserva_percentil > 0 and gran_reserva_percentil < 1);

-- Los datos no traen quién es empleado: se marca a mano. Sin llave foránea a propósito,
-- para que las marcas se conserven aunque se recargue el paquete.
create table clientes_etiquetas (
  cliente_id      varchar(10) primary key,
  empleado        boolean not null default false,
  nota            text,
  actualizado_en  timestamptz not null default now()
);
alter table clientes_etiquetas enable row level security;
