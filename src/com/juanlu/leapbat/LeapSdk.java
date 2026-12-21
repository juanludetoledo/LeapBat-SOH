package com.juanlu.leapbat;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;

/**
 * Cliente del servicio oficial de datos de Leapmotor (com.leapmotor.autosdk.server).
 * Solo lectura: pide valores por su interfaz Binder. No envía ni cambia nada del coche.
 * Los códigos salen de la propia interfaz IAutoSdkService del coche.
 */
public final class LeapSdk {
    static final String DESC = "com.leapmotor.autosdk.server.IAutoSdkService";
    static final String PKG = "com.leapmotor.autosdk.server";
    static final String ACTION = "com.leapmotor.autosdk.server.action.AUTOSDK_SERVICE";

    // Códigos de transacción (de la interfaz del coche).
    public static final int MANUFACTURER = 17, MODEL = 18, SALE_AREA = 20, POWER_TYPE = 21,
            TOTAL_POWER = 23, RANGE = 28, SOC = 31, FUEL = 32, SPEED = 35, GEAR = 36,
            CHARGE_STATE = 38, AC_ON = 39, OUT_TEMP = 43;

    public interface Listo { void conectado(); void fallo(String motivo); }

    private final Context ctx;
    private volatile IBinder binder;
    private ServiceConnection conn;

    public LeapSdk(Context c) { ctx = c; }

    public boolean conectar(final Listo l) {
        Intent i = new Intent(ACTION).setPackage(PKG);
        conn = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName n, IBinder b) { binder = b; l.conectado(); }
            @Override public void onServiceDisconnected(ComponentName n) { binder = null; }
        };
        try {
            if (ctx.bindService(i, conn, Context.BIND_AUTO_CREATE)) return true;
            l.fallo("bindService=false (servicio no disponible o sin permiso)");
            return false;
        } catch (Exception e) { l.fallo(e.getClass().getSimpleName() + ": " + e.getMessage()); return false; }
    }

    public void cerrar() {
        try { if (conn != null) ctx.unbindService(conn); } catch (Exception e) { /* ya desconectado */ }
        conn = null; binder = null;
    }

    public boolean listo() { return binder != null; }

    private Parcel pide(int code) throws Exception {
        if (binder == null) throw new IllegalStateException("sin conexión");
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        d.writeInterfaceToken(DESC);
        binder.transact(code, d, r, 0);
        r.readException();
        d.recycle();
        return r; // el que llama hace recycle()
    }

    public float leeFloat(int code) { try { Parcel r = pide(code); float v = r.readFloat(); r.recycle(); return v; } catch (Exception e) { return Float.NaN; } }
    public int leeInt(int code) { try { Parcel r = pide(code); int v = r.readInt(); r.recycle(); return v; } catch (Exception e) { return Integer.MIN_VALUE; } }
    public String leeTexto(int code) { try { Parcel r = pide(code); String v = r.readString(); r.recycle(); return v; } catch (Exception e) { return null; } }
}
