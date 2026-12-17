package com.greenservices;

import com.greenservices.analitica.*;
import com.greenservices.carga.LectorPaquete;
import com.greenservices.envios.*;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.*;
import java.util.HashMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Calendario de envíos y plantilla del correo (sin base de datos ni servidor de correo). */
class EnviosTest {

    static ConfigEnvios cfg(boolean activo, List<String> dias, List<LocalDate> fechas) {
        return new ConfigEnvios(activo, ConfigEnvios.PRUEBA, "yo@ejemplo.com", dias, fechas, LocalTime.of(8, 0), 5);
    }

    @Test
    void calendario_solo_dispara_en_dias_marcados_despues_de_la_hora_y_una_vez() {
        var c = cfg(true, List.of("LUN", "MIE"), List.of(LocalDate.of(2026, 12, 24)));
        var lunes8 = LocalDateTime.of(2026, 11, 30, 8, 0);          // lunes
        assertThat(Calendario.debeEnviar(c, lunes8, false)).isTrue();
        assertThat(Calendario.debeEnviar(c, lunes8.minusMinutes(1), false)).as("antes de la hora").isFalse();
        assertThat(Calendario.debeEnviar(c, lunes8, true)).as("ya se envió hoy").isFalse();
        assertThat(Calendario.debeEnviar(c, lunes8.plusDays(1), false)).as("martes no").isFalse();
        assertThat(Calendario.debeEnviar(c, LocalDateTime.of(2026, 12, 24, 9, 0), false)).as("fecha puntual (jueves)").isTrue();
        assertThat(Calendario.debeEnviar(cfg(false, List.of("LUN"), List.of()), lunes8, false)).as("apagado").isFalse();
    }

    @Test
    void proximo_envio() {
        var c = cfg(true, List.of("VIE"), List.of());
        var miercoles = LocalDateTime.of(2026, 11, 25, 10, 0);
        assertThat(Calendario.proximo(c, miercoles, false)).contains(LocalDateTime.of(2026, 11, 27, 8, 0));
        assertThat(Calendario.proximo(cfg(false, List.of("VIE"), List.of()), miercoles, false)).isEmpty();
    }

    @Test
    void plantilla_html_con_marca_y_sin_inyeccion() throws Exception {
        var l = new LectorPaquete().leer(Path.of("src/test/resources/paquete"), "ventas.csv");
        var n = l.negocio(); var p = l.parametros();
        var fichas = FichaClientes.calcular(n, p, new HashMap<>());
        var ren = Renovaciones.calcular(n, p);
        var ll = LlamadaDelDia.calcular(fichas, ren, Alertas.generar(fichas, ren, p, null), null).get(0);
        String html = PlantillaCorreo.html(ll, "ventas@greenservices.co", "Green Services", "Correo de PRUEBA");
        assertThat(html).contains("Green Services", ll.nombre(), ll.oferta(), "Correo de PRUEBA", "mailto:ventas@greenservices.co");
        assertThat(html).doesNotContain("%s");
        var malo = LlamadaDelDia.conCorreo(ll, "x@y.co");
        assertThat(malo.correo()).isEqualTo("x@y.co");
        assertThat(malo.enlaceCorreo()).startsWith("mailto:x@y.co?subject=");
    }

    @Test
    void sin_host_smtp_no_hay_correo_de_salida_aunque_exista_el_bean() throws Exception {
        var bf = new org.springframework.beans.factory.support.StaticListableBeanFactory(
                java.util.Map.of("mail", new org.springframework.mail.javamail.JavaMailSenderImpl()));
        var proveedor = bf.getBeanProvider(org.springframework.mail.javamail.JavaMailSender.class);
        var sinHost = new EnvioService(proveedor, null, null, "ventas@x.co", "Green Services", "", "", "America/Bogota");
        var conHost = new EnvioService(proveedor, null, null, "ventas@x.co", "Green Services", "", "smtp.x.co", "America/Bogota");
        assertThat(sinHost.smtpConfigurado()).isFalse();
        assertThat(conHost.smtpConfigurado()).isTrue();
    }

    @Test
    void el_chequeo_de_salud_del_correo_esta_apagado() throws Exception {
        var yml = java.nio.file.Files.readString(Path.of("src/main/resources/application.yml"));
        assertThat(yml).containsPattern("health:\\s+mail:\\s+#[^\\n]*\\n\\s+enabled: false");
    }

    static List<LlamadaDelDia.Llamada> lista() throws Exception {
        var l = new LectorPaquete().leer(Path.of("src/test/resources/paquete"), "ventas.csv");
        var n = l.negocio(); var p = l.parametros();
        var fichas = FichaClientes.calcular(n, p, new HashMap<>());
        var ren = Renovaciones.calcular(n, p);
        return LlamadaDelDia.calcular(fichas, ren, Alertas.generar(fichas, ren, p, null), null);
    }

    @Test
    void bandeja_rota_clientes_y_respeta_pausas_y_saltos() throws Exception {
        var cand = lista();
        assertThat(cand.size()).isGreaterThanOrEqualTo(8);
        var c = new ConfigEnvios(true, ConfigEnvios.PRUEBA, "yo@ejemplo.com", List.of("LUN", "MIE"), List.of(), LocalTime.of(8, 0), 3, 7);
        var lunes = LocalDateTime.of(2026, 11, 30, 6, 0);
        var fechas = Bandeja.proximasFechas(c, lunes, false, 4, 60);
        assertThat(fechas).containsExactly(LocalDateTime.of(2026, 11, 30, 8, 0), LocalDateTime.of(2026, 12, 2, 8, 0),
                LocalDateTime.of(2026, 12, 7, 8, 0), LocalDateTime.of(2026, 12, 9, 8, 0));

        var cola = Bandeja.proyectar(c, fechas, cand, Bandeja.Reglas.vacias());
        var lun = cola.stream().filter(x -> x.envio() == 1).map(Bandeja.Programado::clienteId).toList();
        var mie = cola.stream().filter(x -> x.envio() == 2).map(Bandeja.Programado::clienteId).toList();
        var lun2 = cola.stream().filter(x -> x.envio() == 3).map(Bandeja.Programado::clienteId).toList();
        assertThat(lun).hasSize(3);
        assertThat(mie).as("no repite en 7 días").doesNotContainAnyElementsOf(lun);
        assertThat(lun2).as("a los 7 días vuelven").isEqualTo(lun);
        assertThat(cola).allMatch(x -> "yo@ejemplo.com".equals(x.destinatario()));

        String primero = lun.get(0);
        var r = new Bandeja.Reglas(java.util.Map.of(), java.util.Set.of(lun.get(1)), java.util.Set.of(primero + "|2026-11-30"));
        var lunConReglas = Bandeja.elegir(c, LocalDate.of(2026, 11, 30), cand, java.util.Map.of(), r).stream().map(LlamadaDelDia.Llamada::clienteId).toList();
        assertThat(lunConReglas).hasSize(3).doesNotContain(primero, lun.get(1));
        assertThat(Bandeja.elegir(c, LocalDate.of(2026, 12, 2), cand, java.util.Map.of(), r).stream().map(LlamadaDelDia.Llamada::clienteId).toList())
                .as("el salto es solo ese día").contains(primero);

        var sinLimite = new ConfigEnvios(true, ConfigEnvios.PRUEBA, "yo@ejemplo.com", List.of("LUN", "MIE"), List.of(), LocalTime.of(8, 0), 3, 0);
        var cola0 = Bandeja.proyectar(sinLimite, fechas, cand, Bandeja.Reglas.vacias());
        assertThat(cola0.stream().filter(x -> x.envio() == 2).map(Bandeja.Programado::clienteId).toList()).as("0 = como antes").isEqualTo(lun);
    }

    @Test
    void en_modo_real_solo_entran_clientes_con_correo() throws Exception {
        var cand = new java.util.ArrayList<>(lista());
        cand.set(1, LlamadaDelDia.conCorreo(cand.get(1), "cliente@ejemplo.com"));
        var c = new ConfigEnvios(true, ConfigEnvios.REAL, null, List.of("LUN"), List.of(), LocalTime.of(8, 0), 5, 7);
        var hoy = Bandeja.elegir(c, LocalDate.of(2026, 11, 30), cand, java.util.Map.of(), Bandeja.Reglas.vacias());
        assertThat(hoy).extracting(LlamadaDelDia.Llamada::clienteId).containsExactly(cand.get(1).clienteId());
        var cola = Bandeja.proyectar(c, List.of(LocalDateTime.of(2026, 11, 30, 8, 0)), cand, Bandeja.Reglas.vacias());
        assertThat(cola).singleElement().extracting(Bandeja.Programado::destinatario).isEqualTo("cliente@ejemplo.com");
    }
}
