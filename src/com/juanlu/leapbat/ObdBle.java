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
public final class ObdBle {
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
        try { sc.startScan(cbk); try { Thread.sleep(ms); } catch (InterruptedException e) {} }
        finally { try { sc.stopScan(cbk); } catch (Exception e) {} }
    }

    private final Context ctx;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic chWrite, chNotify;
    private final LinkedBlockingQueue<byte[]> rx = new LinkedBlockingQueue<byte[]>();
    private final CountDownLatch listo = new CountDownLatch(1);
    private volatile CountDownLatch latchWrite;
    private volatile String fallo;

    public ObdBle(Context c) { ctx = c; }

    private final BluetoothGattCallback cb = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int nuevo) {
            if (nuevo == BluetoothGatt.STATE_CONNECTED) g.discoverServices();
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
                if (d != null) { d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE); g.writeDescriptor(d); }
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

    private void escoge(BluetoothGattCharacteristic c) {
        int pr = c.getProperties();
        if (chNotify == null && (pr & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) chNotify = c;
        if (chWrite == null && (pr & (BluetoothGattCharacteristic.PROPERTY_WRITE
                | BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) != 0) chWrite = c;
    }

    public void conectar(String mac, Obd.Paso log) throws Exception {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null) throw new Exception("Este equipo no tiene Bluetooth");
        if (!a.isEnabled()) throw new Exception("El Bluetooth está apagado");
        BluetoothDevice d = a.getRemoteDevice(mac);
        gatt = d.connectGatt(ctx, false, cb, BluetoothDevice.TRANSPORT_LE);
        if (!listo.await(12, TimeUnit.SECONDS)) throw new Exception("No respondió el adaptador BLE (tiempo agotado)");
        if (fallo != null) throw new Exception(fallo);
        // El canal ya está: limpiamos ruido inicial y reseteamos con calma.
        Thread.sleep(300); drena();
        if (log != null) log.linea("ATZ -> " + manda("ATZ", 3000));
        Thread.sleep(700); drena();
        if (log != null) log.linea("ATI -> " + manda("ATI", 2000));
        for (String cmd : new String[]{"ATE0","ATL0","ATS0","ATH0","ATSP6","ATCAF1","ATAT1","ATSTFF","ATSH722"}) {
            String r = manda(cmd, 2500);
            if (log != null) log.linea(cmd + " -> " + r);
        }
        // Prueba de enlace OBD estándar: si el coche contesta a 0100 (aunque sea negativo), el enlace va bien.
        if (log != null) log.linea("0100 (prueba OBD) -> " + manda("0100", 3500));
        // Abrir sesión de diagnóstico extendida: muchas BMS solo dejan leer mode 22 dentro de sesión.
        if (log != null) log.linea("1003 (sesion ext.) -> " + manda("1003", 3000));
        if (log != null) log.linea("3E00 (tester) -> " + manda("3E00", 2000));
        // Prueba UDS estándar (VIN): dice si alguna lectura mode 22 responde en 722.
        if (log != null) log.linea("22F190 (prueba UDS) -> " + manda("22F190", 3500));
        // Barrido: VIN OBD estándar (prueba que el puerto deja diagnóstico) y búsqueda de la BMS.
        if (log != null) {
            log.linea("0902 VIN OBD (7DF) -> " + probarEn("7DF", "0902"));
            // El UDS del fabricante va bloqueado; probamos OBD legislado funcional (PID salud bateria 015B y afines).
            log.linea("0100 legis (7DF) -> " + probarEn("7DF", "0100"));
            for (String c : new String[]{"0120","0140","0160","015B","015D","0146","015C","015E"})
                log.linea(c + " -> " + manda(c, 2500));
            manda("ATSH722", 1500); // restaurar cabecera por defecto
        }
    }

    /** Fija una cabecera y envía un comando (para el barrido de diagnóstico). */
    private String probarEn(String header, String cmd) throws Exception {
        manda("ATSH" + header, 1500);
        return manda(cmd, 2500);
    }

    /** Mantiene viva la sesión de diagnóstico (tester present). */
    public void testerPresent() { try { manda("3E00", 1500); } catch (Exception e) {} }

    public double lee(Obd.P p, Obd.Paso log) {
        try {
            String r = manda(p.did, 3000);
            if (log != null) log.linea(p.did + " -> " + r);
            return Obd.escala(p, Obd.extrae(r, p.did));
        } catch (Exception e) { return Double.NaN; }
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
