-- Giro del proyecto: queda solo el área Comercial.
-- Se quitan las tablas de compras a proveedores (Operaciones / Gerencia Financiera).
-- La TRM se conserva porque convierte a pesos las ventas en dólares.
drop table if exists compras;
drop table if exists proveedores;
