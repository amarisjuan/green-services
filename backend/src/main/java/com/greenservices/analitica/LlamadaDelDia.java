package com.greenservices.analitica;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * «Llamada del día»: a qué clientes llamar primero, por qué y qué ofrecerles.
 * Usa la misma priorización de las alertas (renovación vencida → cliente valioso en riesgo → renovación próxima
 * → reactivación) y suma a los clientes con alta probabilidad de compra según el modelo.
 * Un cliente aparece una sola vez, con su razón más fuerte. La lista se arma por turnos (el mejor de cada razón,
 * luego el segundo de cada razón...) para que cada grupo de 5 mezcle renovaciones, riesgo, probabilidad y reactivación.
 * Es una sugerencia para el vendedor, no una venta asegurada.
 */
public final class LlamadaDelDia {
    private LlamadaDelDia() {}

    public static final String ALTA_PROBABILIDAD = "Alta probabilidad de compra";
    /** Cuántos clientes, de mayor a menor probabilidad, entran como «alta probabilidad» (si superan el umbral del modelo). */
    static final int TOP_PROBABILIDAD = 10;
    private static final Map<String, Integer> PESO = Map.of(Alertas.RENOVACION_VENCIDA, 5, Alertas.VALIOSO_EN_RIESGO, 4,
            Alertas.RENOVACION_PROXIMA, 3, ALTA_PROBABILIDAD, 2, Alertas.REACTIVACION, 1);
    private static final DateTimeFormatter F = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    public record Llamada(int posicion, String clienteId, String nombre, String ciudad, String sector, String segmento,
                          String canalPreferido, String razon, String prioridad, String porQue, String oferta,
                          String porQueOferta, BigDecimal valorEnJuegoCop, Double probabilidadCompra,
                          String mensajeWhatsapp, String enlaceWhatsapp, String asuntoCorreo, String mensajeCorreo,
                          String enlaceCorreo, String guionLlamada, String telefono, String correo) {}

    public static List<Llamada> calcular(List<FichaClientes.Ficha> fichas, List<Renovaciones.Renovacion> ren,
                                         List<Alertas.Alerta> alertas, Double umbralModelo) {
        Map<String, FichaClientes.Ficha> porId = new LinkedHashMap<>();
        fichas.forEach(f -> porId.put(f.clienteId(), f));

        record Candidato(FichaClientes.Ficha c, String razon, String prioridad, String porQue, BigDecimal valor,
                         Alertas.Alerta alerta) {}
        List<Candidato> cand = new ArrayList<>();
        for (Alertas.Alerta a : alertas) {
            var c = porId.get(a.clienteId());
            if (c != null) cand.add(new Candidato(c, a.tipo(), a.prioridad(), a.detalle(), a.valorEnJuegoCop(), a));
        }
        Set<String> conAlerta = new HashSet<>(alertas.stream().map(Alertas.Alerta::clienteId).toList());
        var altos = fichas.stream().filter(c -> c.probabilidadCompra() != null && umbralModelo != null
                        && c.probabilidadCompra() >= umbralModelo && !conAlerta.contains(c.clienteId())
                        && !FichaClientes.FRIO.equals(c.segmento()))
                .sorted(Comparator.comparing(FichaClientes.Ficha::probabilidadCompra, Comparator.reverseOrder())
                        .thenComparing(FichaClientes.Ficha::clienteId))
                .limit(TOP_PROBABILIDAD).toList();
        for (var c : altos) {
            cand.add(new Candidato(c, ALTA_PROBABILIDAD, "Media",
                    String.format(Locale.ROOT, "El modelo le da %.0f%% de probabilidad de comprar en los próximos 30 días",
                            c.probabilidadCompra() * 100),
                    c.ticketPromedioCop() == null ? BigDecimal.ZERO : c.ticketPromedioCop(), null));
        }
        cand.sort(Comparator.<Candidato>comparingInt(x -> PESO.get(x.razon())).reversed()
                .thenComparing(Candidato::valor, Comparator.reverseOrder())
                .thenComparing(x -> x.c().clienteId()));
        // Un cliente una vez (su razón más fuerte) y luego por turnos entre razones
        Set<String> unaVez = new HashSet<>();
        Map<String, Deque<Candidato>> porRazon = new LinkedHashMap<>();
        for (Candidato x : cand)
            if (unaVez.add(x.c().clienteId())) porRazon.computeIfAbsent(x.razon(), k -> new ArrayDeque<>()).add(x);
        List<Candidato> turnos = new ArrayList<>();
        while (porRazon.values().stream().anyMatch(d -> !d.isEmpty()))
            for (Deque<Candidato> d : porRazon.values()) if (!d.isEmpty()) turnos.add(d.poll());

        Map<String, Set<String>> instalado = new HashMap<>();
        ren.forEach(r -> instalado.computeIfAbsent(r.clienteId(), k -> new HashSet<>()).add(r.producto()));
        Map<String, Set<String>> comprado = new HashMap<>();
        fichas.forEach(f -> comprado.put(f.clienteId(), new HashSet<>(f.productos().stream().map(FichaClientes.ProductoComprado::producto).toList())));

        List<Llamada> out = new ArrayList<>();
        for (Candidato x : turnos) {
            var c = x.c();
            String oferta, porQueOferta;
            Renovaciones.Renovacion r = x.alerta() == null ? null : ren.stream()
                    .filter(y -> y.instalacionId().equals(x.alerta().evidenciaId())).findFirst().orElse(null);
            if (r != null) {
                oferta = "Renovación de " + r.producto();
                porQueOferta = "Tiene " + r.unidades() + " unidad(es) instaladas; la cobertura " + (r.diasParaVencer() < 0 ? "venció" : "vence")
                        + " el " + r.fechaFin().format(F);
            } else if (Alertas.REACTIVACION.equals(x.razon()) && c.productoPrincipal() != null) {
                oferta = c.productoPrincipal() + " con una oferta de regreso";
                porQueOferta = "Es lo que más le ha comprado";
            } else {
                String sugerido = complemento(c.clienteId(), instalado, comprado);
                if (sugerido != null) {
                    oferta = sugerido;
                    Set<String> suyos = instalado.getOrDefault(c.clienteId(), Set.of());
                    porQueOferta = suyos.isEmpty() ? "Es lo que más compran los clientes parecidos y este cliente aún no tiene"
                            : "Lo compran muchos clientes que también tienen " + String.join(", ", new TreeSet<>(suyos));
                } else {
                    oferta = c.productoPrincipal();
                    porQueOferta = "Es lo que más le ha comprado";
                }
            }
            String msg = mensaje(c.nombre(), x.razon(), oferta, r);
            String asunto = asunto(x.razon(), oferta);
            String cuerpo = "Buen día,\n\n" + msg.substring(msg.indexOf(". ") + 2) + "\n\nQuedamos atentos.\nEquipo comercial · Green Services";
            // El paquete no trae teléfono ni correo del contacto: quedan en null y la web lo dice.
            String telefono = null, correo = null;
            out.add(new Llamada(out.size() + 1, c.clienteId(), c.nombre(), c.ciudad(), c.sector(), c.segmento(),
                    c.canalPreferido(), x.razon(), x.prioridad(), x.porQue(), oferta, porQueOferta, x.valor(),
                    c.probabilidadCompra(), msg, "https://wa.me/?text=" + url(msg), asunto, cuerpo,
                    "mailto:" + (correo == null ? "" : correo) + "?subject=" + url(asunto) + "&body=" + url(cuerpo),
                    guion(c, x.razon(), x.porQue(), oferta, porQueOferta), telefono, correo));
        }
        return out;
    }

    /** Copia de la llamada con el correo de contacto del cliente (y el enlace mailto con ese destinatario). */
    public static Llamada conCorreo(Llamada l, String correo) {
        if (correo == null || correo.isBlank()) return l;
        return new Llamada(l.posicion(), l.clienteId(), l.nombre(), l.ciudad(), l.sector(), l.segmento(), l.canalPreferido(), l.razon(),
                l.prioridad(), l.porQue(), l.oferta(), l.porQueOferta(), l.valorEnJuegoCop(), l.probabilidadCompra(), l.mensajeWhatsapp(),
                l.enlaceWhatsapp(), l.asuntoCorreo(), l.mensajeCorreo(), "mailto:" + url(correo) .replace("%40", "@") + l.enlaceCorreo().substring("mailto:".length()),
                l.guionLlamada(), l.telefono(), correo);
    }

    /** Producto que más tienen (instalado o comprado) los clientes que comparten algo con este, y que él no tiene. */
    public static String complemento(String id, Map<String, Set<String>> instalado, Map<String, Set<String>> comprado) {
        Set<String> suyos = new HashSet<>(instalado.getOrDefault(id, Set.of()));
        suyos.addAll(comprado.getOrDefault(id, Set.of()));
        Map<String, Integer> votos = new TreeMap<>();
        for (var e : comprado.entrySet()) {
            if (e.getKey().equals(id)) continue;
            Set<String> otros = new HashSet<>(e.getValue());
            otros.addAll(instalado.getOrDefault(e.getKey(), Set.of()));
            boolean parecido = suyos.isEmpty() || otros.stream().anyMatch(suyos::contains);
            if (!parecido) continue;
            for (String pr : otros) if (!suyos.contains(pr)) votos.merge(pr, 1, Integer::sum);
        }
        return votos.entrySet().stream().max(Map.Entry.<String, Integer>comparingByValue()
                .thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder()))).map(Map.Entry::getKey).orElse(null);
    }

    private static String url(String t) { return URLEncoder.encode(t, StandardCharsets.UTF_8).replace("+", "%20"); }

    static String asunto(String razon, String oferta) {
        return switch (razon) {
            case Alertas.RENOVACION_VENCIDA, Alertas.RENOVACION_PROXIMA -> oferta + " · Green Services";
            case Alertas.REACTIVACION -> "Una oferta especial para usted · Green Services";
            case Alertas.VALIOSO_EN_RIESGO -> "¿Cómo le ha ido con Green Services?";
            default -> "Propuesta: " + oferta + " · Green Services";
        };
    }

    /** Guion corto para la llamada: saludo, motivo, oferta y cierre. */
    static String guion(FichaClientes.Ficha c, String razon, String porQue, String oferta, String porQueOferta) {
        String cierre = razon.startsWith("Renovación") ? "¿Le envío hoy la cotización de la renovación?"
                : Alertas.REACTIVACION.equals(razon) ? "¿Le parece si le envío la oferta y agendamos una reunión corta?"
                : "¿Le envío una propuesta o agendamos 15 minutos esta semana?";
        return "1. Saludo: «Buenos días, le habla [su nombre] de Green Services. ¿Hablo con el encargado de " + c.nombre() + "?»\n"
                + "2. Motivo: " + porQue + ".\n"
                + "3. Pregunte: «¿Cómo le ha ido con lo que tiene hoy? ¿Hay algo que podamos mejorar?»\n"
                + "4. Ofrezca: " + oferta + " (" + porQueOferta + ").\n"
                + "5. Cierre: «" + cierre + "»\n"
                + "6. Si no contesta: deje el mensaje por WhatsApp o correo y anote volver a llamar en 2 días.";
    }

    static String mensaje(String nombre, String razon, String oferta, Renovaciones.Renovacion r) {
        String saludo = "Hola, " + nombre + ". Le saludamos de Green Services. ";
        return saludo + switch (razon) {
            case Alertas.RENOVACION_VENCIDA -> "Vimos que la cobertura de " + r.producto() + " venció el " + r.fechaFin().format(F)
                    + ". Queremos ayudarle a renovarla para que no se quede sin cobertura. ¿Le enviamos la cotización hoy?";
            case Alertas.RENOVACION_PROXIMA -> "La cobertura de " + r.producto() + " vence el " + r.fechaFin().format(F)
                    + ". Podemos dejarle lista la renovación desde ya. ¿Le enviamos la cotización?";
            case Alertas.REACTIVACION -> "Hace un tiempo no hablamos y queremos saber cómo le va. Tenemos una oferta especial en "
                    + oferta.replace(" con una oferta de regreso", "") + " para usted. ¿Tiene unos minutos esta semana?";
            case Alertas.VALIOSO_EN_RIESGO -> "Queremos saber cómo le ha ido con nuestros productos y si hay algo en lo que podamos ayudarle. "
                    + "También le podemos contar de " + oferta + ". ¿Le parece si hablamos esta semana?";
            default -> "Pensamos que " + oferta + " le puede servir. ¿Le cuento cómo funciona y le envío una propuesta?";
        };
    }
}
