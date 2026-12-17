package com.greenservices.envios;

import com.greenservices.analitica.LlamadaDelDia;

/**
 * Correo HTML con la marca Green Services. Tablas y estilos en línea para que se vea bien
 * en Gmail, Outlook y el celular (los clientes de correo ignoran las hojas de estilo).
 */
public final class PlantillaCorreo {
    private PlantillaCorreo() {}

    public static String html(LlamadaDelDia.Llamada l, String correoRespuesta, String nombreEmpresa, String avisoPrueba) {
        String cuerpo = l.mensajeCorreo();
        // El texto del mensaje ya trae saludo y despedida; aquí se separan para darles formato.
        String[] partes = cuerpo.split("\n\n");
        String medio = partes.length > 1 ? partes[1] : cuerpo;
        String aviso = avisoPrueba == null ? "" : """
                <tr><td style="background:#FFF7E0;color:#7A5A00;font:600 13px Arial,sans-serif;padding:12px 32px;border-bottom:1px solid #F0DFA6">%s</td></tr>
                """.formatted(esc(avisoPrueba));
        return """
                <!doctype html><html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
                <title>%s</title></head>
                <body style="margin:0;padding:0;background:#EEF2F0">
                <div style="display:none;max-height:0;overflow:hidden">%s</div>
                <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="background:#EEF2F0;padding:28px 12px">
                <tr><td align="center">
                <table role="presentation" width="600" cellpadding="0" cellspacing="0" style="width:100%%;max-width:600px;background:#FFFFFF;border-radius:16px;overflow:hidden;box-shadow:0 8px 30px rgba(10,46,37,.08)">
                  %s
                  <tr><td style="background:#0A2E25;background-image:linear-gradient(135deg,#0F7B5F,#0A2E25);padding:28px 32px">
                    <table role="presentation" cellpadding="0" cellspacing="0"><tr>
                      <td style="width:42px;height:42px;background:#23A47F;border-radius:12px;text-align:center;font:800 18px Arial,sans-serif;color:#fff">GS</td>
                      <td style="padding-left:14px;font:800 20px Arial,sans-serif;color:#FFFFFF;letter-spacing:-.3px">Green Services<br>
                        <span style="font:500 12px Arial,sans-serif;color:#A7D8C6;letter-spacing:.5px">Soluciones para el ciclo de vida de la información</span></td>
                    </tr></table>
                  </td></tr>
                  <tr><td style="padding:32px 32px 8px;font:400 15px/1.65 Arial,sans-serif;color:#1F2A33">
                    <p style="margin:0 0 6px;font:800 22px/1.3 Arial,sans-serif;color:#0A2E25">%s</p>
                    <p style="margin:0 0 18px;color:#5B6675;font-size:14px">%s</p>
                    <p style="margin:0 0 22px">%s</p>
                  </td></tr>
                  <tr><td style="padding:0 32px">
                    <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="background:#F3FAF7;border:1px solid #D5ECE2;border-radius:12px">
                      <tr><td style="padding:18px 20px;font:400 14px/1.5 Arial,sans-serif;color:#1F2A33">
                        <div style="font:700 11px Arial,sans-serif;letter-spacing:1.2px;text-transform:uppercase;color:#0F7B5F;margin-bottom:6px">Lo que le proponemos</div>
                        <div style="font:800 17px Arial,sans-serif;color:#0A2E25;margin-bottom:4px">%s</div>
                        <div style="color:#5B6675;font-size:13px">%s</div>
                      </td></tr>
                    </table>
                  </td></tr>
                  <tr><td style="padding:26px 32px 8px" align="left">
                    <a href="mailto:%s?subject=%s" style="display:inline-block;background:#0F7B5F;color:#FFFFFF;text-decoration:none;font:700 14px Arial,sans-serif;padding:13px 24px;border-radius:10px">Responder y agendar</a>
                  </td></tr>
                  <tr><td style="padding:22px 32px 30px;font:400 14px/1.6 Arial,sans-serif;color:#1F2A33">
                    Quedamos atentos.<br><b>Equipo comercial · %s</b>
                  </td></tr>
                  <tr><td style="background:#F6F8F7;border-top:1px solid #E6ECE9;padding:18px 32px;font:400 11.5px/1.6 Arial,sans-serif;color:#8A94A3">
                    Recibe este mensaje porque es cliente de Green Services and Solutions SAS. Si no desea recibir más correos, responda con la palabra «retirar».
                  </td></tr>
                </table>
                </td></tr></table>
                </body></html>
                """.formatted(esc(l.asuntoCorreo()), esc(medio), aviso,
                esc(l.asuntoCorreo()), "Buen día, equipo de " + esc(l.nombre()) + ".", esc(medio),
                esc(l.oferta()), esc(l.porQueOferta()),
                esc(correoRespuesta == null ? "" : correoRespuesta), esc(enc("Re: " + l.asuntoCorreo())),
                esc(nombreEmpresa == null || nombreEmpresa.isBlank() ? "Green Services" : nombreEmpresa));
    }

    /** Texto plano alterno, para quien no ve HTML. */
    public static String texto(LlamadaDelDia.Llamada l, String avisoPrueba) {
        return (avisoPrueba == null ? "" : avisoPrueba + "\n\n") + l.mensajeCorreo();
    }

    private static String enc(String t) { return java.net.URLEncoder.encode(t, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20"); }

    static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
