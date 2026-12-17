-- Bandeja de envíos: no repetir al mismo cliente, pausar clientes y saltar un envío puntual.
-- Solo agrega; no cambia nada de lo que crearon V1 a V7.

-- Días que deben pasar antes de volver a escribirle al mismo cliente (0 = sin límite, como antes).
alter table config_envios add column no_repetir_dias int not null default 7 check (no_repetir_dias between 0 and 90);

-- Pausas por cliente. fecha vacía = pausado hasta que se reanude; con fecha = solo se salta el envío de ese día.
create table envios_pausas (
  id          bigserial primary key,
  cliente_id  varchar(10) not null,
  fecha       date,
  motivo      text,
  creado_en   timestamptz not null default now()
);
create unique index ux_envios_pausas on envios_pausas (cliente_id, coalesce(fecha, date '1900-01-01'));

alter table envios_pausas enable row level security;
