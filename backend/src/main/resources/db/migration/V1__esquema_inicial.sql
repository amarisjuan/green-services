-- Green Services · Esquema inicial (Supabase / PostgreSQL)
-- Fuente: 01_Datos del paquete oficial + trazabilidad del prototipo green_mvp.
-- Cada fila cargada guarda de dónde salió: lote, archivo, fila y huella del contenido.

-- ========== Control de cargas ==========
create table lotes_carga (
  lote_id        varchar(32) primary key,
  fecha_carga    timestamptz not null default now(),
  ruta_origen    text not null,
  estado         varchar(20) not null check (estado in ('CARGADO','VALIDADO_SIN_GUARDAR'))
);

create table bitacora_cargas (
  id                bigserial primary key,
  lote_id           varchar(32) not null references lotes_carga(lote_id),
  archivo           text not null,
  hash_archivo      varchar(64) not null,
  filas_leidas      int not null,
  filas_rechazadas  int not null,
  filas_cargadas    int not null
);

create table rechazos (
  id               bigserial primary key,
  lote_id          varchar(32) not null references lotes_carga(lote_id),
  archivo_origen   text not null,
  fila_origen      int not null,
  registro_id      text,
  motivo           text not null,
  contenido        text not null
);

-- ========== Parámetros de negocio (parametros_prueba.json) ==========
create table parametros (
  id                          smallint primary key default 1 check (id = 1),
  fecha_corte                 date not null,
  frecuente_min_transacciones int  not null check (frecuente_min_transacciones > 0),
  frio_dias_sin_compra        int  not null check (frio_dias_sin_compra > 0),
  renovacion_dias             int  not null check (renovacion_dias >= 0),
  horizonte_prediccion_dias   int  not null check (horizonte_prediccion_dias > 0),
  actualizado_en              timestamptz not null default now()
);

-- Cifras oficiales de 05_Validacion para comparar automáticamente
create table referencia_validacion (
  indicador   varchar(60) primary key,
  valor       numeric(20,2) not null,
  fuente      text not null
);

-- ========== Catálogos ==========
create table proveedores (
  proveedor_id   varchar(10) primary key,
  nombre         text not null,
  origen_datos   text not null,
  lote_id varchar(32) not null, archivo_origen text not null, fila_origen int not null, hash_registro varchar(16) not null
);

create table productos (
  producto_id      varchar(10) primary key,
  nombre           text not null,
  familia          text not null,
  tipo             varchar(12) not null check (tipo in ('Recurrente','Único')),
  moneda_lista     char(3) not null check (moneda_lista in ('COP','USD')),
  precio_lista     numeric(18,2) not null check (precio_lista >= 0),
  costo_referencia numeric(18,2) not null check (costo_referencia >= 0),
  vigencia_meses   int not null check (vigencia_meses >= 0),
  origen_datos     text not null,
  lote_id varchar(32) not null, archivo_origen text not null, fila_origen int not null, hash_registro varchar(16) not null
);

create table clientes (
  cliente_id       varchar(10) primary key,
  nombre           text not null,
  sector           text,
  ciudad           text,
  fecha_alta       date not null,
  canal_preferido  text,
  origen_datos     text not null,
  lote_id varchar(32) not null, archivo_origen text not null, fila_origen int not null, hash_registro varchar(16) not null
);

-- La serie es de prueba: NO es la TRM oficial.
create table trm (
  fecha        date primary key,
  cop_por_usd  numeric(12,2) not null check (cop_por_usd > 0),
  origen       text not null,
  lote_id varchar(32) not null, archivo_origen text not null, fila_origen int not null, hash_registro varchar(16) not null
);

-- ========== Transacciones ==========
-- Una fila = una operación de un producto (no una factura de varias líneas).
-- importe_origen = cantidad × precio_unitario × (1 − descuento_pct/100)
-- importe_cop    = importe_origen (COP) o importe_origen × TRM del mismo día (USD)
-- Las anuladas se guardan (trazabilidad) pero NUNCA suman en indicadores.
create table ventas (
  venta_id         varchar(12) primary key,
  fecha            date not null,
  cliente_id       varchar(10) not null references clientes(cliente_id),
  producto_id      varchar(10) not null references productos(producto_id),
  cantidad         int not null check (cantidad > 0),
  moneda           char(3) not null check (moneda in ('COP','USD')),
  precio_unitario  numeric(18,2) not null check (precio_unitario > 0),
  descuento_pct    numeric(5,2) not null default 0 check (descuento_pct between 0 and 100),
  estado           varchar(12) not null check (estado in ('Confirmada','Anulada')),
  trm_aplicada     numeric(12,2),                    -- TRM de la misma fecha (solo USD)
  importe_origen   numeric(22,4) not null,
  importe_cop      numeric(22,4) not null,
  origen_datos     text not null,
  lote_id varchar(32) not null, archivo_origen text not null, fila_origen int not null, hash_registro varchar(16) not null,
  check ((moneda = 'USD') = (trm_aplicada is not null))
);
create index idx_ventas_cliente_fecha on ventas (cliente_id, fecha);
create index idx_ventas_producto on ventas (producto_id);
create index idx_ventas_estado_fecha on ventas (estado, fecha);

-- compras a proveedores: NO hay trazabilidad compra→venta, no permite margen contable real.
create table compras (
  compra_id        varchar(12) primary key,
  fecha            date not null,
  proveedor_id     varchar(10) not null references proveedores(proveedor_id),
  producto_id      varchar(10) not null references productos(producto_id),
  cantidad         int not null check (cantidad > 0),
  moneda           char(3) not null check (moneda in ('COP','USD')),
  costo_unitario   numeric(18,2) not null check (costo_unitario >= 0),
  trm_aplicada     numeric(12,2),
  costo_cop        numeric(22,4) not null,
  origen_datos     text not null,
  lote_id varchar(32) not null, archivo_origen text not null, fila_origen int not null, hash_registro varchar(16) not null
);
create index idx_compras_producto_fecha on compras (producto_id, fecha);

-- fecha_fin = fin previsto de cobertura (no es una compra futura confirmada).
create table base_instalada (
  instalacion_id   varchar(12) primary key,
  cliente_id       varchar(10) not null references clientes(cliente_id),
  producto_id      varchar(10) not null references productos(producto_id),
  fecha_inicio     date not null,
  fecha_fin        date not null,
  unidades         int not null check (unidades > 0),
  origen_datos     text not null,
  lote_id varchar(32) not null, archivo_origen text not null, fila_origen int not null, hash_registro varchar(16) not null,
  check (fecha_fin >= fecha_inicio)
);
create index idx_bi_cliente on base_instalada (cliente_id);
create index idx_bi_fecha_fin on base_instalada (fecha_fin);
