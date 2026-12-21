package com.juanlu.leapbat;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;

/**
 * Lee datos de la batería desde el servicio del coche (com.leapmotor.carcontrol), que la pantalla
 * ya mantiene en vivo. SOLO LECTURA: únicamente llama a getCanData (consulta). Nunca a control().
 * Códigos (opcodes) y protocolo sacados del propio carcontrol del coche.
 */
public final class CarData {
    static final String POOL_DESC = "com.leapmotor.carcontrol.IBinderPool";
    static final String CTRL_DESC = "com.leapmotor.carcontrol.ICarControl";
    static final String PKG = "com.leapmotor.carcontrol";
    static final String ACTION = "com.leapmotor.carcontrol.services.BINDER_POOL";
    static final int QUERY_BINDER = 1, BINDER_CAR_CONTROL = 0, TRANSACTION_getCanData = 2;

    // Opcodes de la batería (de CanHeadUtils del coche).
    public static final int SOH = 6001, SOH1 = 3149, SOC = 3160, VOLT = 3130, CURR = 3131,
            CMAX = 38187, CMIN = 38188, CAVG = 38189, CMAXN = 38190, CMINN = 38191,
            CTOTAL = 38331, CINDEX = 38332, CV0 = 38333, CV1 = 38334, CV2 = 38335,
            TMAX = 3140, TMIN = 3141, TAVG = 3144, TMAXN = 3142, TMINN = 3143;

    public interface Listo { void ok(); void fallo(String motivo); }

    private final Context ctx;
    private volatile IBinder ctrl;
    private ServiceConnection conn;

    public CarData(Context c) { ctx = c; }

    public boolean conectar(final Listo l) {
        Intent i = new Intent(ACTION).setPackage(PKG);
        conn = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName n, IBinder pool) {
                Parcel d = Parcel.obtain(), r = Parcel.obtain();
                try {
                    d.writeInterfaceToken(POOL_DESC);
                    d.writeInt(BINDER_CAR_CONTROL);
                    pool.transact(QUERY_BINDER, d, r, 0);
                    r.readException();
                    ctrl = r.readStrongBinder();
                    if (ctrl != null) l.ok(); else l.fallo("queryBinder(0)=null");
                } catch (Exception e) { l.fallo(e.getClass().getSimpleName() + ": " + e.getMessage()); }
                finally { d.recycle(); r.recycle(); }
            }
            @Override public void onServiceDisconnected(ComponentName n) { ctrl = null; }
        };
        try {
            if (ctx.bindService(i, conn, Context.BIND_AUTO_CREATE)) return true;
            l.fallo("bindService=false (servicio no disponible)");
            return false;
        } catch (Exception e) { l.fallo(e.getClass().getSimpleName() + ": " + e.getMessage()); return false; }
    }

    public void cerrar() {
        try { if (conn != null) ctx.unbindService(conn); } catch (Exception e) { /* ya desconectado */ }
        conn = null; ctrl = null;
    }

    public boolean listo() { return ctrl != null; }

    /** Valor en bruto de un opcode, tal cual lo da el coche (texto). null si no hay. */
    public String dato(int opcode) {
        if (ctrl == null) return null;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(CTRL_DESC);
            d.writeInt(opcode);
            ctrl.transact(TRANSACTION_getCanData, d, r, 0);
            r.readException();
            String v = r.readString();
            return v == null || v.isEmpty() ? null : v;
        } catch (Exception e) { return null; } finally { d.recycle(); r.recycle(); }
    }

    public double num(int opcode) {
        String v = dato(opcode);
        if (v == null) return Double.NaN;
        try { return Double.parseDouble(v.trim()); } catch (NumberFormatException e) { return Double.NaN; }
    }
}
