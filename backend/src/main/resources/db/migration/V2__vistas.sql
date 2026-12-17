-- Vistas de lectura (útiles desde el panel de Supabase). La API calcula lo mismo en Java.

-- Ventas confirmadas con su importe en COP.
create view v_ventas_confirmadas as
select v.*, c.nombre as cliente, p.nombre as producto, p.familia
from ventas v
join clientes c on c.cliente_id = v.cliente_id
join productos p on p.producto_id = v.producto_id
where v.estado = 'Confirmada';

-- Ingreso mensual en COP (solo confirmadas).
create view v_ingreso_mensual as
select date_trunc('month', fecha)::date as mes,
       count(*) as transacciones,
       round(sum(importe_cop), 2) as ingreso_cop,
       round(sum(importe_cop) filter (where moneda = 'USD'), 2) as ingreso_usd_en_cop
from ventas
where estado = 'Confirmada'
group by 1;
