package com.greenservices;

import com.greenservices.analitica.Datos;
import com.greenservices.analitica.ReglasNegocio;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.*;

/** Casos controlados de 05_Validacion/Casos_controlados.json. */
class ReglasNegocioTest {

    private final Datos.Parametros p = new Datos.Parametros(LocalDate.parse("2026-10-31"), 8, 90, 45, 30);

    @Test
    void cop_con_descuento() {
        BigDecimal i = ReglasNegocio.importeOrigen(2, new BigDecimal("100000"), new BigDecimal("10"));
        assertThat(ReglasNegocio.aPesos(i, "COP", null)).isEqualByComparingTo("180000");
    }

    @Test
    void usd_se_convierte_con_trm_del_dia() {
        BigDecimal i = ReglasNegocio.importeOrigen(3, new BigDecimal("100"), BigDecimal.ZERO);
        assertThat(ReglasNegocio.aPesos(i, "USD", new BigDecimal("4000"))).isEqualByComparingTo("1200000");
    }

    @Test
    void usd_sin_trm_no_asume_tasa() {
        assertThatThrownBy(() -> ReglasNegocio.aPesos(BigDecimal.TEN, "USD", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ReglasNegocio.aPesos(BigDecimal.TEN, "EUR", null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void frio_en_frontera_de_90_dias() {
        long d = ReglasNegocio.dias(LocalDate.parse("2026-08-02"), p.fechaCorte());
        assertThat(d).isEqualTo(90);
        assertThat(ReglasNegocio.esFrio(d, p)).isTrue();
        assertThat(ReglasNegocio.esFrio(89L, p)).isFalse();
        assertThat(ReglasNegocio.esFrio(null, p)).as("sin compras no es frío").isFalse();
    }

    @Test
    void renovacion_en_frontera_de_45_dias() {
        assertThat(ReglasNegocio.esRenovacionProxima(LocalDate.parse("2026-12-15"), p)).isTrue();
        assertThat(ReglasNegocio.esRenovacionProxima(LocalDate.parse("2026-12-16"), p)).isFalse();
        assertThat(ReglasNegocio.esRenovacionProxima(p.fechaCorte(), p)).isTrue();
        assertThat(ReglasNegocio.esCoberturaVencida(LocalDate.parse("2026-10-30"), p)).isTrue();
    }

    @Test
    void prioridad_regla() {
        assertThat(ReglasNegocio.prioridadRegla(true, 1, 1)).isEqualTo("Revisar cliente frío");
        assertThat(ReglasNegocio.prioridadRegla(false, 0, 1)).isEqualTo("Revisar cobertura");
        assertThat(ReglasNegocio.prioridadRegla(false, 0, 0)).isEqualTo("Seguimiento habitual");
    }
}
