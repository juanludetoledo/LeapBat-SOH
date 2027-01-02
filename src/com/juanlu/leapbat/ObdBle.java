package com.juanlu.leapbat;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Lector de la batería por un adaptador OBD-II Bluetooth LE (BLE/GATT), como el Vgate iCar Pro BLE.
 * Descubre una característica de escritura y otra de notificación (sirve para los ELM327 BLE
 * habituales: servicios FFE0/FFE1, FFF0/FFF1-FFF2, 18F0...). SOLO LECTURA (UDS servicio 0x22).
 */
public final class ObdBle implements LectorBat {
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB");
    // Servicios "serie sobre BLE" conocidos de los ELM327, por orden de preferencia.
    private static final String[] SERV_SERIE = {"ffe0", "fff0", "18f0", "ffe5"};

    public interface Encontrado { void dispositivo(String nombre, String mac); }

    public static void escanear(Context ctx, int ms, final Encontrado cb) {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null || !a.isEnabled()) return;
        final BluetoothLeScanner sc = a.getBluetoothLeScanner();
        if (sc == null) return;
        final java.util.HashSet<String> vistos = new java.util.HashSet<String>();
        final ScanCallback cbk = new ScanCallback() {
            @Override public void onScanResult(int t, ScanResult r) {
                BluetoothDevice d = r.getDevice();
                if (d == null || vistos.contains(d.getAddress())) return;
                vistos.add(d.getAddress());
                String n = d.getName();
                cb.dispositivo(n == null ? "(sin nombre)" : n, d.getAddress());
            }
        };
        android.bluetooth.le.ScanSettings st = new android.bluetooth.le.ScanSettings.Builder()
                .setScanMode(android.bluetooth.le.ScanSettings.SCAN_MODE_LOW_LATENCY).build();
        try { sc.startScan(null, st, cbk); try { Thread.sleep(ms); } catch (InterruptedException e) {} }
        catch (Exception e) { /* falta permiso de Bluetooth/ubicación o BT apagado: no cerramos la app */ }
        finally { try { sc.stopScan(cbk); } catch (Exception e) {} }
    }

    private final Context ctx;
    private String cabecera = "722";   // cabecera del BMS; se autodetecta por modelo
    public boolean sesionBms = false;  // este modelo exige abrir sesion (1003) antes del modo 22 (p.ej. B03X)
    private boolean detectado = false;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic chWrite, chNotify;
    private final java.util.List<BluetoothGattCharacteristic> escrituras = new java.util.ArrayList<BluetoothGattCharacteristic>();
    private final java.util.ArrayDeque<BluetoothGattCharacteristic> colaDesc = new java.util.ArrayDeque<BluetoothGattCharacteristic>();
    private final LinkedBlockingQueue<byte[]> rx = new LinkedBlockingQueue<byte[]>();
    private volatile CountDownLatch listo = new CountDownLatch(1);
    private volatile CountDownLatch latchWrite;
    private volatile String fallo;

    public ObdBle(Context c) { ctx = c; }

    private final BluetoothGattCallback cb = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int nuevo) {
            if (nuevo == BluetoothGatt.STATE_CONNECTED) { refresca(g); g.discoverServices(); }
            else if (nuevo == BluetoothGatt.STATE_DISCONNECTED) { if (chNotify == null) { fallo = "Se desconectó antes de descubrir servicios"; listo.countDown(); } }
        }
        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            try {
                escrituras.clear(); chWrite = null; chNotify = null;
                java.util.List<BluetoothGattCharacteristic> notifs = new java.util.ArrayList<BluetoothGattCharacteristic>();
                // Elegimos el mejor servicio serie (saltando los genéricos); si no, recogemos de todos.
                BluetoothGattService serv = eligeServicio(g);
                if (serv != null) reparte(serv, escrituras, notifs);
                if (escrituras.isEmpty() || notifs.isEmpty()) {
                    escrituras.clear(); notifs.clear();
                    for (BluetoothGattService s : g.getServices()) { if (esGenerico(s.getUuid())) continue; reparte(s, escrituras, notifs); }
                }
                ordena(escrituras, "ffe1", "ffe2");   // escritura: preferimos FFE1
                ordena(notifs,     "ffe2", "ffe1");   // avisos: preferimos FFE2
                while (escrituras.size() > 4) escrituras.remove(escrituras.size() - 1);
                if (escrituras.isEmpty() || notifs.isEmpty()) { fallo = "No es un adaptador compatible (sin canal serie BLE)"; listo.countDown(); return; }
                chWrite = escrituras.get(0); chNotify = notifs.get(0);
                // Habilitamos avisos en TODAS las características notificables (como Juanma): así cualquiera que sirva entrega datos.
                colaDesc.clear();
                for (BluetoothGattCharacteristic c : notifs) { try { g.setCharacteristicNotification(c, true); } catch (Exception e) {} colaDesc.add(c); }
                siguienteDescriptor(g);
            } catch (Exception e) { fallo = e.getMessage(); listo.countDown(); }
        }
        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) { siguienteDescriptor(g); }
        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            CountDownLatch l = latchWrite; if (l != null) l.countDown();
        }
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            byte[] v = c.getValue(); if (v != null && v.length > 0) rx.offer(v);
        }
    };

    /** Limpia la caché de servicios GATT (método oculto por reflexión): mejora mucho el enganche tras un corte. */
    private void refresca(BluetoothGatt g) {
        try { java.lang.reflect.Method m = g.getClass().getMethod("refresh"); if (m != null) m.invoke(g); } catch (Exception e) {}
    }

    private static boolean escribible(BluetoothGattCharacteristic c) {
        return (c.getProperties() & (BluetoothGattCharacteristic.PROPERTY_WRITE | BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) != 0;
    }
    private static boolean avisable(BluetoothGattCharacteristic c) {
        return (c.getProperties() & (BluetoothGattCharacteristic.PROPERTY_NOTIFY | BluetoothGattCharacteristic.PROPERTY_INDICATE)) != 0;
    }
    private static String corto(java.util.UUID u) {
        String s = u.toString().toLowerCase();
        return s.startsWith("0000") ? s.substring(4, 8) : s;
    }
    /** Servicios genéricos BLE que NO son el canal serie del adaptador. */
    private static boolean esGenerico(java.util.UUID u) {
        String c = corto(u);
        return c.equals("1800") || c.equals("1801") || c.equals("180a") || c.equals("180f");
    }
    /** Reparte las características de un servicio en escribibles y notificables. */
    private static void reparte(BluetoothGattService s, java.util.List<BluetoothGattCharacteristic> w, java.util.List<BluetoothGattCharacteristic> n) {
        for (BluetoothGattCharacteristic c : s.getCharacteristics()) { if (escribible(c)) w.add(c); if (avisable(c)) n.add(c); }
    }
    /** Elige el mejor servicio serie: debe tener escritura Y aviso; preferimos FFF0/FFE0/Nordic/Microchip. */
    private static BluetoothGattService eligeServicio(BluetoothGatt g) {
        BluetoothGattService mejor = null; int mejorP = -1;
        for (BluetoothGattService s : g.getServices()) {
            if (esGenerico(s.getUuid())) continue;
            boolean w = false, n = false;
            for (BluetoothGattCharacteristic c : s.getCharacteristics()) { if (escribible(c)) w = true; if (avisable(c)) n = true; }
            if (!w || !n) continue;
            String u = s.getUuid().toString().toLowerCase(); String sc = corto(s.getUuid());
            int p = (sc.equals("fff0") || sc.equals("ffe0") || u.startsWith("6e400001") || u.startsWith("49535343")) ? 3 : 1;
            if (p > mejorP) { mejor = s; mejorP = p; }
        }
        return mejor;
    }
    /** Ordena una lista de características poniendo delante las de UUID preferido (pa, luego pb). */
    private static void ordena(java.util.List<BluetoothGattCharacteristic> l, String pa, String pb) {
        java.util.Collections.sort(l, new java.util.Comparator<BluetoothGattCharacteristic>() {
            int r(BluetoothGattCharacteristic c) { String u = corto(c.getUuid()); return u.equals(pa) ? 0 : (u.equals(pb) ? 1 : 2); }
            @Override public int compare(BluetoothGattCharacteristic a, BluetoothGattCharacteristic b) { return r(a) - r(b); }
        });
    }
    /** Habilita el aviso del siguiente descriptor de la cola; al terminar, marca listo. */
    private void siguienteDescriptor(BluetoothGatt g) {
        BluetoothGattCharacteristic c; synchronized (colaDesc) { c = colaDesc.poll(); }
        if (c == null) { listo.countDown(); return; }
        try {
            BluetoothGattDescriptor d = c.getDescriptor(CCCD);
            if (d != null) {
                boolean ind = (c.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) == 0;
                d.setValue(ind ? BluetoothGattDescriptor.ENABLE_INDICATION_VALUE : BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                if (g.writeDescriptor(d)) return;   // onDescriptorWrite seguirá con el siguiente
            }
        } catch (Exception e) {}
        siguienteDescriptor(g);
    }

    /** Escanea buscando ESE adaptador por su MAC: así solo conectamos cuando se está anunciando (más fiable). */
    private BluetoothDevice buscaPorMac(BluetoothAdapter a, String mac, int ms) {
        android.bluetooth.le.BluetoothLeScanner sc = a.getBluetoothLeScanner();
        if (sc == null) return null;
        final BluetoothDevice[] found = {null};
        final CountDownLatch l = new CountDownLatch(1);
        final String objetivo = mac == null ? "" : mac.toUpperCase();
        ScanCallback cb2 = new ScanCallback() {
            @Override public void onScanResult(int t, ScanResult r) {
                BluetoothDevice d = r.getDevice();
                if (d != null && d.getAddress() != null && objetivo.equals(d.getAddress().toUpperCase())) { found[0] = d; l.countDown(); }
            }
        };
        // Escaneamos SIN filtro (el filtro por MAC no funciona en algunas pantallas) y comparamos la MAC a mano.
        android.bluetooth.le.ScanSettings st = new android.bluetooth.le.ScanSettings.Builder()
                .setScanMode(android.bluetooth.le.ScanSettings.SCAN_MODE_LOW_LATENCY).build();
        try { sc.startScan(null, st, cb2); l.await(ms, TimeUnit.MILLISECONDS); }
        catch (Exception e) {} finally { try { sc.stopScan(cb2); } catch (Exception e) {} }
        return found[0];
    }

    /** Conecta: primero el método rápido (autoConnect=false). Si falla, reintenta con el método "paciente"
     *  (autoConnect=true), como las versiones antiguas, para adaptadores quisquillosos. El camino rápido queda igual. */
    public void conectar(String mac, Obd.Paso log) throws Exception {
        try { conectaUna(mac, log, false); return; }   // 1º rápido
        catch (Exception e) { try { cerrar(); } catch (Exception e2) {} }
        try { conectaUna(mac, log, false); return; }   // 2º rápido (muchas veces engancha a la segunda)
        catch (Exception e) {
            if (log != null) log.linea("Reintento con m\u00e9todo paciente (autoConnect)\u2026");
            try { cerrar(); } catch (Exception e2) {}
            conectaUna(mac, log, true);
        }
    }

    private void conectaUna(String mac, Obd.Paso log, boolean paciente) throws Exception {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null) throw new Exception("Este equipo no tiene Bluetooth");
        if (!a.isEnabled()) throw new Exception("El Bluetooth está apagado");
        // Igual que la app de Juanma (que engancha al vuelo): escaneo rápido que CORTA en cuanto ve la MAC,
        // y conexión DIRECTA (autoConnect=false, TRANSPORT_LE). Sin retardos ni autoConnect paciente, que es lo que ralentizaba.
        if (log != null) log.linea("Buscando el adaptador OBD\u2026");
        BluetoothDevice encontrado = buscaPorMac(a, mac, 8000);
        if (encontrado != null) { if (log != null) log.linea("Localizado, conectando\u2026"); }
        else { if (log != null) log.linea("No se anuncia todav\u00eda; intento directo\u2026"); encontrado = a.getRemoteDevice(mac); }
        final BluetoothDevice dev = encontrado;
        listo = new CountDownLatch(1);
        fallo = null; chWrite = null; chNotify = null; rx.clear();
        // connectGatt en el hilo principal (evita el error 133 en algunas pantallas), directo y sin esperar.
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        main.post(new Runnable() { public void run() {
            try { gatt = dev.connectGatt(ctx, paciente, cb, BluetoothDevice.TRANSPORT_LE); }
            catch (Exception e) { fallo = e.getMessage(); listo.countDown(); }
        } });
        if (!listo.await(paciente ? 14 : 10, TimeUnit.SECONDS)) { cerrar(); throw new Exception("No respondió el adaptador BLE (tiempo agotado)"); }
        if (fallo != null) { cerrar(); throw new Exception(fallo); }
        // El canal ya está. Probamos cada característica de escritura con ATZ hasta que una responda (como Juanma): así vale con más adaptadores.
        Thread.sleep(300);
        String resp = null;
        for (BluetoothGattCharacteristic w : escrituras) {
            chWrite = w; drena();
            try { resp = manda("ATZ", 2500); } catch (Exception e) { resp = ""; }
            String limpio = resp == null ? "" : resp.toUpperCase().replaceAll("[^A-Z0-9]", "");
            if (log != null) log.linea("Canal " + corto(w.getUuid()) + " -> " + (resp == null ? "" : resp.trim()));
            if (limpio.length() > 0) break;   // este canal responde
        }
        if (resp == null || resp.toUpperCase().replaceAll("[^A-Z0-9]", "").length() == 0) { cerrar(); throw new Exception("El adaptador no responde por ningún canal BLE"); }
        Thread.sleep(500); drena();
        // Inicio ELM del perfil B05 (confirmado): cabeceras ON, CAN 11bit/500k, cabecera 722.
        for (String cmd : new String[]{"ATE0","ATL0","ATS0","ATH1","ATSP6","ATST19","ATAT0","ATSH722"}) {
            String r = manda(cmd, 2500);
            if (log != null) log.linea(cmd + " -> " + r);
        }
        // Prueba de enlace OBD estándar: si el coche contesta a 0100 (aunque sea negativo), el enlace va bien.
        if (log != null) log.linea("0100 (prueba OBD) -> " + manda("0100", 3500));
    }

    /** Lee valores OBD legislados (funcional 7DF) que SÍ pasan la pasarela: SOH (015B) y temp. ambiente (0146). */
    public double[] leeLegislado(Obd.Paso log) {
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
        } catch (Exception e) { /* sin legislado */ }
        return new double[]{soh, tamb, soc, v12};
    }

    /** Mantiene viva la sesión de diagnóstico (tester present). */
    public void testerPresent() { try { manda("3E00", 1500); } catch (Exception e) {} }

    public double lee(Obd.P p, Obd.Paso log) {
        try {
            if (sesionBms) { try { manda("3E00", 300); } catch (Exception e) {} }  // tester present: mantiene viva la sesion entre DIDs
            String r = manda(p.did, 3000);
            if (log != null) log.linea(p.did + " -> " + r);
            Double raw = Obd.parseTodo(r, "62" + p.did.substring(2), p.signo);
            return raw == null ? Double.NaN : raw * p.mul / p.div;
        } catch (Exception e) { return Double.NaN; }
    }

    /** Detecta la cabecera del BMS de este coche (una vez por conexión) y adapta las lecturas. */
    public void autodetecta(Obd.Paso log) {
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

    /** Abre sesion extendida (1003) + tester present en la cabecera del BMS. Solo actua si este modelo lo exige (p.ej. B03X). */
    public void abreSesion(Obd.Paso log) {
        if (!sesionBms) return;
        try {
            manda("ATSH" + cabecera, 400);
            String r = manda("1003", 1200);
            manda("3E00", 500);
            if (log != null) log.linea("Sesion extendida (1003) -> " + r);
        } catch (Exception e) {}
    }

    /** Barrido completo por BLE: autodetecta el modelo y apunta todos los DID que devuelven datos. */
    public void escaneaCeldas(Obd.Paso log) {
        detectado = false; autodetecta(log);
        Obd.barrido(new Obd.Lector() { public String cmd(String c, int ms) throws Exception { return manda(c, ms); } }, log);
    }

    /** Vacía cualquier notificación pendiente. */
    private void drena() { while (rx.poll() != null) { /* descarta */ } }

    /** Envía un comando y espera su respuesta completa (hasta el prompt '>'), de forma secuencial. */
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
        drena();
        byte[] datos = (cmd + "\r").getBytes();
        latchWrite = new CountDownLatch(1);
        chWrite.setWriteType((chWrite.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                ? BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE : BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        chWrite.setValue(datos);
        gatt.writeCharacteristic(chWrite);
        latchWrite.await(1200, TimeUnit.MILLISECONDS); // esperar a que la escritura se confirme
        StringBuilder s = new StringBuilder();
        long fin = System.currentTimeMillis() + msTimeout;
        while (System.currentTimeMillis() < fin) {
            byte[] chunk = rx.poll(Math.max(1, fin - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
            if (chunk != null) { s.append(new String(chunk)); if (s.indexOf(">") >= 0) break; }
        }
        return s.toString().replace(">", "").replace("\r", " ").replace("\n", " ").trim();
    }

    public void cerrar() {
        try { if (gatt != null) { gatt.disconnect(); gatt.close(); } } catch (Exception e) {}
        gatt = null; chWrite = null; chNotify = null;
    }
}
