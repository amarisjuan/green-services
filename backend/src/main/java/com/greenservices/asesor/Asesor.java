package com.greenservices.asesor;

import com.greenservices.analitica.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * «Asesor comercial Green Services»: las respuestas que Claude le da al gerente, armadas con los mismos cálculos del
 * tablero (Llamada del día, fichas, renovaciones, alertas). No inventa datos: si algo no está en la base, lo dice.
 * Las acciones (enviar una campaña) siempre van en dos pasos: vista previa con código y envío con aprobación.
 */
public class Asesor {

    /** Lo que el asesor necesita del módulo de envíos (así se puede probar sin base de datos ni correo). */
    public interface Envios {
        boolean smtpConfigurado();
        String modo();
        String correoPrueba();
        Map<String, String> correosClientes();
        String enviarCampana(List<LlamadaDelDia.Llamada> lista, boolean confirmarReal);
        void enviarInterno(String para, String asunto, String texto, String html);
    }

    static final String ACLARACION = "_Datos de prueba: ninguna cifra es un resultado real de Green Services._";
    private static final DateTimeFormatter F = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final Duration VIGENCIA_CODIGO = Duration.ofMinutes(30);

    private final Supplier<AnaliticaService.Foto> foto;
    private final Envios envios;
    private final Clock reloj;
    private final SecureRandom azar = new SecureRandom();
    private final Map<String, Campana> pendientes = new java.util.concurrent.ConcurrentHashMap<>();

    record Campana(String codigo, String descripcion, List<String> clientes, Instant vence) {}

    public Asesor(Supplier<AnaliticaService.Foto> foto, Envios envios, Clock reloj) {
        this.foto = foto;
        this.envios = envios;
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ preguntas

    /** ¿A quién llamo hoy y qué le ofrezco? */
    public String llamarHoy(int cantidad) {
        var f = foto.get();
        int n = Math.max(1, Math.min(cantidad, 20));
        var lista = llamadas(f).stream().limit(n).toList();
        StringBuilder s = new StringBuilder("## A quién llamar hoy (" + lista.size() + " clientes)\n");
        s.append("Datos al corte del ").append(f.parametros().fechaCorte().format(F)).append(". Ordenados por urgencia.\n\n");
        for (var l : lista) {
            s.append("**").append(l.posicion()).append(". ").append(l.nombre()).append("** (").append(l.clienteId()).append(", ")
                    .append(l.ciudad()).append(", segmento ").append(l.segmento()).append(")\n")
                    .append("- Por qué: ").append(l.razon()).append(". ").append(l.porQue()).append(".\n")
                    .append("- Qué ofrecer: ").append(l.oferta()).append(" (").append(l.porQueOferta()).append(").\n")
                    .append("- Dinero en juego: ").append(cop(l.valorEnJuegoCop())).append(". Prioridad ").append(l.prioridad()).append(".\n")
                    .append("- Mensaje listo: «").append(l.mensajeWhatsapp()).append("»\n\n");
        }
        BigDecimal total = lista.stream().map(LlamadaDelDia.Llamada::valorEnJuegoCop).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        s.append("Total en juego en esta lista: **").append(cop(total)).append("**.\n\n").append(ACLARACION);
        return s.toString();
    }

    /** Renovaciones que vencen en un mes (AAAA-MM) o en los próximos N días desde la fecha de corte. */
    public String renovaciones(String mes, Integer dias, boolean incluirVencidas) {
        var f = foto.get();
        LocalDate corte = f.parametros().fechaCorte();
        LocalDate desde, hasta;
        String titulo;
        if (mes != null && !mes.isBlank()) {
            YearMonth ym;
            try { ym = YearMonth.parse(mes.trim()); } catch (Exception e) { return "El mes debe tener la forma AAAA-MM, por ejemplo 2026-11."; }
            desde = ym.atDay(1);
            hasta = ym.atEndOfMonth();
            titulo = "que vencen en " + ym.getMonth().getDisplayName(java.time.format.TextStyle.FULL, Locale.forLanguageTag("es")) + " de " + ym.getYear();
        } else {
            int d = dias == null ? 30 : Math.max(1, Math.min(dias, 365));
            desde = corte;
            hasta = corte.plusDays(d);
            titulo = "que vencen en los próximos " + d + " días (" + desde.format(F) + " a " + hasta.format(F) + ")";
        }
        var porVencer = f.renovaciones().stream().filter(r -> !r.fechaFin().isBefore(desde) && !r.fechaFin().isAfter(hasta))
                .sorted(Comparator.comparing(Renovaciones.Renovacion::fechaFin)).toList();
        var nombres = nombres(f);
        StringBuilder s = new StringBuilder("## Renovaciones " + titulo + "\n");
        s.append("Fecha de corte de los datos: ").append(corte.format(F)).append(".\n\n");
        if (porVencer.isEmpty()) s.append("No hay coberturas que venzan en ese periodo.\n");
        BigDecimal total = BigDecimal.ZERO;
        for (var r : porVencer) {
            s.append("- **").append(nombres.getOrDefault(r.clienteId(), r.clienteId())).append("** (").append(r.clienteId()).append("): ")
                    .append(r.producto()).append(", ").append(r.unidades()).append(" unidad(es), vence el ").append(r.fechaFin().format(F))
                    .append(r.valorUltimoCop() == null || r.valorUltimoCop().signum() == 0 ? "" : ". Valor de la última compra: " + cop(r.valorUltimoCop())).append(".\n");
            if (r.valorUltimoCop() != null) total = total.add(r.valorUltimoCop());
        }
        s.append("\n**").append(porVencer.size()).append(" coberturas**, valor de referencia ").append(cop(total)).append(".\n");
        if (incluirVencidas) {
            var vencidas = f.renovaciones().stream().filter(r -> r.estado() == Renovaciones.Estado.VENCIDA && r.diasParaVencer() >= -90)
                    .sorted(Comparator.comparing(Renovaciones.Renovacion::fechaFin).reversed()).toList();
            s.append("\n### Ya vencidas en los últimos 90 días (").append(vencidas.size()).append(")\n");
            vencidas.stream().limit(25).forEach(r -> s.append("- ").append(nombres.getOrDefault(r.clienteId(), r.clienteId())).append(" (")
                    .append(r.clienteId()).append("): ").append(r.producto()).append(", venció el ").append(r.fechaFin().format(F)).append(".\n"));
            if (vencidas.size() > 25) s.append("- … y ").append(vencidas.size() - 25).append(" más.\n");
        }
        s.append("\nPara escribirles, pida «prepara la campaña de renovación». ").append(ACLARACION);
        return s.toString();
    }

    /** Foto general del negocio: ventas, segmentos y alertas. */
    public String resumenNegocio() {
        var f = foto.get();
        var t = f.totales();
        StringBuilder s = new StringBuilder("## Resumen comercial al " + t.fechaCorte().format(F) + "\n");
        s.append("- Clientes: ").append(t.clientes()).append(". Ventas confirmadas: ").append(t.transaccionesConfirmadas())
                .append(" por ").append(cop(t.ingresoCop())).append(".\n");
        s.append("- Ventas de los últimos 12 meses: ").append(cop(suma(f.fichas(), FichaClientes.Ficha::ventas12mCop))).append(".\n");
        s.append("- Clientes fríos (90+ días sin comprar): ").append(t.clientesFrios()).append(". Frecuentes: ").append(t.clientesFrecuentes()).append(".\n");
        s.append("- Renovaciones próximas: ").append(t.renovacionesProximas()).append(". Coberturas vencidas: ").append(t.coberturasVencidas()).append(".\n\n");
        s.append("### Segmentos\n");
        f.fichas().stream().collect(Collectors.groupingBy(FichaClientes.Ficha::segmento, TreeMap::new, Collectors.toList()))
                .forEach((k, v) -> s.append("- ").append(k).append(": ").append(v.size()).append(" clientes, ventas 12 meses ")
                        .append(cop(suma(v, FichaClientes.Ficha::ventas12mCop))).append(".\n"));
        s.append("\n### Alertas del mes\n");
        f.alertas().stream().collect(Collectors.groupingBy(Alertas.Alerta::tipo, TreeMap::new, Collectors.toList()))
                .forEach((k, v) -> s.append("- ").append(k).append(": ").append(v.size()).append(" clientes, ")
                        .append(cop(v.stream().map(Alertas.Alerta::valorEnJuegoCop).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add)))
                        .append(" en juego.\n"));
        s.append("\n").append(ACLARACION);
        return s.toString();
    }

    /** Lista de clientes con filtros opcionales. */
    public String buscarClientes(String segmento, String ciudad, String sector, int limite) {
        var f = foto.get();
        var l = f.fichas().stream()
                .filter(x -> vacio(segmento) || sinTildes(segmento).equalsIgnoreCase(sinTildes(x.segmento())))
                .filter(x -> vacio(ciudad) || sinTildes(ciudad).equalsIgnoreCase(sinTildes(x.ciudad())))
                .filter(x -> vacio(sector) || sinTildes(sector).equalsIgnoreCase(sinTildes(x.sector())))
                .sorted(Comparator.comparing((FichaClientes.Ficha x) -> x.ventasHistoricasCop() == null ? BigDecimal.ZERO : x.ventasHistoricasCop()).reversed())
                .toList();
        StringBuilder s = new StringBuilder("## Clientes encontrados: " + l.size() + "\n");
        l.stream().limit(Math.max(1, Math.min(limite, 120))).forEach(x -> s.append("- **").append(x.nombre()).append("** (").append(x.clienteId())
                .append("): ").append(x.segmento()).append(", ").append(x.ciudad()).append(", ").append(x.sector())
                .append(". Ventas históricas ").append(cop(x.ventasHistoricasCop())).append(", ")
                .append(x.recenciaDias() == null ? "sin compras" : x.recenciaDias() + " días sin comprar").append(".\n"));
        if (l.size() > limite) s.append("- … y ").append(l.size() - limite).append(" más.\n");
        if (l.isEmpty()) s.append("Ninguno cumple esos filtros. Segmentos válidos: Frecuente, Ocasional, Nuevo, En riesgo, Frío, Sin compras.\n");
        return s.toString();
    }

    // ------------------------------------------------------------------ preparación de reuniones

    /** Ficha de una página para una reunión con el cliente. */
    public String fichaReunion(String cliente) {
        var f = foto.get();
        var c = buscar(f, cliente);
        if (c == null) return "No encontré al cliente «" + cliente + "». Pruebe con el código (por ejemplo 025 o CLI025). No se inventa historial.";
        var res = f.resumen().stream().filter(x -> x.clienteId().equals(c.clienteId())).findFirst().orElse(null);
        var cob = f.renovaciones().stream().filter(x -> x.clienteId().equals(c.clienteId())).sorted(Comparator.comparing(Renovaciones.Renovacion::fechaFin)).toList();
        var al = f.alertas().stream().filter(x -> x.clienteId().equals(c.clienteId())).toList();
        var ll = llamadas(f).stream().filter(x -> x.clienteId().equals(c.clienteId())).findFirst().orElse(null);

        StringBuilder s = new StringBuilder("# Ficha para la reunión: " + c.nombre() + " (" + c.clienteId() + ")\n");
        s.append(c.sector()).append(" · ").append(c.ciudad()).append(" · Cliente desde ").append(fecha(c.fechaAlta()))
                .append(" · Prefiere ").append(c.canalPreferido()).append("\n\n");
        s.append("## Cómo va\n");
        s.append("- Segmento: **").append(c.segmento()).append("**").append(res != null && res.frecuente() && !FichaClientes.FRECUENTE.equals(c.segmento()) ? " (compra con frecuencia)" : "").append(".\n");
        s.append("- Compras confirmadas: ").append(c.transacciones()).append(", por ").append(cop(c.ventasHistoricasCop()))
                .append(". Últimos 12 meses: ").append(cop(c.ventas12mCop())).append(".\n");
        s.append("- Última compra: ").append(fecha(c.ultimaCompra())).append(c.recenciaDias() == null ? "" : " (hace " + c.recenciaDias() + (c.recenciaDias() == 1 ? " día)" : " días)"))
                .append(". Ticket promedio: ").append(cop(c.ticketPromedioCop())).append(".\n");
        if (c.cicloRecompraDias() != null)
            s.append("- Suele comprar cada ").append(Math.round(c.cicloRecompraDias())).append(" días. Próxima compra estimada: ").append(fecha(c.proximaCompraEstimada())).append(".\n");
        if (c.probabilidadCompra() != null)
            s.append(String.format(Locale.ROOT, "- Probabilidad de compra en 30 días (modelo): %.0f%%.%n", c.probabilidadCompra() * 100));
        s.append("\n## Qué ha comprado\n");
        c.productos().stream().sorted(Comparator.comparing(FichaClientes.ProductoComprado::valorCop, Comparator.nullsLast(Comparator.reverseOrder()))).limit(6)
                .forEach(p -> s.append("- ").append(p.producto()).append(": ").append(p.transacciones()).append(" compra(s), ")
                        .append(cop(p.valorCop())).append(", última ").append(fecha(p.ultimaCompra())).append(".\n"));
        if (c.productos().isEmpty()) s.append("- Todavía no tiene compras confirmadas.\n");
        s.append("\n## Coberturas instaladas\n");
        cob.forEach(r -> s.append("- ").append(r.producto()).append(" (").append(r.unidades()).append(" u.): ")
                .append(switch (r.estado()) { case VENCIDA -> "**vencida** desde el "; case PROXIMA -> "**vence pronto**, el "; default -> "vigente hasta el "; })
                .append(r.fechaFin().format(F)).append(".\n"));
        if (cob.isEmpty()) s.append("- No tiene base instalada registrada.\n");
        s.append("\n## Riesgos y alertas\n");
        al.forEach(a -> s.append("- **").append(a.tipo()).append("** (prioridad ").append(a.prioridad()).append("): ").append(a.detalle())
                .append(". En juego: ").append(cop(a.valorEnJuegoCop())).append(".\n"));
        if (al.isEmpty()) s.append("- Sin alertas este mes.\n");
        s.append("\n## Qué ofrecerle\n");
        if (ll != null) {
            s.append("- **").append(ll.oferta()).append("**: ").append(ll.porQueOferta()).append(".\n\n");
            s.append("## Guion sugerido\n").append(ll.guionLlamada()).append("\n");
        } else {
            String sugerido = sugerido(f, c);
            s.append("- **").append(sugerido == null ? "Seguimiento habitual" : sugerido).append("**")
                    .append(sugerido == null ? ": conversar sobre su operación actual." : ": lo tienen clientes parecidos y este cliente aún no.").append("\n");
        }
        s.append("\n").append(ACLARACION);
        return s.toString();
    }

    /** Correo listo para un cliente (asunto y cuerpo), sin enviarlo. */
    public String correoCliente(String cliente) {
        var f = foto.get();
        var c = buscar(f, cliente);
        if (c == null) return "No encontré al cliente «" + cliente + "». Pruebe con el código (por ejemplo 025 o CLI025).";
        var ll = llamadas(f).stream().filter(x -> x.clienteId().equals(c.clienteId())).findFirst().orElse(null);
        String correo = envios.correosClientes().get(c.clienteId());
        StringBuilder s = new StringBuilder("## Correo para " + c.nombre() + " (" + c.clienteId() + ")\n");
        s.append("Para: ").append(correo == null ? "(sin correo registrado: agréguelo en Envíos programados del tablero)" : correo).append("\n");
        if (ll != null) {
            s.append("Asunto: **").append(ll.asuntoCorreo()).append("**\n\n").append(ll.mensajeCorreo()).append("\n\n");
            s.append("Motivo: ").append(ll.razon()).append(". ").append(ll.porQue()).append(".\n");
        } else {
            String sugerido = sugerido(f, c);
            String oferta = sugerido == null ? c.productoPrincipal() : sugerido;
            s.append("Asunto: **Propuesta").append(oferta == null ? "" : ": " + oferta).append(" · Green Services**\n\n")
                    .append("Buen día,\n\nQueremos saber cómo le ha ido con nuestros productos")
                    .append(oferta == null ? "" : " y contarle de " + oferta + ", que le puede servir")
                    .append(". ¿Le parece si hablamos esta semana?\n\nQuedamos atentos.\nEquipo comercial · Green Services\n\n");
            s.append("Motivo: seguimiento habitual (no tiene alertas este mes).\n");
        }
        s.append("\nEste correo **no se ha enviado**. Puede copiarlo, o enviarlo desde el tablero (Envíos programados).");
        return s.toString();
    }

    // ------------------------------------------------------------------ simulador

    /** ¿Qué pasa si recupero N clientes de un segmento (por defecto, fríos)? */
    public String simular(int cantidad, String segmento, Integer tasaExitoPct) {
        var f = foto.get();
        String seg = vacio(segmento) ? FichaClientes.FRIO : segmento;
        int tasa = tasaExitoPct == null ? 100 : Math.max(1, Math.min(tasaExitoPct, 100));
        var candidatos = f.fichas().stream().filter(x -> sinTildes(seg).equalsIgnoreCase(sinTildes(x.segmento())))
                .filter(x -> x.transacciones() > 0)
                .sorted(Comparator.comparing(Asesor::valorAnual).reversed().thenComparing(FichaClientes.Ficha::clienteId)).toList();
        if (candidatos.isEmpty()) return "No hay clientes con compras en el segmento «" + seg + "».";
        int n = Math.max(1, Math.min(cantidad, candidatos.size()));
        var elegidos = candidatos.subList(0, n);
        BigDecimal anual = elegidos.stream().map(Asesor::valorAnual).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal esperado = anual.multiply(BigDecimal.valueOf(tasa)).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
        BigDecimal ventas12 = suma(f.fichas(), FichaClientes.Ficha::ventas12mCop);
        StringBuilder s = new StringBuilder("## Simulación: recuperar " + n + " clientes del segmento " + seg + "\n");
        s.append("Se eligen los ").append(n).append(" que más compraban (de ").append(candidatos.size()).append(" en el segmento).\n\n");
        s.append("- Si vuelven a comprar como antes, sumarían **").append(cop(anual)).append(" al año**.\n");
        if (tasa < 100) s.append("- Con una tasa de éxito del ").append(tasa).append("%: **").append(cop(esperado)).append(" al año**.\n");
        else for (int t : new int[]{30, 50}) s.append("- Si solo vuelve el ").append(t).append("%: ")
                .append(cop(anual.multiply(BigDecimal.valueOf(t)).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP))).append(" al año.\n");
        if (ventas12.signum() > 0)
            s.append(String.format(Locale.ROOT, "- Equivale a %.1f%% más que las ventas de los últimos 12 meses (%s).%n",
                    esperado.multiply(BigDecimal.valueOf(100)).divide(ventas12, 4, RoundingMode.HALF_UP).doubleValue(), cop(ventas12)));
        s.append("\n### Los clientes de la simulación\n");
        elegidos.forEach(x -> s.append("- ").append(x.nombre()).append(" (").append(x.clienteId()).append("): compraba ")
                .append(cop(valorAnual(x))).append(" al año; lleva ").append(x.recenciaDias()).append(" días sin comprar. Producto principal: ")
                .append(x.productoPrincipal()).append(".\n"));
        s.append("\nCómo se calcula: ventas históricas de cada cliente divididas por los años que estuvo comprando (mínimo un año). ")
                .append("Es una estimación para decidir, no una venta asegurada. ").append(ACLARACION);
        return s.toString();
    }

    static BigDecimal valorAnual(FichaClientes.Ficha x) {
        if (x.ventasHistoricasCop() == null || x.primeraCompra() == null || x.ultimaCompra() == null) return BigDecimal.ZERO;
        long dias = Math.max(365, Duration.between(x.primeraCompra().atStartOfDay(), x.ultimaCompra().atStartOfDay()).toDays() + 1);
        return x.ventasHistoricasCop().multiply(BigDecimal.valueOf(365)).divide(BigDecimal.valueOf(dias), 0, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------------ informe del lunes

    public record Informe(String asunto, String texto, String html) {}

    /** Informe semanal: qué pasó, a quién llamar y cuánto dinero está en juego. */
    public Informe informeSemanal() {
        var f = foto.get();
        LocalDate corte = f.parametros().fechaCorte();
        var ventas = f.negocio().ventas().stream().filter(v -> v.confirmada() && !v.fecha().isAfter(corte)).toList();
        BigDecimal semana = ventas.stream().filter(v -> v.fecha().isAfter(corte.minusDays(7))).map(Datos.Venta::importeCop).reduce(BigDecimal.ZERO, BigDecimal::add);
        long nSemana = ventas.stream().filter(v -> v.fecha().isAfter(corte.minusDays(7))).count();
        BigDecimal mes = ventas.stream().filter(v -> v.fecha().isAfter(corte.minusDays(30))).map(Datos.Venta::importeCop).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal mesAnterior = ventas.stream().filter(v -> v.fecha().isAfter(corte.minusDays(60)) && !v.fecha().isAfter(corte.minusDays(30)))
                .map(Datos.Venta::importeCop).reduce(BigDecimal.ZERO, BigDecimal::add);
        var proximas = f.renovaciones().stream().filter(r -> r.estado() == Renovaciones.Estado.PROXIMA).toList();
        BigDecimal enJuego = f.alertas().stream().map(Alertas.Alerta::valorEnJuegoCop).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        var top = llamadas(f).stream().limit(5).toList();

        StringBuilder s = new StringBuilder();
        s.append("# Informe comercial de la semana\n");
        s.append("Datos al ").append(corte.format(F)).append(".\n\n## Qué pasó\n");
        s.append("- Última semana: ").append(nSemana).append(" ventas confirmadas por ").append(cop(semana)).append(".\n");
        s.append("- Últimos 30 días: ").append(cop(mes)).append(" (30 días anteriores: ").append(cop(mesAnterior)).append(", ")
                .append(variacion(mes, mesAnterior)).append(").\n");
        s.append("- Clientes fríos: ").append(f.totales().clientesFrios()).append(". Renovaciones próximas: ").append(proximas.size())
                .append(". Coberturas vencidas: ").append(f.totales().coberturasVencidas()).append(".\n\n");
        s.append("## Dinero en juego\n");
        s.append("- **").append(cop(enJuego)).append("** en ").append(f.alertas().size()).append(" alertas abiertas.\n");
        f.alertas().stream().collect(Collectors.groupingBy(Alertas.Alerta::tipo, TreeMap::new, Collectors.toList()))
                .forEach((k, v) -> s.append("  - ").append(k).append(": ").append(v.size()).append(" (")
                        .append(cop(v.stream().map(Alertas.Alerta::valorEnJuegoCop).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add))).append(")\n"));
        s.append("\n## A quién llamar esta semana\n");
        top.forEach(l -> s.append(l.posicion()).append(". **").append(l.nombre()).append("** (").append(l.clienteId()).append("): ")
                .append(l.razon()).append(". Ofrecer ").append(l.oferta()).append(". En juego ").append(cop(l.valorEnJuegoCop())).append(".\n"));
        s.append("\n").append(ACLARACION.replace("_", ""));
        String texto = s.toString();
        String asunto = "Informe comercial de la semana · " + LocalDate.now(reloj).format(F);
        return new Informe(asunto, texto, aHtml(texto));
    }

    public String enviarInforme(String para) {
        if (vacio(para) || !para.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) return "Indique un correo válido para el informe.";
        if (!envios.smtpConfigurado())
            return "No se envió: falta configurar el correo de salida en el archivo .env (GREEN_SMTP_HOST, usuario, clave y remitente). "
                    + "Mientras tanto, aquí está el informe para copiarlo:\n\n" + informeSemanal().texto();
        var i = informeSemanal();
        envios.enviarInterno(para.trim(), i.asunto(), i.texto(), i.html());
        return "Listo: el informe de la semana se envió a " + para.trim() + ".";
    }

    // ------------------------------------------------------------------ campaña de renovación (acción con aprobación)

    /** Paso 1: arma la campaña y devuelve la vista previa y un código. No envía nada. */
    public String prepararCampanaRenovacion(String estado, int limite) {
        var f = foto.get();
        String e = vacio(estado) ? "AMBAS" : estado.trim().toUpperCase(Locale.ROOT);
        var lista = llamadas(f).stream().filter(l -> switch (e) {
            case "VENCIDA", "VENCIDAS" -> Alertas.RENOVACION_VENCIDA.equals(l.razon());
            case "PROXIMA", "PROXIMAS", "PRÓXIMA", "PRÓXIMAS" -> Alertas.RENOVACION_PROXIMA.equals(l.razon());
            default -> l.razon().startsWith("Renovación");
        }).limit(Math.max(1, Math.min(limite, 50))).toList();
        if (lista.isEmpty()) return "No hay clientes con renovaciones pendientes para esa campaña.";
        var correos = envios.correosClientes();
        long conCorreo = lista.stream().filter(l -> correos.containsKey(l.clienteId())).count();
        pendientes.values().removeIf(c -> c.vence().isBefore(reloj.instant()));
        String codigo = codigo();
        String desc = "Campaña de renovación (" + switch (e) { case "VENCIDA", "VENCIDAS" -> "vencidas"; case "AMBAS" -> "vencidas y próximas"; default -> "próximas"; } + ")";
        pendientes.put(codigo, new Campana(codigo, desc, lista.stream().map(LlamadaDelDia.Llamada::clienteId).toList(), reloj.instant().plus(VIGENCIA_CODIGO)));

        boolean prueba = !"REAL".equals(envios.modo());
        StringBuilder s = new StringBuilder("## Vista previa: " + desc + "\n");
        s.append("**Todavía no se ha enviado nada.**\n\n");
        s.append("- Clientes: ").append(lista.size()).append(" (").append(conCorreo).append(" con correo registrado).\n");
        s.append("- Modo de envío: **").append(prueba ? "PRUEBA" : "REAL").append("**. ")
                .append(prueba ? "Todos los correos llegan al correo de prueba (" + Objects.requireNonNullElse(envios.correoPrueba(), "sin definir") + "), no a los clientes."
                        : "Los correos llegan a los clientes que tienen correo registrado.").append("\n");
        s.append("- Correo de salida configurado: ").append(envios.smtpConfigurado() ? "sí" : "**no** (no saldrá nada hasta configurarlo en .env)").append(".\n\n");
        s.append("### Destinatarios\n");
        lista.forEach(l -> s.append("- ").append(l.nombre()).append(" (").append(l.clienteId()).append("): ").append(l.oferta()).append(". ")
                .append(prueba ? "va al correo de prueba" : correos.getOrDefault(l.clienteId(), "sin correo registrado, se omite")).append("\n"));
        var ej = lista.get(0);
        s.append("\n### Ejemplo del correo (").append(ej.nombre()).append(")\nAsunto: ").append(ej.asuntoCorreo()).append("\n\n").append(ej.mensajeCorreo()).append("\n\n");
        s.append("**Código de aprobación: ").append(codigo).append("** (vale 30 minutos).\n");
        s.append("Para enviar, el usuario debe decir explícitamente que aprueba el envío. Pregúntele antes de usar enviar_campana.");
        return s.toString();
    }

    /** Paso 2: envía la campaña aprobada, a través del módulo de envíos (mismas salvaguardas del tablero). */
    public String enviarCampana(String codigo, boolean aprobado, boolean confirmarReal) {
        if (!aprobado) return "No se envió nada: falta la aprobación explícita del usuario.";
        var c = codigo == null ? null : pendientes.get(codigo.trim().toUpperCase(Locale.ROOT));
        if (c == null || c.vence().isBefore(reloj.instant()))
            return "El código no existe o ya venció. Prepare la campaña de nuevo para ver la vista previa y obtener un código.";
        if ("REAL".equals(envios.modo()) && !confirmarReal)
            return "El tablero está en modo REAL: los correos irían a los clientes. Pida al usuario una confirmación adicional y repita con confirmar_real = true.";
        if (!envios.smtpConfigurado())
            return "No se envió nada: falta configurar el correo de salida en el archivo .env (GREEN_SMTP_HOST, usuario, clave y remitente). "
                    + "El código sigue vigente hasta " + LocalDateTime.ofInstant(c.vence(), reloj.getZone()).toLocalTime().withNano(0) + ".";
        var f = foto.get();
        Set<String> ids = new HashSet<>(c.clientes());
        var correos = envios.correosClientes();
        var lista = llamadas(f).stream().filter(l -> ids.contains(l.clienteId()))
                .map(l -> LlamadaDelDia.conCorreo(l, correos.get(l.clienteId()))).toList();
        String resultado = envios.enviarCampana(lista, confirmarReal);
        pendientes.remove(c.codigo());
        return c.descripcion() + ": " + resultado + " Todo queda en el historial de Envíos programados del tablero.";
    }

    // ------------------------------------------------------------------ apoyo

    private static List<LlamadaDelDia.Llamada> llamadas(AnaliticaService.Foto f) {
        return LlamadaDelDia.calcular(f.fichas(), f.renovaciones(), f.alertas(), f.modelo() == null ? null : f.modelo().umbral());
    }

    private static String sugerido(AnaliticaService.Foto f, FichaClientes.Ficha c) {
        Map<String, Set<String>> instalado = new HashMap<>();
        f.renovaciones().forEach(r -> instalado.computeIfAbsent(r.clienteId(), k -> new HashSet<>()).add(r.producto()));
        Map<String, Set<String>> comprado = new HashMap<>();
        f.fichas().forEach(x -> comprado.put(x.clienteId(), new HashSet<>(x.productos().stream().map(FichaClientes.ProductoComprado::producto).toList())));
        return LlamadaDelDia.complemento(c.clienteId(), instalado, comprado);
    }

    /** Acepta «025», «25», «CLI025» o parte del nombre. */
    static FichaClientes.Ficha buscar(AnaliticaService.Foto f, String q) {
        if (vacio(q)) return null;
        String t = q.trim();
        String digitos = t.replaceAll("\\D", "");
        if (!digitos.isEmpty() && t.replaceAll("(?i)cliente|cli|de|prueba|\\s|\\d", "").isEmpty()) {
            String id = "CLI" + String.format("%03d", Integer.parseInt(digitos));
            var x = f.fichas().stream().filter(c -> c.clienteId().equalsIgnoreCase(id)).findFirst();
            if (x.isPresent()) return x.get();
        }
        var exacto = f.fichas().stream().filter(c -> c.clienteId().equalsIgnoreCase(t) || c.nombre().equalsIgnoreCase(t)).findFirst();
        if (exacto.isPresent()) return exacto.get();
        var parcial = f.fichas().stream().filter(c -> sinTildes(c.nombre()).toLowerCase(Locale.ROOT).contains(sinTildes(t).toLowerCase(Locale.ROOT))).toList();
        return parcial.size() == 1 ? parcial.get(0) : null;
    }

    private static Map<String, String> nombres(AnaliticaService.Foto f) {
        Map<String, String> m = new HashMap<>();
        f.fichas().forEach(x -> m.put(x.clienteId(), x.nombre()));
        return m;
    }

    private String codigo() {
        String letras = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        StringBuilder b = new StringBuilder("GS-");
        for (int i = 0; i < 6; i++) b.append(letras.charAt(azar.nextInt(letras.length())));
        return b.toString();
    }

    static String cop(BigDecimal v) {
        if (v == null) return "sin dato";
        var s = new DecimalFormatSymbols(Locale.ROOT);
        s.setGroupingSeparator('.');
        return "$" + new DecimalFormat("#,##0", s).format(v.setScale(0, RoundingMode.HALF_UP)) + " COP";
    }

    private static String fecha(LocalDate d) { return d == null ? "sin dato" : d.format(F); }

    private static String variacion(BigDecimal a, BigDecimal b) {
        if (b == null || b.signum() == 0) return "sin comparación";
        double p = a.subtract(b).multiply(BigDecimal.valueOf(100)).divide(b, 2, RoundingMode.HALF_UP).doubleValue();
        return String.format(Locale.ROOT, "%s%.1f%%", p >= 0 ? "+" : "", p);
    }

    private static BigDecimal suma(List<FichaClientes.Ficha> l, java.util.function.Function<FichaClientes.Ficha, BigDecimal> g) {
        return l.stream().map(g).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static boolean vacio(String s) { return s == null || s.isBlank(); }

    static String sinTildes(String s) {
        return s == null ? "" : java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").trim();
    }

    /** Markdown sencillo → HTML del correo (títulos, negritas y viñetas), escapando todo lo demás. */
    static String aHtml(String md) {
        StringBuilder h = new StringBuilder("<div style=\"font-family:Arial,sans-serif;color:#1f2d27;max-width:640px\">");
        boolean lista = false;
        for (String linea : md.split("\n")) {
            String t = esc(linea).replaceAll("\\*\\*(.+?)\\*\\*", "<b>$1</b>");
            boolean item = linea.startsWith("- ") || linea.startsWith("  - ") || linea.matches("^\\d+\\. .*");
            if (item && !lista) { h.append("<ul>"); lista = true; }
            if (!item && lista) { h.append("</ul>"); lista = false; }
            if (linea.startsWith("# ")) h.append("<h1 style=\"color:#2e7d4f\">").append(t.substring(2)).append("</h1>");
            else if (linea.startsWith("## ")) h.append("<h2 style=\"color:#2e7d4f\">").append(t.substring(3)).append("</h2>");
            else if (item) h.append("<li>").append(t.replaceFirst("^\\s*- ", "")).append("</li>");
            else if (!linea.isBlank()) h.append("<p>").append(t).append("</p>");
        }
        if (lista) h.append("</ul>");
        return h.append("</div>").toString();
    }

    private static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;"); }
}
