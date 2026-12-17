package com.greenservices;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.greenservices.analitica.Datos;
import com.greenservices.analitica.VentasPorLinea;
import com.greenservices.carga.LectorPaquete;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** Ventas por línea de negocio sobre el paquete oficial. Deja el JSON de la demo en target/. */
class VentasPorLineaTest {

    @Test
    void cuadra_con_el_total_oficial_y_respeta_la_trm() throws Exception {
        var lectura = new LectorPaquete().leer(Path.of("src/test/resources/paquete"), "ventas.csv");
        Datos.Negocio n = lectura.negocio();
        var inf = VentasPorLinea.calcular(n, lectura.parametros(), null);

        assertThat(inf.ventas()).hasSize(1371);                       // solo confirmadas
        assertThat(inf.lineas()).extracting(VentasPorLinea.Linea::linea).containsExactlyElementsOf(VentasPorLinea.LINEAS);
        assertThat(inf.ventas()).noneMatch(f -> f.linea().equals(VentasPorLinea.SIN_LINEA));
        BigDecimal total = inf.lineas().stream().map(VentasPorLinea.Linea::totalCop).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(total).isCloseTo(new BigDecimal("5647449456.37"), org.assertj.core.data.Offset.offset(new BigDecimal("1.00")));

        var trm = new java.util.HashMap<java.time.LocalDate, BigDecimal>();
        lectura.trm().forEach(t -> trm.put(t.dato().fecha(), t.dato().copPorUsd()));
        for (var f : inf.ventas()) {
            if (f.moneda().equals("USD")) {
                assertThat(f.trm()).isEqualByComparingTo(trm.get(f.fecha()));     // TRM del mismo día
                assertThat(f.montoUsd().multiply(f.trm())).isCloseTo(f.montoCop(), org.assertj.core.data.Offset.offset(new BigDecimal("1.00")));
            } else {
                assertThat(f.trm()).isNull();
                assertThat(f.montoUsd()).isNull();
            }
        }

        var pr = inf.pronostico();
        assertThat(pr.series()).hasSize(6);                              // 5 líneas + total
        for (var sr : pr.series()) {
            assertThat(sr.puntos().stream().filter(x -> x.pronostico() != null)).hasSize(12);
            assertThat(sr.puntos().stream().filter(x -> x.pronostico() != null))
                    .allMatch(x -> x.minimo().compareTo(x.pronostico()) <= 0 && x.pronostico().compareTo(x.maximo()) <= 0 && x.minimo().signum() >= 0);
            System.out.printf("%-22s %-20s prox12=%,.0f ult12=%,.0f errorPrueba=%.2f%n", sr.linea(), sr.metodo(), sr.proximos12m(), sr.ultimos12m(), sr.errorPrueba());
        }

        var om = new ObjectMapper().registerModule(new JavaTimeModule()).disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        Files.createDirectories(Path.of("target"));
        om.writeValue(Path.of("target/ventas-lineas.json").toFile(), inf);
    }
}
