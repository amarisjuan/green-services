-- Green Services | Propuesta inicial de esquema para Supabase (PostgreSQL)
-- BORRADOR para revisar. NO ejecutado contra ninguna base de datos.
-- Basado en 01_Datos/*.csv y 02_Documentacion/Diccionario_de_datos.md
-- Solo área Comercial: sin compras ni proveedores.

-- ========== Catálogos ==========
create table productos (
  producto_id      varchar(10) primary key,        -- PRO01..PRO10
  nombre           text not null,
  familia          text not null,                  -- Software, Continuidad, Soporte, Servicios
  tipo             text not null check (tipo in ('Recurrente','Único')),
  moneda_lista     char(3) not null check (moneda_lista in ('COP','USD')),
  precio_lista     numeric(16,2) not null check (precio_lista >= 0),
  costo_referencia numeric(16,2) not null check (costo_referencia >= 0),
  vigencia_meses   int not null default 0 check (vigencia_meses >= 0),
  origen_datos     text not null default 'Prueba',
  constraint chk_vigencia check ((tipo = 'Único' and vigencia_meses = 0) or (tipo = 'Recurrente' and vigencia_meses > 0))
);

create table clientes (
  cliente_id       varchar(10) primary key,        -- CLI001..CLI120
  nombre           text not null,
  sector           text,                           -- Servicios, Industria, Educación, Comercio
  ciudad           text,                           -- Barranquilla, Bogotá, Medellín, Cali
  fecha_alta       date not null,
  canal_preferido  text check (canal_preferido in ('Correo','Llamada')),
  origen_datos     text not null default 'Prueba'
);

create table trm (
  fecha        date primary key,                   -- serie diaria 2025-01-01..2026-10-31 (incluye fines de semana)
  cop_por_usd  numeric(12,2) not null check (cop_por_usd > 0),
  origen       text not null                       -- 'Serie de prueba; no es TRM oficial'
);

-- ========== Transacciones ==========
create table ventas (
  venta_id         varchar(12) primary key,        -- VEN00001..
  fecha            date not null,
  cliente_id       varchar(10) not null references clientes(cliente_id),
  producto_id      varchar(10) not null references productos(producto_id),
  cantidad         int not null check (cantidad > 0),
  moneda           char(3) not null check (moneda in ('COP','USD')),
  precio_unitario  numeric(16,2) not null check (precio_unitario >= 0),
  descuento_pct    numeric(5,2) not null default 0 check (descuento_pct between 0 and 100),
  estado           text not null check (estado in ('Confirmada','Anulada')),
  origen_datos     text not null default 'Prueba'
);
create index idx_ventas_cliente_fecha on ventas (cliente_id, fecha);
create index idx_ventas_producto on ventas (producto_id);

create table base_instalada (
  instalacion_id   varchar(12) primary key,        -- INS0001..
  cliente_id       varchar(10) not null references clientes(cliente_id),
  producto_id      varchar(10) not null references productos(producto_id),
  fecha_inicio     date not null,
  fecha_fin        date not null,                  -- fin previsto de cobertura
  unidades         int not null check (unidades > 0),
  origen_datos     text not null default 'Prueba',
  check (fecha_fin >= fecha_inicio)
);
create index idx_bi_cliente on base_instalada (cliente_id);
create index idx_bi_fecha_fin on base_instalada (fecha_fin);

-- ========== Parámetros de negocio (editables, vienen de parametros_prueba.json) ==========
create table parametros (
  id                          smallint primary key default 1 check (id = 1),  -- una sola fila
  fecha_corte                 date not null,       -- 2026-10-31
  frecuente_min_transacciones int  not null,       -- 8
  frio_dias_sin_compra        int  not null,       -- 90
  renovacion_dias             int  not null,       -- 45
  horizonte_prediccion_dias   int  not null        -- 30
);

-- ========== Calidad de datos (para ventas_con_incidencias_OPCIONAL.csv) ==========
-- Todo en texto para poder cargar filas inválidas; NUNCA se mezcla con ventas.
create table ventas_staging (
  id               bigserial primary key,
  venta_id text, fecha text, cliente_id text, producto_id text, cantidad text,
  moneda text, precio_unitario text, descuento_pct text, estado text, origen_datos text,
  archivo_origen   text not null,
  cargado_en       timestamptz not null default now(),
  incidencia       text,                           -- duplicado, cliente inexistente, fecha inválida, moneda no cubierta...
  decision         text check (decision in ('Corregir','Aislar','Solicitar información'))
);

-- ========== Vistas de lectura ==========
-- Importe de cada venta convertido a COP con la TRM de su fecha.
create view v_ventas_cop as
select v.*,
       v.cantidad * v.precio_unitario * (1 - v.descuento_pct/100) as importe_origen,
       case when v.moneda = 'COP' then v.cantidad * v.precio_unitario * (1 - v.descuento_pct/100)
            else v.cantidad * v.precio_unitario * (1 - v.descuento_pct/100) * t.cop_por_usd end as importe_cop
from ventas v
left join trm t on t.fecha = v.fecha;

-- Vista por cliente (equivalente a Salidas/resumen_clientes.csv). Solo ventas Confirmadas <= corte.
create view v_resumen_clientes as
with p as (select * from parametros where id = 1),
vc as (
  select c.cliente_id, count(*) as transacciones, sum(c.importe_cop) as ingreso_cop, max(c.fecha) as ultima_compra
  from v_ventas_cop c, p where c.estado = 'Confirmada' and c.fecha <= p.fecha_corte
  group by c.cliente_id
),
bi as (
  select b.cliente_id,
         count(*) filter (where b.fecha_fin between p.fecha_corte and p.fecha_corte + p.renovacion_dias) as renovaciones_proximas,
         count(*) filter (where b.fecha_fin < p.fecha_corte) as coberturas_vencidas
  from base_instalada b, p where b.fecha_inicio <= p.fecha_corte
  group by b.cliente_id
)
select cl.cliente_id, p.fecha_corte,
       coalesce(vc.transacciones,0) as transacciones_confirmadas,
       round(coalesce(vc.ingreso_cop,0),2) as ingreso_cop,
       vc.ultima_compra,
       (p.fecha_corte - vc.ultima_compra) as dias_sin_compra,
       coalesce(vc.transacciones,0) >= p.frecuente_min_transacciones as frecuente,
       coalesce((p.fecha_corte - vc.ultima_compra) >= p.frio_dias_sin_compra, false) as frio,
       vc.cliente_id is null as sin_compras,
       coalesce(bi.renovaciones_proximas,0) as renovaciones_proximas,
       coalesce(bi.coberturas_vencidas,0) as coberturas_vencidas
from clientes cl cross join p
left join vc on vc.cliente_id = cl.cliente_id
left join bi on bi.cliente_id = cl.cliente_id;

-- Nota RLS: en Supabase, activar Row Level Security en todas las tablas antes de exponerlas
-- por la API pública. El backend Spring Boot debería conectarse por JDBC con un rol propio.
