-- Envíos de correo a clientes: contacto por cliente, calendario y historial.
-- Nada se envía mientras no haya SMTP configurado y el calendario esté apagado (activo = false).

-- Correo de contacto por cliente (el paquete no lo trae). Sin llave foránea a propósito,
-- para que se conserve aunque se recargue el paquete.
create table contactos_clientes (
  cliente_id      varchar(10) primary key,
  nombre_contacto text,
  correo          text check (correo is null or correo ~* '^[^@\s]+@[^@\s]+\.[^@\s]+$'),
  actualizado_en  timestamptz not null default now()
);

-- Una sola fila con la programación.
create table config_envios (
  id               smallint primary key default 1 check (id = 1),
  activo           boolean not null default false,              -- calendario encendido o apagado
  modo             varchar(10) not null default 'PRUEBA' check (modo in ('PRUEBA','REAL')),
  correo_prueba    text,                                        -- en modo PRUEBA todo llega aquí
  dias_semana      text not null default 'LUN,MIE,VIE',         -- LUN,MAR,MIE,JUE,VIE,SAB,DOM
  fechas           text not null default '',                    -- fechas puntuales AAAA-MM-DD separadas por coma
  hora             time not null default '08:00',
  cantidad         int  not null default 5 check (cantidad between 1 and 50),
  actualizado_en   timestamptz not null default now()
);
insert into config_envios (id) values (1);

-- Historial: un registro por correo intentado.
create table envios (
  id            bigserial primary key,
  fecha         timestamptz not null default now(),
  origen        varchar(12) not null check (origen in ('MANUAL','PROGRAMADO')),
  modo          varchar(10) not null check (modo in ('PRUEBA','REAL')),
  cliente_id    varchar(10) not null,
  destinatario  text,
  asunto        text not null,
  estado        varchar(10) not null check (estado in ('ENVIADO','FALLIDO','OMITIDO')),
  detalle       text
);
create index idx_envios_fecha on envios (fecha desc);

alter table contactos_clientes enable row level security;
alter table config_envios enable row level security;
alter table envios enable row level security;
