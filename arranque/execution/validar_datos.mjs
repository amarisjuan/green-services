// Valida los CSV de 01_Datos. Sin dependencias externas.
// Uso: node execution/validar_datos.mjs --dir 01_Datos [--ventas ventas.csv]
import { readFileSync, existsSync } from 'node:fs';
import { join } from 'node:path';

function arg(name, def) {
  const i = process.argv.indexOf('--' + name);
  return i > -1 ? process.argv[i + 1] : def;
}
function out(obj, code) { process.stdout.write(JSON.stringify(obj, null, 2) + '\n'); process.exit(code); }

function leerCsv(ruta) {
  const txt = readFileSync(ruta, 'utf8').replace(/^﻿/, '');
  const lineas = txt.split(/\r?\n/).filter(l => l.length);
  const cab = lineas[0].split(',');
  return lineas.slice(1).map(l => { const v = l.split(','); return Object.fromEntries(cab.map((c, i) => [c, v[i] ?? ''])); });
}
const fechaValida = s => /^\d{4}-\d{2}-\d{2}$/.test(s) && new Date(s + 'T00:00:00Z').toISOString().slice(0, 10) === s;

try {
  const dir = arg('dir');
  if (!dir) throw new Error('Falta --dir');
  const archivoVentas = arg('ventas', 'ventas.csv');
  const nombres = { clientes: 'clientes.csv', productos: 'productos.csv', proveedores: 'proveedores.csv', trm: 'trm_prueba.csv', ventas: archivoVentas, compras: 'compras.csv', base_instalada: 'base_instalada.csv' };
  for (const f of Object.values(nombres)) if (!existsSync(join(dir, f))) throw new Error('No existe ' + join(dir, f));
  const t = Object.fromEntries(Object.entries(nombres).map(([k, f]) => [k, leerCsv(join(dir, f))]));

  const inc = [];
  const add = (tabla, id, problema) => inc.push({ tabla, id, problema });
  const ids = (tabla, campo) => {
    const s = new Set();
    for (const r of t[tabla]) { if (s.has(r[campo])) add(tabla, r[campo], 'id duplicado'); s.add(r[campo]); }
    return s;
  };
  const cli = ids('clientes', 'cliente_id'), pro = ids('productos', 'producto_id'), prv = ids('proveedores', 'proveedor_id');
  ids('ventas', 'venta_id'); ids('compras', 'compra_id'); ids('base_instalada', 'instalacion_id');
  const trm = new Set(t.trm.map(r => r.fecha));
  const altas = Object.fromEntries(t.clientes.map(c => [c.cliente_id, c.fecha_alta]));

  for (const r of t.ventas) {
    const id = r.venta_id;
    if (!cli.has(r.cliente_id)) add('ventas', id, 'cliente inexistente: ' + r.cliente_id);
    if (!pro.has(r.producto_id)) add('ventas', id, 'producto inexistente: ' + r.producto_id);
    if (!fechaValida(r.fecha)) add('ventas', id, 'fecha inválida: ' + r.fecha);
    else if (altas[r.cliente_id] && r.fecha < altas[r.cliente_id]) add('ventas', id, 'venta anterior a fecha_alta');
    if (!['COP', 'USD'].includes(r.moneda)) add('ventas', id, 'moneda no admitida: ' + r.moneda);
    else if (r.moneda === 'USD' && fechaValida(r.fecha) && !trm.has(r.fecha)) add('ventas', id, 'sin TRM para la fecha');
    if (!(Number(r.cantidad) > 0) || !Number.isInteger(Number(r.cantidad))) add('ventas', id, 'cantidad inválida: ' + r.cantidad);
    if (r.precio_unitario === '' || !(Number(r.precio_unitario) >= 0)) add('ventas', id, 'precio vacío o inválido');
    if (!['Confirmada', 'Anulada'].includes(r.estado)) add('ventas', id, 'estado inválido: ' + r.estado);
  }
  for (const r of t.compras) {
    if (!prv.has(r.proveedor_id)) add('compras', r.compra_id, 'proveedor inexistente');
    if (!pro.has(r.producto_id)) add('compras', r.compra_id, 'producto inexistente');
    if (r.moneda === 'USD' && !trm.has(r.fecha)) add('compras', r.compra_id, 'sin TRM para la fecha');
  }
  for (const r of t.base_instalada) {
    if (!cli.has(r.cliente_id)) add('base_instalada', r.instalacion_id, 'cliente inexistente');
    if (!pro.has(r.producto_id)) add('base_instalada', r.instalacion_id, 'producto inexistente');
    if (r.fecha_fin < r.fecha_inicio) add('base_instalada', r.instalacion_id, 'fecha_fin anterior a fecha_inicio');
  }
  const conteos = Object.fromEntries(Object.entries(t).map(([k, v]) => [k, v.length]));
  conteos.ventas_confirmadas = t.ventas.filter(v => v.estado === 'Confirmada').length;
  out({ success: inc.length === 0, data: { archivo_ventas: archivoVentas, conteos, incidencias: inc }, error: inc.length ? `${inc.length} incidencias` : null }, inc.length ? 1 : 0);
} catch (e) {
  process.stderr.write((e.stack || String(e)) + '\n');
  out({ success: false, data: {}, error: e.message }, 2);
}
