package com.juanlu.leapbat;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Lector de batería por OBD-II WiFi (ELM327 WiFi). Abre un socket TCP al adaptador
 * (normalmente 192.168.0.10:35000) y habla el mismo ELM327 que el Bluetooth.
 * Reutiliza toda la lógica de Obd (protocolos, cabeceras, modo 22, parámetros).
 */
public final class ObdWifi implements LectorBat {

    /** Direcciones IP:puerto típicas de adaptadores OBD WiFi. */
    public static final String[] TIPICAS = {
        "192.168.0.10:35000",  // el más común (WiFi_OBDII, VGate VLINK, genéricos)
        "192.168.1.10:35000",  // clones habituales
        "192.168.0.11:35000",  // Kiwi y algunos clones
        "192.168.0.10:30000",
        "192.168.0.10:23",     // puerto telnet (algunos adaptadores)
        "192.168.1.5:35000",
        "192.168.4.1:35000",   // adaptadores basados en ESP8266/ESP32
        "192.168.0.123:35000",
        "10.0.0.10:35000",
        "10.0.0.1:35000",
        "192.168.0.10:2000",
        "192.168.1.10:23"
    };

    private Socket sock;
    private InputStream in;
    private OutputStream out;
    private String cabecera = "722";
    public boolean sesionBms = false;  // este modelo exige abrir sesion (1003) antes del modo 22 (p.ej. B03X)
    private boolean detectado = false;

    /** Prueba las IP:puerto típicas y devuelve la primera que acepta conexión TCP, o null. */
    public static String buscar(Obd.Paso log) {
        if (log != null) log.linea("Buscando adaptador OBD WiFi\u2026 (conecta antes el WiFi del coche a la red del OBD)");
        for (String c : TIPICAS) {
            if (alcanza(c, 1200)) { if (log != null) log.linea("OBD WiFi localizado en " + c); return c; }
        }
        if (log != null) log.linea("No se encontró ningún OBD WiFi en las direcciones típicas.");
        return null;
    }

    public static boolean alcanza(String destino, int ms) {
        Socket s = null;
        try {
            String[] pp = destino.split(":");
            int port = pp.length > 1 ? Integer.parseInt(pp[1].trim()) : 35000;
            s = new Socket();
            s.connect(new InetSocketAddress(pp[0].trim(), port), ms);
            return true;
        } catch (Exception e) { return false; }
        finally { if (s != null) try { s.close(); } catch (Exception e) {} }
    }

    /** 'destino' = "ip:puerto" (p. ej. 192.168.0.10:35000). */
    @Override public void conectar(String destino, Obd.Paso log) throws Exception {
        String[] pp = (destino == null ? "" : destino).split(":");
        String ip = pp.length > 0 ? pp[0].trim() : "192.168.0.10";
        int port = pp.length > 1 ? Integer.parseInt(pp[1].trim()) : 35000;
        if (log != null) log.linea("Conectando por WiFi a " + ip + ":" + port + "\u2026");
        sock = new Socket();
        sock.connect(new InetSocketAddress(ip, port), 5000);
        sock.setSoTimeout(100);
        in = sock.getInputStream(); out = sock.getOutputStream();
        // Mismo inicio ELM327 que el perfil B05 por Bluetooth.
        if (log != null) log.linea("ATZ -> " + manda("ATZ", 3000));
        for (String cmd : new String[]{"ATE0","ATL0","ATS0","ATH1","ATSP6","ATST19","ATAT0","ATSH722"}) {
            String r = manda(cmd, 2500);
            if (log != null) log.linea(cmd + " -> " + r);
        }
        if (log != null) log.linea("0100 (prueba OBD) -> " + manda("0100", 3500));
    }

    @Override public void autodetecta(Obd.Paso log) {
        if (detectado) return;
        detectado = true;
        try {
            Obd.Lector lec = new Obd.Lector() { public String cmd(String c, int ms) throws Exception { return manda(c, ms); } };
            String sp = Obd.autoProtocolo(lec, log);
            manda("ATSP" + sp, 600);
            String h = Obd.autoCabecera(lec, log);
            manda("ATSH" + (h != null ? (cabecera = h) : "722"), 1000);
            sesionBms = (h != null) && Obd.sesionDetectada;
        } catch (Exception e) {}
    }

    @Override public void abreSesion(Obd.Paso log) {
        if (!sesionBms) return;
        try {
            manda("ATSH" + cabecera, 400);
            String r = manda("1003", 1200);
            manda("3E00", 500);
            if (log != null) log.linea("Sesion extendida (1003) -> " + r);
        } catch (Exception e) {}
    }

    @Override public double lee(Obd.P p, Obd.Paso log) {
        try {
            if (sesionBms) { try { manda("3E00", 300); } catch (Exception e) {} }  // tester present: mantiene viva la sesion entre DIDs
            String r = manda(p.did, 2500);
            if (log != null) log.linea(p.did + " -> " + r);
            Double raw = Obd.parseTodo(r, "62" + p.did.substring(2), p.signo);
            return raw == null ? Double.NaN : raw * p.mul / p.div;
        } catch (Exception e) { return Double.NaN; }
    }

    @Override public double[] leeLegislado(Obd.Paso log) {
        double soh = Double.NaN, tamb = Double.NaN, soc = Double.NaN, v12 = Double.NaN;
        try {
            manda("ATSH7DF", 1500);
            String r1 = manda("015B", 2500); if (log != null) log.linea("015B SOH -> " + r1);
            Integer a = Obd.byteTras(r1, "415B"); if (a != null) { soh = Obd.sohDe015B(a); soc = Obd.socEstandar015B(a); }
            String r2 = manda("0146", 2500); if (log != null) log.linea("0146 temp -> " + r2);
            Integer t = Obd.byteTras(r2, "4146"); if (t != null) tamb = t - 40;
            String r3 = manda("0142", 2500); if (log != null) log.linea("0142 12V -> " + r3);
            Integer mv = Obd.byteTras2(r3, "4142"); if (mv != null) v12 = mv / 1000.0;
            manda("ATSH" + cabecera, 1500);
        } catch (Exception e) {}
        return new double[]{soh, tamb, soc, v12};
    }

    @Override public void escaneaCeldas(Obd.Paso log) {
        detectado = false; autodetecta(log);
        Obd.barrido(new Obd.Lector() { public String cmd(String c, int ms) throws Exception { return manda(c, ms); } }, log);
    }

    @Override public void testerPresent() { try { manda("3E00", 1500); } catch (Exception e) {} }

    @Override public String comando(String cmd, int ms) throws Exception { return manda(cmd, ms); }

    @Override public String leeVin(Obd.Paso log) {
        try {
            // El VIN (0902) son 3 tramas con control de flujo. La lectura normal deja ATAT0+ATST19 (rapido y seco),
            // que corta el multi-frame. Subimos los tiempos y ponemos broadcast; luego restauramos el estado normal.
            manda("ATSH7DF", 400); manda("ATCAF1", 400); manda("ATAT1", 400); manda("ATSTFF", 400);
            String r = manda("0902", 3000);
            if (log != null) log.linea("0902 VIN -> " + r);
            manda("ATAT0", 300); manda("ATST19", 300);
            try { manda("ATSH" + cabecera, 400); } catch (Exception e) {}
            return Obd.parseVin(r);
        } catch (Exception e) { return null; }
    }

    private String manda(String cmd, int msTimeout) throws Exception {
        out.write((cmd + "\r").getBytes()); out.flush();
        StringBuilder s = new StringBuilder();
        long fin = System.currentTimeMillis() + msTimeout;
        byte[] buf = new byte[256];
        while (System.currentTimeMillis() < fin) {
            try {
                int n = in.read(buf);
                if (n > 0) { s.append(new String(buf, 0, n)); if (s.indexOf(">") >= 0) break; }
                else if (n < 0) break;
            } catch (java.net.SocketTimeoutException te) {
                if (s.length() > 0 && s.indexOf(">") >= 0) break;
            }
        }
        return s.toString().replace(">", "").trim();
    }

    @Override public void cerrar() {
        try { if (sock != null) sock.close(); } catch (Exception e) {}
        sock = null; in = null; out = null;
    }
}
