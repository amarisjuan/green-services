package com.greenservices.asesor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Informe del lunes automático: cada lunes a las 7:00 (zona de GREEN_ZONA_HORARIA) envía el informe semanal
 * al correo de GREEN_INFORME_LUNES_PARA. Apagado mientras esa variable esté vacía o no haya SMTP.
 */
@Component
public class InformeLunes {

    private static final Logger log = LoggerFactory.getLogger(InformeLunes.class);

    private final Asesor asesor;
    private final String para;

    public InformeLunes(Asesor asesor, @Value("${green.asesor.informe-lunes-para:}") String para) {
        this.asesor = asesor;
        this.para = para == null ? "" : para.trim();
    }

    @Scheduled(cron = "${green.asesor.informe-lunes-cron:0 0 7 * * MON}", zone = "${green.correo.zona:America/Bogota}")
    public void enviar() {
        if (para.isEmpty()) return;
        try {
            log.info("Informe del lunes: {}", asesor.enviarInforme(para));
        } catch (Exception e) {
            log.warn("No se pudo enviar el informe del lunes: {}", e.getMessage());
        }
    }
}
