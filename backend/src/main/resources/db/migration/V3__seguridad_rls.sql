-- Supabase publica el esquema "public" por su API REST (PostgREST) con la llave anon.
-- Se activa Row Level Security SIN políticas: nadie con la llave anon/authenticated puede leer ni escribir.
-- El backend se conecta como dueño de las tablas (usuario postgres), así que no le afecta.
do $$
declare t text;
begin
  foreach t in array array['lotes_carga','bitacora_cargas','rechazos','parametros','referencia_validacion',
                           'proveedores','productos','clientes','trm','ventas','compras','base_instalada']
  loop
    execute format('alter table %I enable row level security', t);
  end loop;
end $$;

-- Las vistas se ejecutan con los permisos de quien consulta (no del dueño).
alter view v_ventas_confirmadas set (security_invoker = true);
alter view v_ingreso_mensual set (security_invoker = true);
