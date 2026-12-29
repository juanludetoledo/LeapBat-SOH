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
    private boolean detectado = false;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic chWrite, chNotify;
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
                // 1) Preferimos un servicio serie conocido.
                for (String su : SERV_SERIE) {
                    for (BluetoothGattService s : g.getServices()) {
                        if (!s.getUuid().toString().toLowerCase().startsWith("0000" + su)) continue;
                        for (BluetoothGattCharacteristic c : s.getCharacteristics()) escoge(c);
                    }
                    if (chWrite != null && chNotify != null) break;
                }
                // 2) Si no, cualquier característica con notify + write.
                if (chWrite == null || chNotify == null)
                    for (BluetoothGattService s : g.getServices())
                        for (BluetoothGattCharacteristic c : s.getCharacteristics()) escoge(c);
                if (chWrite == null || chNotify == null) { fallo = "No es un adaptador compatible (sin canal serie BLE)"; listo.countDown(); return; }
                g.setCharacteristicNotification(chNotify, true);
                BluetoothGattDescriptor d = chNotify.getDescriptor(CCCD);
                if (d != null) {
                    boolean ind = (chNotify.getProperties() & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                            && (chNotify.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) == 0;
                    d.setValue(ind ? BluetoothGattDescriptor.ENABLE_INDICATION_VALUE : BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    g.writeDescriptor(d);
                }
                else listo.countDown();
            } catch (Exception e) { fallo = e.getMessage(); listo.countDown(); }
        }
        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) { listo.countDown(); }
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

    private void escoge(BluetoothGattCharacteristic c) {
        int pr = c.getProperties();
        if (chNotify == null && (pr & (BluetoothGattCharacteristic.PROPERTY_NOTIFY | BluetoothGattCharacteristic.PROPERTY_INDICATE)) != 0) chNotify = c;
        if (chWrite == null && (pr & (BluetoothGattCharacteristic.PROPERTY_WRITE
                | BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) != 0) chWrite = c;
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

    public void conectar(String mac, Obd.Paso log) throws Exception {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null) throw new Exception("Este equipo no tiene Bluetooth");
        if (!a.isEnabled()) throw new Exception("El Bluetooth está apagado");
        // Igual que la app de Juanma (que engancha al vuelo): escaneo rápido que CORTA en cuanto ve la MAC,
        // y conexión DIRECTA (autoConnect=false, TRANSPORT_LE). Sin retardos ni autoConnect paciente, que es lo que ralentizaba.
        if (log != null) log.linea("Buscando el adaptador OBD\u2026");
        BluetoothDevice encontrado = buscaPorMac(a, mac, 10000);
        if (encontrado != null) { if (log != null) log.linea("Localizado, conectando\u2026"); }
        else { if (log != null) log.linea("No se anuncia todav\u00eda; intento directo\u2026"); encontrado = a.getRemoteDevice(mac); }
        final BluetoothDevice dev = encontrado;
        listo = new CountDownLatch(1);
        fallo = null; chWrite = null; chNotify = null; rx.clear();
        // connectGatt en el hilo principal (evita el error 133 en algunas pantallas), directo y sin esperar.
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        main.post(new Runnable() { public void run() {
            try { gatt = dev.connectGatt(ctx, false, cb, BluetoothDevice.TRANSPORT_LE); }
            catch (Exception e) { fallo = e.getMessage(); listo.countDown(); }
        } });
        if (!listo.await(15, TimeUnit.SECONDS)) { cerrar(); throw new Exception("No respondió el adaptador BLE (tiempo agotado)"); }
        if (fallo != null) { cerrar(); throw new Exception(fallo); }
        // El canal ya está: limpiamos ruido inicial y reseteamos con calma.
        Thread.sleep(300); drena();
        if (log != null) log.linea("ATZ -> " + manda("ATZ", 3000));
        Thread.sleep(700); drena();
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
        double soh = Double.NaN, tamb = Double.NaN;
        try {
            manda("ATSH7DF", 1500);
            String r1 = manda("015B", 2500); if (log != null) log.linea("015B SOH -> " + r1);
            Integer a = Obd.byteTras(r1, "415B"); if (a != null) soh = Obd.sohDe015B(a);
            String r2 = manda("0146", 2500); if (log != null) log.linea("0146 temp -> " + r2);
            Integer t = Obd.byteTras(r2, "4146"); if (t != null) tamb = t - 40;
            manda("ATSH" + cabecera, 1500);
        } catch (Exception e) { /* sin legislado */ }
        return new double[]{soh, tamb};
    }

    /** Mantiene viva la sesión de diagnóstico (tester present). */
    public void testerPresent() { try { manda("3E00", 1500); } catch (Exception e) {} }

    public double lee(Obd.P p, Obd.Paso log) {
        try {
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
