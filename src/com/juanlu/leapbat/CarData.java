package com.juanlu.leapbat;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lee datos de la batería desde el servicio del coche (com.leapmotor.carcontrol), que la pantalla
 * ya mantiene en vivo. Usa la interfaz EXTERNA (ICarControlExternal, binder 2) tal como la usa el
 * propio SDK del coche: se conecta, REGISTRA UN LISTENER (para que el servicio empiece a volcar
 * los datos) y luego lee con getCanData. SOLO LECTURA: nunca llama a control() ni escribe nada.
 */
public final class CarData {
    static final String POOL_DESC = "com.leapmotor.carcontrol.IBinderPool";
    static final String EXT_DESC  = "com.leapmotor.carcontrol.ICarControlExternal";
    static final String CB_DESC   = "com.leapmotor.carcontrol.ICarDataCallback";
    static final String PKG = "com.leapmotor.carcontrol";
    static final String ACTION = "com.leapmotor.carcontrol.services.BINDER_POOL";
    // IBinderPool.queryBinder = txn 1; binder 2 = ICarControlExternal (externo).
    static final int QUERY_BINDER = 1, BINDER_EXTERNAL = 2;
    // ICarControlExternal: getCanData = txn 1, registerCarDataListener = txn 2.
    static final int TR_getCanData = 1, TR_register = 2;

    // Opcodes de la batería (de CanHeadUtils del coche).
    public static final int SOH = 6001, SOH1 = 3149, SOC = 3160, VOLT = 3130, CURR = 3131,
            CMAX = 38187, CMIN = 38188, CAVG = 38189, CMAXN = 38190, CMINN = 38191,
            CTOTAL = 38331, CINDEX = 38332, CV0 = 38333, CV1 = 38334, CV2 = 38335,
            TMAX = 3140, TMIN = 3141, TAVG = 3144, TMAXN = 3142, TMINN = 3143;

    public interface Listo { void ok(); void fallo(String motivo); }

    private final Context ctx;
    private volatile IBinder ext;
    private ServiceConnection conn;
    /** Valores que el coche empuja por el listener (opcode -> texto). */
    public final Map<Integer, String> empujados = new ConcurrentHashMap<Integer, String>();

    /** Receptor del listener: el servicio llama a sendCarData(opcode, valor) por aquí. */
    private final Binder callback = new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == 1) { // sendCarData(int, String)
                data.enforceInterface(CB_DESC);
                int op = data.readInt();
                String v = data.readString();
                if (v != null && !v.isEmpty()) empujados.put(op, v);
                return true; // oneway: sin respuesta
            }
            if (code == 1598968902) { if (reply != null) reply.writeString(CB_DESC); return true; }
            return super.onTransact(code, data, reply, flags);
        }
    };

    public CarData(Context c) { ctx = c; }

    public boolean conectar(final Listo l) {
        Intent i = new Intent(ACTION).setPackage(PKG);
        conn = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName n, IBinder pool) {
                try {
                    ext = queryBinder(pool, BINDER_EXTERNAL);
                    if (ext == null) { l.fallo("queryBinder(2)=null"); return; }
                    registrarListener();
                    l.ok();
                } catch (Exception e) { l.fallo(e.getClass().getSimpleName() + ": " + e.getMessage()); }
            }
            @Override public void onServiceDisconnected(ComponentName n) { ext = null; }
        };
        try {
            if (ctx.bindService(i, conn, Context.BIND_AUTO_CREATE | 64)) return true;
            l.fallo("bindService=false (servicio no disponible)");
            return false;
        } catch (Exception e) { l.fallo(e.getClass().getSimpleName() + ": " + e.getMessage()); return false; }
    }

    private IBinder queryBinder(IBinder pool, int idx) throws RemoteException {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(POOL_DESC);
            d.writeInt(idx);
            pool.transact(QUERY_BINDER, d, r, 0);
            r.readException();
            return r.readStrongBinder();
        } finally { d.recycle(); r.recycle(); }
    }

    /** Registra el callback para que el servicio empiece a enviar los datos del CAN. */
    private void registrarListener() throws RemoteException {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(EXT_DESC);
            d.writeStrongBinder(callback);
            ext.transact(TR_register, d, r, 0);
            r.readException();
        } finally { d.recycle(); r.recycle(); }
    }

    public void cerrar() {
        try { if (conn != null) ctx.unbindService(conn); } catch (Exception e) { /* ya desconectado */ }
        conn = null; ext = null;
    }

    public boolean listo() { return ext != null; }

    /** Valor en bruto de un opcode: primero lo empujado por el listener, si no, getCanData. */
    public String dato(int opcode) {
        String p = empujados.get(opcode);
        if (p != null) return p;
        if (ext == null) return null;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(EXT_DESC);
            d.writeInt(opcode);
            ext.transact(TR_getCanData, d, r, 0);
            r.readException();
            String v = r.readString();
            return v == null || v.isEmpty() ? null : v;
        } catch (Exception e) { return null; } finally { d.recycle(); r.recycle(); }
    }

    /** De dónde vino el valor: "L" listener, "G" getCanData, "-" nada. */
    public String origen(int opcode) {
        if (empujados.get(opcode) != null) return "L";
        if (ext == null) return "-";
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(EXT_DESC);
            d.writeInt(opcode);
            ext.transact(TR_getCanData, d, r, 0);
            r.readException();
            String v = r.readString();
            return (v == null || v.isEmpty()) ? "-" : "G";
        } catch (Exception e) { return "-"; } finally { d.recycle(); r.recycle(); }
    }

    public int empujadosHasta() { return empujados.size(); }
}
