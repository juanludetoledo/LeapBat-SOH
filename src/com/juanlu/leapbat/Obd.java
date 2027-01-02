package com.juanlu.leapbat;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;

/**
 * Lector de la batería por un adaptador OBD-II Bluetooth (ELM327).
 * Habla con la ECU de la BMS (cabecera 722) con servicio UDS 0x22 (ReadDataByIdentifier).
 * Perfil B05 confirmado. SOLO LECTURA (servicio 0x22). En el C10 el modo 22 est\u00e1 bloqueado -> se usa leeLegislado.
 */
public final class Obd implements LectorBat {

    public static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    /** Se lanza cuando el adaptador Classic no está emparejado y hay que meter el PIN en Ajustes. */
    public static final class NecesitaEmparejar extends Exception {
        public NecesitaEmparejar(String m) { super(m); }
    }

    public interface Encontrado { void dispositivo(String nombre, String mac); }

    /** Descubre adaptadores Bluetooth Classic cercanos (aunque no estén emparejados). */
    public static void descubrir(android.content.Context ctx, int ms, final Encontrado cb) {
        final BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null || !a.isEnabled()) return;
        final java.util.HashSet<String> vistos = new java.util.HashSet<String>();
        // PRIMERO los ya EMPAREJADOS: un adaptador OBD emparejado no suele estar en modo "visible" (solo conectable),
        // así que el inquiry no lo ve. Los reportamos directamente (es como conecta ABRP: al emparejado, por su MAC).
        try {
            for (BluetoothDevice d : a.getBondedDevices()) {
                if (d == null || d.getAddress() == null) continue;
                vistos.add(d.getAddress());
                String n = d.getName();
                cb.dispositivo(n == null ? d.getAddress() : n, d.getAddress());
            }
        } catch (Exception e) {}
        final java.util.concurrent.CountDownLatch fin = new java.util.concurrent.CountDownLatch(1);
        final android.content.BroadcastReceiver rx = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context c, android.content.Intent i) {
                String acc = i.getAction();
                if (BluetoothDevice.ACTION_FOUND.equals(acc)) {
                    BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                    if (d == null || d.getAddress() == null || vistos.contains(d.getAddress())) return;
                    vistos.add(d.getAddress());
                    String n = d.getName();
                    cb.dispositivo(n == null ? d.getAddress() : n, d.getAddress());
                } else if (BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(acc)) {
                    fin.countDown();
                }
            }
        };
        android.content.IntentFilter f = new android.content.IntentFilter();
        f.addAction(BluetoothDevice.ACTION_FOUND);
        f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        try {
            ctx.registerReceiver(rx, f);
            try { a.cancelDiscovery(); } catch (Exception e) {}
            a.startDiscovery();
            fin.await(ms, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (Exception e) { /* sin permiso o sin BT */ }
        finally {
            try { a.cancelDiscovery(); } catch (Exception e) {}
            try { ctx.unregisterReceiver(rx); } catch (Exception e) {}
        }
    }

    /** Un parámetro de la BMS: clave, DID (hex), nº de bytes, byte inicial, con signo, escala, unidad. */
    public static final class P {
        public final String clave, did, unidad; public final int len, ini; public final boolean signo;
        public final double mul, div;
        P(String c, String d, int l, int i, boolean s, double m, double v, String u) {
            clave = c; did = d; len = l; ini = i; signo = s; mul = m; div = v; unidad = u;
        }
    }

    // Perfil B05 confirmado (cabecera 722, servicio UDS 0x22). Orden = orden de lectura.
    // Valor = (todos los bytes tras 62+DID) * mul / div. Verificado contra lectura real del B05.
    public static final P[] PARAMS = {
        new P("socUser", "2201F1", 2, 0, false, 1, 10,   "%"),   // SoC
        new P("soh",     "2201F2", 2, 0, false, 1, 10,   "%"),   // Salud (SoH)
        new P("vpack",   "2201FE", 3, 0, false, 1, 1000, "V"),   // tensi\u00f3n de pack (mV\u00d71000)
        new P("cvMin",   "2201A1", 2, 0, false, 1, 1000, "V"),   // celda m\u00edn (mV)
        new P("cvMax",   "2201A2", 2, 0, false, 1, 1000, "V"),   // celda m\u00e1x (mV)
        new P("tMin",    "2201A5", 1, 0, false, 1, 1,    "\u00b0C"), // temp m\u00edn
        new P("tMax",    "2201A6", 1, 0, false, 1, 1,    "\u00b0C"), // temp m\u00e1x
        new P("socMin",  "2201EE", 2, 0, false, 1, 10,   "%"),   // SoC celda m\u00edn
        new P("socMax",  "2201EF", 2, 0, false, 1, 10,   "%"),   // SoC celda m\u00e1x
        new P("current", "2201B2", 0, 0, true,  1, 1000, "A")    // corriente (con signo, mA\u00f71000): + carga / \u2212 descarga
    };

    private BluetoothSocket sock;
    private String cabecera = "722";   // cabecera del BMS; se autodetecta por modelo
    public boolean sesionBms = false;  // este modelo exige abrir sesion (1003) antes del modo 22 (p.ej. B03X)
    private boolean detectado = false;
    private InputStream in;
    private OutputStream out;

    public interface Paso { void linea(String s); }

    /** Lista de dispositivos Bluetooth emparejados, como JSON [{"n":nombre,"m":mac}]. */
    public static String emparejados() {
        StringBuilder s = new StringBuilder("[");
        try {
            BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
            if (a == null) return "[]";
            boolean primero = true;
            for (BluetoothDevice d : a.getBondedDevices()) {
                if (!primero) s.append(',');
                primero = false;
                String n = d.getName(); if (n == null) n = d.getAddress();
                s.append("{\"n\":\"").append(n.replace("\\","\\\\").replace("\"","\\\""))
                 .append("\",\"m\":\"").append(d.getAddress()).append("\"}");
            }
        } catch (Exception e) { /* sin permiso o sin BT */ }
        return s.append("]").toString();
    }

    /** Abre la conexión con el adaptador (por MAC) e inicializa el ELM327. */
    public void conectar(String mac, Paso log) throws Exception {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null) throw new Exception("Este equipo no tiene Bluetooth");
        if (!a.isEnabled()) throw new Exception("El Bluetooth est\u00e1 apagado");
        try { a.cancelDiscovery(); } catch (Exception e) {}
        BluetoothDevice d = a.getRemoteDevice(mac);
        // Bluetooth Classic: hay que emparejar primero. Android enseña el diálogo del PIN (normalmente 1234 o 0000).
        if (d.getBondState() != BluetoothDevice.BOND_BONDED) {
            if (log != null) {
                log.linea("Adaptador Bluetooth Classic sin emparejar.");
                log.linea("Android te pedirá el PIN: escribe 1234 (o 0000) y acepta.");
            }
            try { d.createBond(); } catch (Exception e) {}
            long fin = System.currentTimeMillis() + 35000;
            while (d.getBondState() != BluetoothDevice.BOND_BONDED && System.currentTimeMillis() < fin) {
                try { Thread.sleep(500); } catch (InterruptedException ie) {}
            }
            if (d.getBondState() != BluetoothDevice.BOND_BONDED)
                throw new NecesitaEmparejar("Empareja el adaptador en Ajustes > Bluetooth (PIN 1234 o 0000) y vuelve a conectar.");
            if (log != null) log.linea("Emparejado. Conectando\u2026");
            try { Thread.sleep(600); } catch (InterruptedException ie) {}
        }
        try {
            sock = d.createRfcommSocketToServiceRecord(SPP);
            sock.connect();
        } catch (Exception e1) {
            // Algunos clones necesitan el canal 1 por reflexi\u00f3n.
            try {
                sock = (BluetoothSocket) d.getClass().getMethod("createRfcommSocket", int.class).invoke(d, 1);
                sock.connect();
            } catch (Exception e2) { throw new Exception("No se pudo conectar al adaptador: " + e1.getMessage()); }
        }
        in = sock.getInputStream(); out = sock.getOutputStream();
        // Inicializaci\u00f3n ELM327: eco off, sin saltos, sin espacios, sin cabeceras, ISO 15765 (CAN 11bit/500k).
        // Inicio ELM del perfil B05 (confirmado): eco/espacios/saltos off, cabeceras ON, CAN 11bit/500k, cabecera 722.
        if (log != null) log.linea("ATZ -> " + manda("ATZ", 3000));
        for (String cmd : new String[]{"ATE0","ATL0","ATS0","ATH1","ATSP6","ATST19","ATAT0","ATSH722"}) {
            String r = manda(cmd, 2500);
            if (log != null) log.linea(cmd + " -> " + r);
        }
        if (log != null) log.linea("0100 (prueba OBD) -> " + manda("0100", 3500));
    }

    /** Entero de TODOS los bytes hex que siguen al prefijo (p. ej. "6201F2"), o null. Igual que Predicci\u00f3n B05. */
    public static Double parseTodo(String resp, String pref) { return parseTodo(resp, pref, false); }

    /** Igual, pero con 'signo' interpreta el valor en complemento a dos (p. ej. la corriente: + carga / − descarga). */
    public static Double parseTodo(String resp, String pref, boolean signo) {
        if (resp == null) return null;
        String h = resp.toUpperCase().replaceAll("[^0-9A-F]", "");
        int k = h.indexOf(pref);
        if (k < 0) return null;
        String resto = h.substring(k + pref.length());
        if (resto.length() % 2 != 0) resto = resto.substring(0, resto.length() - 1);
        if (resto.length() == 0) return null;
        try {
            long v = Long.parseLong(resto, 16);
            if (signo) { int bits = resto.length() * 4; if (bits >= 8 && bits < 64 && v >= (1L << (bits - 1))) v -= (1L << bits); }
            return (double) v;
        } catch (Exception e) { return null; }
    }

    /** Byte (entero) que sigue a un prefijo hex en la respuesta (p. ej. "415B" -> el byte de datos). */
    public static Integer byteTras(String resp, String pref) {
        if (resp == null) return null;
        String h = resp.toUpperCase().replaceAll("[^0-9A-F]", "");
        int k = h.indexOf(pref);
        if (k < 0 || k + pref.length() + 2 > h.length()) return null;
        try { return Integer.parseInt(h.substring(k + pref.length(), k + pref.length() + 2), 16); } catch (Exception e) { return null; }
    }

    // Igual que byteTras pero lee 2 bytes (4 hex) despues del prefijo: para valores de 16 bits como la tension 12V (0142)
    public static Integer byteTras2(String resp, String pref) {
        if (resp == null) return null;
        String h = resp.toUpperCase().replaceAll("[^0-9A-F]", "");
        int k = h.indexOf(pref);
        if (k < 0 || k + pref.length() + 4 > h.length()) return null;
        try { return Integer.parseInt(h.substring(k + pref.length(), k + pref.length() + 4), 16); } catch (Exception e) { return null; }
    }

    /** Lee valores OBD legislados (funcional 7DF): SOH (015B) y temp. ambiente (0146). */
    public double[] leeLegislado(Paso log) {
        double soh = Double.NaN, tamb = Double.NaN, soc = Double.NaN, v12 = Double.NaN;
        try {
            manda("ATSH7DF", 1500);
            String r1 = manda("015B", 2500); if (log != null) log.linea("015B SOH -> " + r1);
            Integer a = byteTras(r1, "415B"); if (a != null) { soh = sohDe015B(a); soc = socEstandar015B(a); }
            String r2 = manda("0146", 2500); if (log != null) log.linea("0146 temp -> " + r2);
            Integer t = byteTras(r2, "4146"); if (t != null) tamb = t - 40;
            String r3 = manda("0142", 2500); if (log != null) log.linea("0142 12V -> " + r3);
            Integer mv = byteTras2(r3, "4142"); if (mv != null) v12 = mv / 1000.0;   // batería 12V (voltaje del módulo), PID estándar
            manda("ATSH" + cabecera, 1500);
        } catch (Exception e) { }
        return new double[]{soh, tamb, soc, v12};
    }

    /** Mantiene viva la sesión de diagnóstico (tester present). */
    public void testerPresent() { try { manda("3E00", 1500); } catch (Exception e) {} }

    /** Rangos a barrer buscando TODOS los datos de la batería (base DID, de lo a hi inclusive). */
    public static final int[][] BARRIDO = { {0x2201, 0x00, 0xFF}, {0x2202, 0x00, 0x7F} };

    /** Barrido completo: prueba cada DID del rango y apunta SOLO los que devuelven datos (respuesta 62..). */
    public static void barrido(Lector l, Paso log) {
        try { l.cmd("ATCAF1", 1500); } catch (Exception e) {}
        int hit = 0;
        for (int[] r : BARRIDO) {
            if (log != null) log.linea("\u2014 barriendo " + String.format("%04X", r[0]) + "xx \u2014");
            for (int i = r[1]; i <= r[2]; i++) {
                String did = String.format("%04X%02X", r[0], i);
                try {
                    String resp = l.cmd(did, 1600);
                    String h = resp.toUpperCase().replaceAll("[^0-9A-F]", "");
                    if (h.contains("62" + did.substring(2))) {
                        hit++;
                        if (log != null) log.linea(did + " (" + (h.length() / 2) + "B) -> " + resp);
                    }
                } catch (Exception e) {}
            }
        }
        if (log != null) log.linea("=== FIN BARRIDO (" + hit + " con datos) ===");
    }

    /** Cabeceras CAN (11 bits) candidatas del BMS/módulo de batería según el modelo. La 722 es la del B05. */
    public static final String[] CABECERAS = {"722","7E5","72A","721","723","724","7E4","7E0","7E2","7E6","7E8","784","7A2","7B2","705","700","701","760"};

    /** SOH a partir del PID 015B (byte 0..255), SOLO con la calibración validada del C10 (0xA5=96.25%).
     *  En otros modelos (B10, etc.) este PID no es un SOH fiable: si el resultado sale fuera de rango,
     *  el filtro anti-invento lo descarta y la pantalla muestra "—" en vez de un número inventado. */
    public static double sohDe015B(int raw) {
        return raw * (96.25 / 165.0);
    }

    /** PID estandar 0x5B (nivel de bateria / SoC): formula OFICIAL OBD-II A*100/255.
     *  Sin calibraciones ni inventos: es el % tal cual lo manda el coche, el mismo que lee cualquier OBD. */
    public static double socEstandar015B(int raw) {
        return raw * 100.0 / 255.0;
    }

    /** Decodifica el VIN (bastidor) de la respuesta al 0902 (modo 09, multi-frame ASCII). Devuelve null si no es valido. */
    public static String parseVin(String resp) {
        if (resp == null) return null;
        String[] lineas = resp.split("[\\s]+");   // separa por salto de línea (\r) o espacios, sea cual sea el formato
        // El coche puede intercalar respuestas de otras ECU (p. ej. el BMS 7ED con un "7F 09 22" negativo)
        // entre las tramas del VIN. Nos quedamos SOLO con el id CAN que responde al VIN (el del primer frame con 4902).
        String vinId = null;
        for (String ln : lineas) {
            String h = ln.replaceAll("[^0-9A-Fa-f]", "").toUpperCase();
            if (h.length() >= 5 && (h.startsWith("7E") || h.startsWith("72"))) {
                String body = h.substring(3);
                if (body.startsWith("10") && body.contains("4902")) { vinId = h.substring(0, 3); break; }
            }
        }
        StringBuilder data = new StringBuilder();
        for (String ln : lineas) {
            String h = ln.replaceAll("[^0-9A-Fa-f]", "").toUpperCase();
            if (h.length() < 4) continue;
            String id = null;
            if (h.length() >= 3 && (h.startsWith("7E") || h.startsWith("72"))) { id = h.substring(0, 3); h = h.substring(3); }
            if (vinId != null && id != null && !id.equals(vinId)) continue;     // ignora tramas de otras ECU (7ED negativo, etc.)
            if (h.startsWith("10")) h = h.length() > 4 ? h.substring(4) : "";    // primer frame ISO-TP
            else if (h.length() >= 2 && h.charAt(0) == '2') h = h.substring(2);  // frames consecutivos
            data.append(h);
        }
        String d = data.toString();
        int i = d.indexOf("490201");
        if (i >= 0) i += 6; else { i = d.indexOf("4902"); if (i < 0) return null; i += 4; }
        StringBuilder vin = new StringBuilder();
        for (int k = 0; k < 17; k++) {
            int p = i + k * 2; if (p + 2 > d.length()) break;
            int c; try { c = Integer.parseInt(d.substring(p, p + 2), 16); } catch (Exception e) { return null; }
            if (c < 0x20 || c > 0x7E) break;
            vin.append((char) c);
        }
        String v = vin.toString().trim();
        return v.length() >= 11 ? v : null;
    }

    /** Protocolos OBD2 del ELM327 a probar (CAN primero, que es lo de Leapmotor; 0 = búsqueda automática).
     *  6=CAN 11b/500k · 7=CAN 29b/500k · 8=CAN 11b/250k · 9=CAN 29b/250k · 0=auto · 3/4/5=ISO/KWP. */
    public static final String[] PROTOCOLOS = {"6","7","8","9","0","3","4","5"};

    private static String hexLimpio(String s) { return s == null ? "" : s.toUpperCase().replaceAll("[^0-9A-F]", ""); }

    /** Detecta el protocolo OBD2 que responde en este coche (compatible con todos). Devuelve el nº de ATSP, o "6" por defecto. */
    public static String autoProtocolo(Lector l, Paso log) {
        if (log != null) log.linea("Detectando el protocolo OBD2\u2026");
        for (String sp : PROTOCOLOS) {
            try {
                l.cmd("ATSP" + sp, 600);
                l.cmd("ATSH7DF", 300);
                boolean ok = hexLimpio(l.cmd("015B", 1500)).contains("415B");     // PID estándar (lo da casi cualquier EV)
                if (!ok) { l.cmd("ATSH722", 300); ok = hexLimpio(l.cmd("2201F2", 1200)).contains("6201"); }  // o modo 22 Leapmotor
                if (log != null) log.linea("Protocolo " + sp + (ok ? " \u2713 responde" : " \u2014 no"));
                if (ok) return sp;
            } catch (Exception e) {}
        }
        if (log != null) log.linea("Sin respuesta; uso el protocolo 6 (CAN 11b/500k) por defecto.");
        return "6";
    }

    /** Lo pone autoCabecera: true si la cabecera encontrada necesito abrir sesion (1003) para responder al modo 22 (p.ej. B03X). */
    public static boolean sesionDetectada = false;
    private static boolean hexTiene(String r, String aguja) { return r != null && r.toUpperCase().replaceAll("[^0-9A-F]", "").contains(aguja); }

    /** Prueba cada cabecera hasta que el BMS responda a modo 22 (2201F2 SoH o 2201F1 SoC). Devuelve la que funciona, o null.
     *  Si con la cabecera no responde en seco, prueba a abrir sesion extendida (1003) + tester present y reintenta: algunos modelos (B03X) lo exigen. */
    public static String autoCabecera(Lector l, Paso log) {
        sesionDetectada = false;
        if (log != null) log.linea("Detectando el BMS del coche (probando cabeceras)\u2026");
        for (String h : CABECERAS) {
            try {
                l.cmd("ATSH" + h, 700);
                String r = l.cmd("2201F2", 1400);
                boolean ok = hexTiene(r, "6201F2");
                boolean sesion = false;
                if (!ok) {
                    String r2 = l.cmd("2201F1", 1400);
                    if (hexTiene(r2, "6201F1")) { ok = true; r = r2; }
                }
                if (!ok) {
                    // Reintento con sesion: abrir sesion extendida + tester present y volver a pedir (B03X y similares)
                    l.cmd("1003", 1400); l.cmd("3E00", 700);
                    String r3 = l.cmd("2201F2", 1400);
                    if (hexTiene(r3, "6201F2")) { ok = true; sesion = true; r = r3; }
                    else { String r4 = l.cmd("2201F1", 1400); if (hexTiene(r4, "6201F1")) { ok = true; sesion = true; r = r4; } }
                }
                if (log != null) log.linea("Cabecera " + h + " -> " + (ok ? (sesion ? "\u00a1RESPONDE con sesion! " : "\u00a1RESPONDE! ") : "no \u00b7 ") + r);
                if (ok) { sesionDetectada = sesion; if (log != null) log.linea("BMS encontrado en la cabecera " + h + (sesion ? " (requiere sesion 1003)" : "")); return h; }
            } catch (Exception e) {}
        }
        if (log != null) log.linea("Ninguna cabecera respondi\u00f3 a modo 22 (este modelo puede bloquearlo, como el C10).");
        return null;
    }

    /** Un transporte que sabe mandar un comando crudo y devolver la respuesta (SPP o BLE). */
    public interface Lector { String cmd(String comando, int msTimeout) throws Exception; }

    /** Barrido completo por este transporte (SPP). */
    /** Detecta la cabecera del BMS de este coche (una vez por conexión) y adapta las lecturas. */
    public void autodetecta(Paso log) {
        if (detectado) return;
        detectado = true;
        try {
            Lector lec = new Lector() { public String cmd(String c, int ms) throws Exception { return manda(c, ms); } };
            String sp = autoProtocolo(lec, log);
            manda("ATSP" + sp, 600);
            String h = autoCabecera(lec, log);
            manda("ATSH" + (h != null ? (cabecera = h) : "722"), 1000);
            sesionBms = (h != null) && sesionDetectada;
        } catch (Exception e) {}
    }

    /** Abre sesion extendida (1003) + tester present en la cabecera del BMS. Solo actua si este modelo lo exige. */
    public void abreSesion(Paso log) {
        if (!sesionBms) return;
        try {
            manda("ATSH" + cabecera, 400);
            String r = manda("1003", 1200);
            manda("3E00", 500);
            if (log != null) log.linea("Sesion extendida (1003) -> " + r);
        } catch (Exception e) {}
    }

    public void escaneaCeldas(Paso log) {
        detectado = false; autodetecta(log);
        barrido(new Lector() { public String cmd(String c, int ms) throws Exception { return manda(c, ms); } }, log);
    }

    /** Lee un parámetro: devuelve el valor ya escalado, o NaN si no hay respuesta válida. */
    public double lee(P p, Paso log) {
        try {
            if (sesionBms) { try { manda("3E00", 300); } catch (Exception e) {} }  // tester present: mantiene viva la sesion entre DIDs
            String r = manda(p.did, 2500);
            if (log != null) log.linea(p.did + " -> " + r);
            Double raw = parseTodo(r, "62" + p.did.substring(2), p.signo);
            return raw == null ? Double.NaN : raw * p.mul / p.div;
        } catch (Exception e) { return Double.NaN; }
    }

    /** Aplica longitud, byte inicial, signo y escala a los bytes de datos. NaN si faltan. */
    public static double escala(P p, byte[] data) {
        if (data == null) return Double.NaN;
        long raw = 0;
        for (int i = 0; i < p.len; i++) {
            int idx = p.ini + i;
            if (idx >= data.length) return Double.NaN;
            raw = (raw << 8) | (data[idx] & 0xFF);
        }
        if (p.signo) {
            long bits = (long) p.len * 8;
            long m = 1L << (bits - 1);
            if ((raw & m) != 0) raw -= (1L << bits);
        }
        return raw * p.mul / p.div;
    }

    /** Del texto de respuesta del ELM327 saca los bytes de datos tras "62"+DID. null si error. */
    static byte[] extrae(String resp, String did) {
        if (resp == null) return null;
        String h = resp.toUpperCase().replaceAll("[^0-9A-F]", "");
        // Respuesta positiva: 0x62 + los dos bytes del DID (p. ej. 01F2) + datos.
        String cab = "62" + did.substring(2); // did = "2201F2" -> "01F2"
        int k = h.indexOf(cab);
        if (k < 0) return null;
        String datos = h.substring(k + cab.length());
        int n = datos.length() / 2;
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) b[i] = (byte) Integer.parseInt(datos.substring(i*2, i*2+2), 16);
        return b;
    }

    @Override public String comando(String cmd, int ms) throws Exception { return manda(cmd, ms); }

    @Override public String leeVin(Paso log) {
        try {
            // El VIN (0902) son 3 tramas con control de flujo. La lectura normal deja ATAT0+ATST19 (rapido y seco),
            // que corta el multi-frame. Subimos los tiempos y ponemos broadcast; luego restauramos el estado normal.
            manda("ATSH7DF", 400); manda("ATCAF1", 400); manda("ATAT1", 400); manda("ATSTFF", 400);
            String r = manda("0902", 3000);
            if (log != null) log.linea("0902 VIN -> " + r);
            manda("ATAT0", 300); manda("ATST19", 300);                       // restaura timing rapido de la lectura normal
            try { manda("ATSH" + cabecera, 400); } catch (Exception e) {}    // restaura la cabecera del BMS
            return parseVin(r);
        } catch (Exception e) { return null; }
    }

    private String manda(String cmd, int msTimeout) throws Exception {
        out.write((cmd + "\r").getBytes()); out.flush();
        StringBuilder s = new StringBuilder();
        long fin = System.currentTimeMillis() + msTimeout;
        byte[] buf = new byte[256];
        while (System.currentTimeMillis() < fin) {
            if (in.available() > 0) {
                int n = in.read(buf);
                if (n > 0) { s.append(new String(buf, 0, n)); if (s.indexOf(">") >= 0) break; }
            } else { Thread.sleep(15); }
        }
        return s.toString().replace(">", "").trim();
    }

    public void cerrar() {
        try { if (sock != null) sock.close(); } catch (Exception e) {}
        sock = null; in = null; out = null;
    }
}
