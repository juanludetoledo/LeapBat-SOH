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
 * habituales: servicios FFE0/FFE1, FFF0/FFF1-FFF2, etc.). SOLO LECTURA (UDS servicio 0x22).
 */
public final class ObdBle {
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB");

    public interface Encontrado { void dispositivo(String nombre, String mac); }

    /** Escanea adaptadores BLE cercanos durante 'ms' milisegundos. */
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
        try {
            sc.startScan(cbk);
            try { Thread.sleep(ms); } catch (InterruptedException e) {}
        } finally { try { sc.stopScan(cbk); } catch (Exception e) {} }
    }

    private final Context ctx;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic chWrite, chNotify;
    private final LinkedBlockingQueue<byte[]> rx = new LinkedBlockingQueue<byte[]>();
    private final CountDownLatch listo = new CountDownLatch(1);
    private volatile String fallo;

    public ObdBle(Context c) { ctx = c; }

    private final BluetoothGattCallback cb = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int nuevo) {
            if (nuevo == BluetoothGatt.STATE_CONNECTED) g.discoverServices();
            else if (nuevo == BluetoothGatt.STATE_DISCONNECTED) { if (chNotify == null) { fallo = "Desconectado"; listo.countDown(); } }
        }
        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            try {
                // Elegir el par escritura/notificación. Preferimos servicios conocidos.
                for (BluetoothGattService s : g.getServices()) {
                    for (BluetoothGattCharacteristic c : s.getCharacteristics()) {
                        int pr = c.getProperties();
                        if (chNotify == null && (pr & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) chNotify = c;
                        if (chWrite == null && (pr & (BluetoothGattCharacteristic.PROPERTY_WRITE
                                | BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) != 0) chWrite = c;
                    }
                }
                if (chWrite == null || chNotify == null) { fallo = "No es un adaptador compatible (sin canal serie BLE)"; listo.countDown(); return; }
                g.setCharacteristicNotification(chNotify, true);
                BluetoothGattDescriptor d = chNotify.getDescriptor(CCCD);
                if (d != null) {
                    d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    g.writeDescriptor(d);
                } else { listo.countDown(); }
            } catch (Exception e) { fallo = e.getMessage(); listo.countDown(); }
        }
        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            listo.countDown(); // notificaciones activas: ya podemos hablar
        }
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            byte[] v = c.getValue();
            if (v != null && v.length > 0) rx.offer(v);
        }
    };

    public void conectar(String mac, Obd.Paso log) throws Exception {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null) throw new Exception("Este equipo no tiene Bluetooth");
        if (!a.isEnabled()) throw new Exception("El Bluetooth está apagado");
        BluetoothDevice d = a.getRemoteDevice(mac);
        gatt = d.connectGatt(ctx, false, cb, BluetoothDevice.TRANSPORT_LE);
        if (!listo.await(12, TimeUnit.SECONDS)) throw new Exception("No respondió el adaptador BLE (tiempo agotado)");
        if (fallo != null) throw new Exception(fallo);
        for (String cmd : new String[]{"ATZ","ATE0","ATL0","ATS0","ATH0","ATSP6","ATST64","ATSH722"}) {
            String r = manda(cmd, 2500);
            if (log != null) log.linea(cmd + " -> " + r);
        }
    }

    public double lee(Obd.P p, Obd.Paso log) {
        try {
            String r = manda(p.did, 2500);
            if (log != null) log.linea(p.did + " -> " + r);
            return Obd.escala(p, Obd.extrae(r, p.did));
        } catch (Exception e) { return Double.NaN; }
    }

    private String manda(String cmd, int msTimeout) throws Exception {
        rx.clear();
        byte[] datos = (cmd + "\r").getBytes();
        chWrite.setWriteType((chWrite.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                ? BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE : BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        // Trocear a 20 bytes por si el MTU es el mínimo.
        int off = 0;
        while (off < datos.length) {
            int n = Math.min(20, datos.length - off);
            byte[] trozo = new byte[n];
            System.arraycopy(datos, off, trozo, 0, n);
            chWrite.setValue(trozo);
            gatt.writeCharacteristic(chWrite);
            off += n;
            if (off < datos.length) Thread.sleep(30);
        }
        StringBuilder s = new StringBuilder();
        long fin = System.currentTimeMillis() + msTimeout;
        while (System.currentTimeMillis() < fin) {
            byte[] chunk = rx.poll(Math.max(1, fin - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
            if (chunk != null) { s.append(new String(chunk)); if (s.indexOf(">") >= 0) break; }
        }
        return s.toString().replace(">", "").trim();
    }

    public void cerrar() {
        try { if (gatt != null) { gatt.disconnect(); gatt.close(); } } catch (Exception e) {}
        gatt = null; chWrite = null; chNotify = null;
    }
}
