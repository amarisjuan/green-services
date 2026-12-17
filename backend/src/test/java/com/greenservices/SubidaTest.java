package com.greenservices;

import com.greenservices.analitica.AnaliticaService;
import com.greenservices.carga.ConflictoException;
import com.greenservices.carga.ErrorDeDatos;
import com.greenservices.carga.SubidaService;
import com.greenservices.repositorio.CargaRepositorio;
import com.greenservices.repositorio.NegocioRepositorio;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Subida de archivos desde el tablero: valida con las reglas de siempre y solo guarda si todo está bien. */
class SubidaTest {

    static final Path DATOS = Path.of("src/test/resources/paquete/01_Datos");

    @TempDir Path tmp;

    private SubidaService servicio(CargaRepositorio carga, String clave) {
        var negocio = mock(NegocioRepositorio.class);
        when(negocio.hayDatos()).thenReturn(true);
        return new SubidaService(negocio, carga, mock(AnaliticaService.class), "src/test/resources/paquete",
                tmp.resolve("vigente").toString(), clave);
    }

    private static MockMultipartFile csv(String nombreSubido, Path origen) throws Exception {
        return new MockMultipartFile("archivos", nombreSubido, "text/csv", Files.readAllBytes(origen));
    }

    @Test
    void archivo_limpio_pasa_la_revision_y_se_carga() throws Exception {
        var carga = mock(CargaRepositorio.class);
        var s = servicio(carga, "");
        var r = s.revisar(List.of(csv("ventas.csv", DATOS.resolve("ventas.csv"))));
        assertThat(r.puedeCargar()).isTrue();
        assertThat(r.rechazos()).isZero();
        assertThat(r.filasValidas()).containsEntry("ventas", 1407).containsEntry("clientes", 120);
        assertThat(r.tomadosDelPaquete()).containsExactly("clientes.csv", "productos.csv", "trm_prueba.csv", "base_instalada.csv");
        assertThat(r.subidos().get(0).primeras()).hasSize(5);
        verifyNoInteractions(carga);   // revisar no escribe

        var res = s.cargar(List.of(csv("VENTAS.CSV", DATOS.resolve("ventas.csv"))), null);
        verify(carga).guardar(anyString(), contains("ventas.csv"), any(), eq(true));
        assertThat(res.filasCargadas()).containsEntry("ventas", 1407);
        assertThat(tmp.resolve("vigente/01_Datos/ventas.csv")).exists();   // base para la próxima subida
    }

    @Test
    void archivo_con_errores_muestra_los_rechazos_y_no_guarda() throws Exception {
        var carga = mock(CargaRepositorio.class);
        var s = servicio(carga, "");
        var malo = csv("ventas.csv", DATOS.resolve("ventas_con_incidencias_OPCIONAL.csv"));
        var r = s.revisar(List.of(malo));
        assertThat(r.puedeCargar()).isFalse();
        assertThat(r.rechazos()).isPositive();
        assertThat(r.detalleRechazos()).allSatisfy(x -> assertThat(x.motivo()).isNotBlank());
        assertThatThrownBy(() -> s.cargar(List.of(malo), null)).isInstanceOf(ConflictoException.class);
        verify(carga, never()).guardar(any(), any(), any(), anyBoolean());
    }

    @Test
    void nombre_desconocido_y_clave_incorrecta_se_rechazan() throws Exception {
        var carga = mock(CargaRepositorio.class);
        var s = servicio(carga, "secreta");
        assertThatThrownBy(() -> s.revisar(List.of(csv("mis_ventas.xlsx", DATOS.resolve("ventas.csv")))))
                .isInstanceOf(ErrorDeDatos.class).hasMessageContaining("ventas.csv");
        assertThatThrownBy(() -> s.cargar(List.of(csv("ventas.csv", DATOS.resolve("ventas.csv"))), "otra"))
                .isInstanceOf(ConflictoException.class);
        assertThat(s.info().pideClave()).isTrue();
        verify(carga, never()).guardar(any(), any(), any(), anyBoolean());
    }
}
