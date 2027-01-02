package com.juanlu.leapbat;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.File;
import java.io.FileOutputStream;
import org.json.JSONObject;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final String HOST = "192.168.1.1";
    private static final int PUERTO = 30086, CADA_MS = 15000, MAX_LINEAS = 6000;

    /** Claves que pueden identificar al coche o a su dueño: nunca se leen. */
    private static final String PRIVADO = ".*(serial|vin|imei|imsi|mac|uuid|guid|token|phone|iccid|[._]sn|account|user|name_?plate|plate|address|ssid|password|key|android_id|bluetooth|location).*";

    private WebView web;
    private final ArrayDeque<String> registro = new ArrayDeque<String>();
    private Tarea tarea;
    private String informe = "";
    private volatile LectorBat vivo;          // conexión OBD abierta que se reutiliza entre lecturas
    private final Object lockObd = new Object();   // serializa el acceso al socket OBD (modo avanzado)
    private volatile boolean termParar = false;    // pide parar un barrido/lista/espía del terminal avanzado
    private volatile String histClave = "";   // adaptador OBD actual (clave del histórico de envejecimiento)
    private volatile String devVivo;              // "mac;tipo" de la conexión viva
    private volatile boolean quiereObd;           // modo despertar: seguir reintentando hasta conectar
    private volatile boolean quiereAuto;          // búsqueda automática al abrir: seguir buscando hasta detectar el OBD
    private final Object obdLock = new Object();   // serializa las operaciones OBD
    private final class Tarea extends Thread implements Lector.Salida {
        final boolean seguido;
        volatile boolean parar;
        final LeapSdk sdk = new LeapSdk(MainActivity.this);
        final CarData coche = new CarData(MainActivity.this);

        Tarea(boolean seguido) { super("lector"); this.seguido = seguido; }

        @Override public boolean parado() { return parar; }
        @Override public void linea(String s) { apuntar(s); }
        @Override public void evento(String json) { if (!parar) aJs(json); }

        void detener() {
            parar = true;
            new Thread("corte") { @Override public void run() { sdk.cerrar(); } }.start();
            interrupt();
        }

        @Override public void run() {
            try {
                do {
                    long t = System.currentTimeMillis();
                    if (!leeSdk(this)) break;
                    long espera = CADA_MS - (System.currentTimeMillis() - t);
                    if (seguido && !parar && espera > 0) Thread.sleep(espera);
                } while (seguido && !parar);
            } catch (InterruptedException e) {
                // parada pedida
            } catch (RuntimeException e) {
                apuntar("FALLO " + e);
                aJs("{\"t\":\"error\",\"c\":\"formato\"}");
            } finally {
                sdk.cerrar();
                coche.cerrar();
            }
            final Tarea yo = this;
            runOnUiThread(new Runnable() { @Override public void run() {
                if (tarea == yo) { tarea = null; getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); aJs("{\"t\":\"parado\"}"); }
            } });
        }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        aplicaTema(nocheEfectiva());
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setAllowContentAccess(false);
        web.getSettings().setTextZoom(100);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, String u) { return true; }
        });
        web.addJavascriptInterface(new Puente(), "App");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    /** Una lectura por el servicio oficial del coche. Devuelve true si se leyó algo. */
    private boolean leeSdk(final Tarea s) {
        if (s.parado()) return false;
        if (!s.sdk.listo()) {
            s.evento("{\"t\":\"estado\",\"c\":\"conectando\"}");
            final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
            final String[] motivo = {null};
            boolean ped = s.sdk.conectar(new LeapSdk.Listo() {
                @Override public void conectado() { latch.countDown(); }
                @Override public void fallo(String m) { motivo[0] = m; latch.countDown(); }
            });
            if (!ped) { s.linea("SDK bind rechazado"); s.evento("{\"t\":\"error\",\"c\":\"nosdk\"}"); return false; }
            try { if (!latch.await(6, java.util.concurrent.TimeUnit.SECONDS)) { s.evento("{\"t\":\"error\",\"c\":\"sdktimeout\"}"); return false; } }
            catch (InterruptedException e) { return false; }
            if (s.parado()) return false;
            if (!s.sdk.listo()) { s.linea("SDK fallo: " + motivo[0]); s.evento("{\"t\":\"error\",\"c\":\"nosdk\"}"); return false; }
        }
        s.evento("{\"t\":\"estado\",\"c\":\"leyendo\"}");
        LeapSdk k = s.sdk;
        vf(s, "soc", k.leeFloat(LeapSdk.SOC));
        vf(s, "auton", k.leeFloat(LeapSdk.RANGE));
        vf(s, "pot", k.leeFloat(LeapSdk.TOTAL_POWER));
        vf(s, "tamb", k.leeFloat(LeapSdk.OUT_TEMP));
        vf(s, "fuel", k.leeFloat(LeapSdk.FUEL));
        vf(s, "vel", k.leeFloat(LeapSdk.SPEED));
        vi(s, "ecar", k.leeInt(LeapSdk.CHARGE_STATE));
        vi(s, "ptipo", k.leeInt(LeapSdk.POWER_TYPE));
        vi(s, "marcha", k.leeInt(LeapSdk.GEAR));
        vt(s, "modelo", k.leeTexto(LeapSdk.MODEL));
        vt(s, "fabr", k.leeTexto(LeapSdk.MANUFACTURER));
        s.linea("SDK leído");
        leeCarData(s);
        s.evento("{\"t\":\"finsdk\"}");
        return true;
    }

    /** Intenta leer salud y celdas por el servicio carcontrol de la pantalla (sin adaptador). Experimental. */
    private void leeCarData(final Tarea s) {
        if (s.parado()) return;
        if (!s.coche.listo()) {
            final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
            final String[] motivo = {null};
            boolean ped = s.coche.conectar(new CarData.Listo() {
                @Override public void ok() { latch.countDown(); }
                @Override public void fallo(String m) { motivo[0] = m; latch.countDown(); }
            });
            if (!ped) { s.linea("CARCONTROL bind rechazado"); s.evento("{\"t\":\"cc\",\"ok\":false}"); return; }
            try { if (!latch.await(5, java.util.concurrent.TimeUnit.SECONDS)) { s.linea("CARCONTROL timeout"); s.evento("{\"t\":\"cc\",\"ok\":false}"); return; } }
            catch (InterruptedException e) { return; }
            if (s.parado()) return;
            if (!s.coche.listo()) { s.linea("CARCONTROL fallo: " + motivo[0]); s.evento("{\"t\":\"cc\",\"ok\":false}"); return; }
        }
        CarData c = s.coche;
        // Tras registrar el listener, esperamos a que el coche empuje los datos del CAN.
        for (int t = 0; t < 8 && !s.parado(); t++) {
            if (c.empujadosHasta() > 0) break;
            try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
        }
        s.linea("CARCONTROL externo: " + c.empujadosHasta() + " datos empujados por el listener");
        // Cada opcode: código, nombre, y valor en bruto tal cual lo da el coche (para calibrar).
        int[][] ops = {
            {CarData.SOH, 0}, {CarData.SOH1, 1}, {CarData.SOC, 2}, {CarData.VOLT, 3}, {CarData.CURR, 4},
            {CarData.CMAX, 5}, {CarData.CMIN, 6}, {CarData.CAVG, 7}, {CarData.CMAXN, 8}, {CarData.CMINN, 9},
            {CarData.CTOTAL, 10}, {CarData.TMAX, 11}, {CarData.TMIN, 12}, {CarData.TAVG, 13}
        };
        String[] nom = {"SOH", "SOH1", "SOC", "Tensión paquete", "Corriente", "Celda máx", "Celda mín",
            "Celda media", "Nº celda máx", "Nº celda mín", "Nº celdas", "Temp máx", "Temp mín", "Temp media"};
        StringBuilder crudo = new StringBuilder();
        int hay = 0;
        for (int j = 0; j < ops.length; j++) {
            String v = c.dato(ops[j][0]);
            String src = c.origen(ops[j][0]);
            crudo.append('[').append(src).append("] ").append(ops[j][0]).append(' ').append(nom[j])
                 .append(" = ").append(v == null ? "(vacío)" : v).append("\\n");
            if (v != null) hay++;
            s.linea("CC [" + src + "] " + ops[j][0] + " " + nom[j] + " = " + v);
        }
        s.evento("{\"t\":\"cc\",\"ok\":true,\"hay\":" + hay + ",\"crudo\":\"" + jsonEsc(crudo.toString()) + "\"}");
    }

    private void vf(Tarea s, String k, float v) { s.evento("{\"t\":\"v\",\"k\":\"" + k + "\",\"n\":" + (Float.isNaN(v) || Float.isInfinite(v) ? "null" : String.valueOf(v)) + "}"); }
    private void vi(Tarea s, String k, int v) { s.evento("{\"t\":\"v\",\"k\":\"" + k + "\",\"i\":" + (v == Integer.MIN_VALUE ? "null" : String.valueOf(v)) + "}"); }
    private void vt(Tarea s, String k, String v) { s.evento("{\"t\":\"v\",\"k\":\"" + k + "\",\"s\":" + (v == null || v.isEmpty() ? "null" : "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ") + "\"") + "}"); }

    @Override protected void onStop() {
        super.onStop();
        if (tarea != null) tarea.detener();
        // El adaptador OBD admite UNA conexión a la vez: al irnos a segundo plano lo soltamos
        // para que otra app (p. ej. la de Juanma) pueda conectarse sin estorbos.
        quiereObd = false;
        quiereAuto = false;
        cierraVivo();
    }

    /** Modo de tema elegido por el usuario: "dia", "noche" o "auto". Migra el interruptor viejo ("noche" booleano). */
    private String modoTema() {
        android.content.SharedPreferences p = getPreferences(0);
        if (p.contains("tema")) return p.getString("tema", "auto");
        // El que habia encendido la noche la conserva; el resto pasa a automatico (coge el dia/noche del coche).
        return p.getBoolean("noche", false) ? "noche" : "auto";
    }

    /** El coche (head-unit) cambia el modo noche del SISTEMA al anochecer: en "auto" seguimos eso. */
    private boolean sistemaEsNoche() {
        int m = getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        return m == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    /** Noche efectiva segun el modo elegido (auto = lo que diga el coche/sistema). */
    private boolean nocheEfectiva() {
        String t = modoTema();
        if ("noche".equals(t)) return true;
        if ("dia".equals(t)) return false;
        return sistemaEsNoche();
    }

    private void aplicaTema(boolean noche) {
        int fondo = noche ? 0xFF0F171C : 0xFFFFFFFF;
        web.setBackgroundColor(fondo);
        getWindow().setStatusBarColor(fondo);
        // 0x2000 y 0x10: iconos oscuros en las barras de estado y navegación (Android 8+).
        getWindow().setNavigationBarColor(fondo);
        getWindow().getDecorView().setSystemUiVisibility(noche ? 0 : 0x2000 | 0x10);
    }

    @Override public void onBackPressed() {
        web.evaluateJavascript("atras()",
                new android.webkit.ValueCallback<String>() {
                    @Override public void onReceiveValue(String r) { if (!"1".equals(r)) finish(); }
                });
    }

    @Override protected void onDestroy() { web.destroy(); super.onDestroy(); }

    private void aJs(final String json) {
        runOnUiThread(new Runnable() { @Override public void run() {
            if (!isDestroyed()) web.evaluateJavascript("rx(" + json + ")", null);
        } });
    }

    private void apuntar(String s) {
        synchronized (registro) {
            registro.add(new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date()) + " " + s);
            while (registro.size() > MAX_LINEAS) registro.poll();
        }
    }

    private static String redes() {
        StringBuilder s = new StringBuilder();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && !a.isLoopbackAddress())
                        s.append(n.getName()).append('=').append(a.getHostAddress()).append(' ');
        } catch (Exception e) { s.append(e); }
        return s.toString();
    }

    /** Datos del propio Android que pueden decir qué coche es. Se descartan números de serie y similares. */
    private org.json.JSONArray pistas() {
        org.json.JSONArray l = new org.json.JSONArray();
        l.put("model=" + Build.MODEL).put("product=" + Build.PRODUCT).put("device=" + Build.DEVICE);
        try {
            Process p = Runtime.getRuntime().exec("getprop");
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()));
            try {
                for (String s; (s = r.readLine()) != null && l.length() < 120; ) {
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\[(.+?)\\]: \\[(.{1,60})\\]$").matcher(s);
                    if (!m.find()) continue;
                    String k = m.group(1).toLowerCase(Locale.US);
                    if (k.matches(".*(vehicle|leap|car[._]?(type|model|config)|product|board|platform|hardware|project|variant|battery|region|build\\.display).*")
                            && !k.matches(PRIVADO))
                        l.put(k + "=" + m.group(2));
                }
            } finally { r.close(); p.destroy(); }
        } catch (IOException e) { apuntar("PISTAS " + e); }
        // Ajustes del sistema que hablen del vehículo.
        for (String t : new String[]{"global", "system", "secure"}) {
            try {
                android.database.Cursor c = getContentResolver().query(android.net.Uri.parse("content://settings/" + t),
                        new String[]{"name", "value"}, null, null, null);
                if (c == null) continue;
                try {
                    while (c.moveToNext() && l.length() < 200) {
                        String k = String.valueOf(c.getString(0)).toLowerCase(Locale.US), v = String.valueOf(c.getString(1));
                        if (v.length() > 0 && v.length() <= 60 && k.matches(".*(vehicle|leap|car[._]?(type|model|config|series)|battery_?(type|cap)).*")
                                && !k.matches(PRIVADO)) l.put(t + "." + k + "=" + v);
                    }
                } finally { c.close(); }
            } catch (RuntimeException e) { apuntar("AJUSTES " + t + " " + e.getClass().getSimpleName()); }
        }
        // Versiones de las apps de Leapmotor: cambian según el modelo.
        try {
            for (android.content.pm.PackageInfo i : getPackageManager().getInstalledPackages(0))
                if (i.packageName.contains("leap") && !i.packageName.equals(getPackageName()) && l.length() < 260)
                    l.put("app." + i.packageName + "=" + i.versionName);
        } catch (RuntimeException e) { apuntar("APPS " + e.getClass().getSimpleName()); }
        return l;
    }

    private byte[] contenido() {
        StringBuilder s = new StringBuilder("\uFEFF").append(informe)
                .append("\r\n\r\n--- DIAGNÓSTICO ---\r\n").append(new Puente().diagnostico().replace("\n", "\r\n"))
                .append("\r\n\r\n--- LOG ---\r\n").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" Android ").append(Build.VERSION.RELEASE).append("\r\n");
        synchronized (registro) { for (String l : registro) s.append(l).append("\r\n"); }
        return s.toString().getBytes(StandardCharsets.UTF_8);
    }

    private void copiaInterna(String nombre) {
        try {
            File f = new File(getExternalFilesDir(null), nombre);
            FileOutputStream o = new FileOutputStream(f);
            try { o.write(contenido()); } finally { o.close(); }
            aJs("{\"t\":\"guardado\",\"p\":\"" + f.getAbsolutePath() + "\"}");
        } catch (Exception e) { aJs("{\"t\":\"noguardado\"}"); }
    }

    private static final String[] PKS_SDK = {"com.leapmotor.autosdk.server", "com.leapmotor.system", "com.leapmotor.carcontrol", "com.leapmotor.iotdevices"};

    static final String URL_UPD = "https://raw.githubusercontent.com/juanludetoledo/LeapBat-SOH/main/update.json";
    // La API de GitHub no pasa por el CDN de 5 min de raw: así la nueva versión se ve al instante.
    static final String URL_UPD_API = "https://api.github.com/repos/juanludetoledo/LeapBat-SOH/contents/update.json";
    // Tanda de comandos del barrido avanzado: se baja del repo para poder cambiarla sin sacar APK nueva.
    static final String URL_BARRIDO = "https://raw.githubusercontent.com/juanludetoledo/LeapBat-SOH/main/barrido.txt";
    private volatile String dlUrl, dlNombre;

    @Override protected void onActivityResult(int q, int r, Intent i) {
        if (q == 71 && r == RESULT_OK && i != null && i.getData() != null && dlUrl != null) {
            final android.net.Uri tree = i.getData();
            try { getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION); } catch (Exception e) {}
            final String u = dlUrl, nom = dlNombre; dlUrl = null; dlNombre = null;
            new Thread(new Runnable() { @Override public void run() { descargaApk(tree, u, nom); } }, "descarga").start();
            return;
        }

        if (q == 70 && r == RESULT_OK && i != null && i.getData() != null) {
            final android.net.Uri tree = i.getData();
            try { getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION); } catch (Exception e) { /* opcional */ }
            new Thread(new Runnable() { @Override public void run() {
                aJs("{\"t\":\"sdk\",\"texto\":\"" + jsonEsc(exportaApks(tree)) + "\"}");
            } }, "export-sdk").start();
            return;
        }
        if (q == 72 && r == RESULT_OK && i != null && i.getData() != null) {
            final android.net.Uri src = i.getData();
            new Thread(new Runnable() { @Override public void run() {
                try {
                    java.io.File dst = ApkProvider.fichero(MainActivity.this);
                    InputStream in = getContentResolver().openInputStream(src);
                    if (in == null) throw new IOException("no se pudo abrir el archivo");
                    java.io.FileOutputStream out = new java.io.FileOutputStream(dst);
                    try { byte[] b = new byte[8192]; int c; while ((c = in.read(b)) > 0) out.write(b, 0, c); }
                    finally { out.close(); in.close(); }
                    lanzaInstalador();
                } catch (Exception e) {
                    aJs("{\"t\":\"insterr\",\"m\":\"" + jsonEsc(e.getMessage() != null ? e.getMessage() : "No se pudo leer el archivo") + "\"}");
                }
            } }, "copiaapk").start();
            return;
        }
        if (q != 1 || r != RESULT_OK || i == null || i.getData() == null) return;
        try {
            OutputStream o = getContentResolver().openOutputStream(i.getData());
            if (o == null) throw new IOException();
            try {
                java.io.InputStream n = openFileInput("informe.txt");
                try { byte[] b = new byte[8192]; int c; while ((c = n.read(b)) > 0) o.write(b, 0, c); } finally { n.close(); }
            } finally { o.close(); }
            aJs("{\"t\":\"guardado\",\"p\":\"\"}");
        } catch (Exception e) { aJs("{\"t\":\"noguardado\"}"); }
    }

    /** Descarga el APK nuevo desde el repo y lo guarda en la carpeta elegida (USB). */
    private void descargaApk(android.net.Uri tree, String url, String nombre) {
        try {
            android.net.Uri parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree));
            android.net.Uri doc = android.provider.DocumentsContract.createDocument(getContentResolver(), parent, "application/vnd.android.package-archive", nombre);
            if (doc == null) throw new IOException("no se pudo crear el fichero en el USB");
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setInstanceFollowRedirects(true); c.setConnectTimeout(15000); c.setReadTimeout(30000);
            c.connect();
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            InputStream in = c.getInputStream();
            try {
                OutputStream o = getContentResolver().openOutputStream(doc);
                try { byte[] b = new byte[65536]; long n = 0; int rd; while ((rd = in.read(b)) > 0) { o.write(b, 0, rd); n += rd; }
                    aJs("{\"t\":\"updok\",\"nombre\":\"" + jsonEsc(nombre) + "\",\"kb\":" + (n / 1024) + "}"); }
                finally { o.close(); }
            } finally { in.close(); c.disconnect(); }
        } catch (Exception e) {
            aJs("{\"t\":\"upderr\",\"m\":\"" + jsonEsc(e.getClass().getSimpleName() + (e.getMessage()!=null?": "+e.getMessage():"")) + "\"}");
        }
    }

    /** Copia los APK de los servicios del coche a la carpeta elegida (USB). Solo lee ficheros ya instalados. */
    private String exportaApks(android.net.Uri tree) {
        StringBuilder s = new StringBuilder();
        android.net.Uri parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree));
        for (String pk : PKS_SDK) {
            try {
                String src = getPackageManager().getApplicationInfo(pk, 0).sourceDir;
                android.net.Uri doc = android.provider.DocumentsContract.createDocument(getContentResolver(), parent, "application/vnd.android.package-archive", pk + ".apk");
                if (doc == null) throw new IOException("no se pudo crear el fichero");
                InputStream in = new java.io.FileInputStream(src);
                try {
                    OutputStream o = getContentResolver().openOutputStream(doc);
                    try { byte[] b = new byte[65536]; long n = 0; int rd; while ((rd = in.read(b)) > 0) { o.write(b, 0, rd); n += rd; }
                        s.append(pk).append("  →  ").append(n / 1024).append(" KB OK\n"); }
                    finally { o.close(); }
                } finally { in.close(); }
            } catch (Exception e) {
                s.append(pk).append("  →  ").append(e.getClass().getSimpleName()).append(e.getMessage() != null ? ": " + e.getMessage() : "").append('\n');
            }
        }
        s.append("\nGuardado en el USB. Copia esos ficheros y pásamelos.");
        return s.toString();
    }

    private static String jsonEsc(String t) {
        return t.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "");
    }

    private void lanzaInstalador() {
        runOnUiThread(new Runnable() { @Override public void run() {
            try {
                boolean puede = true;
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    try { puede = (Boolean) android.content.pm.PackageManager.class
                            .getMethod("canRequestPackageInstalls").invoke(getPackageManager()); }
                    catch (Exception e) { puede = true; }
                }
                if (!puede) {
                    aJs("{\"t\":\"instperm\"}");
                    try {
                        startActivity(new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES",
                                android.net.Uri.parse("package:" + getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Exception e) { /* algunos equipos no tienen esa pantalla */ }
                    return;
                }
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(ApkProvider.uri(), "application/vnd.android.package-archive");
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                aJs("{\"t\":\"instok\"}");
            } catch (Exception e) {
                aJs("{\"t\":\"insterr\",\"m\":\"" + jsonEsc(e.getMessage() != null ? e.getMessage() : "No se pudo abrir el instalador") + "\"}");
            }
        } });
    }

    /** Cierra la conexión OBD viva, si la hay. */
    private void cierraVivo() {
        try { if (vivo != null) vivo.cerrar(); } catch (Exception e) {}
        vivo = null; devVivo = null;
    }

    /** Abre los ajustes de Bluetooth del sistema para emparejar un adaptador Classic con su PIN. */
    private void abreAjustes() {
        runOnUiThread(new Runnable() { @Override public void run() {
            try { startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)); } catch (Exception e) {}
        } });
    }

    /** Lee todos los parámetros de la batería por la conexión dada. */
    private void leeTodo(LectorBat o, Obd.Paso log, int[] hay) {
        o.autodetecta(log);   // detecta el BMS del modelo y adapta la cabecera (una vez por conexión)
        o.abreSesion(log);    // si el modelo lo exige (B03X), abre sesion extendida 1003 + tester present antes de leer
        int i = 0;
        java.util.HashMap<String,Double> vals = new java.util.HashMap<>();
        for (Obd.P p : Obd.PARAMS) {
            if (i++ % 6 == 0) o.testerPresent();
            double v = o.lee(p, log);
            emiteObd(p.clave, v, hay);
            double vv = validaObd(p.clave, v);
            if (!Double.isNaN(vv)) vals.put(p.clave, vv);
        }
        // --- EXTRAS B03X (aviso foro aleman; ADITIVO: no toca el perfil B05/C10). Solo si el modo 22 respondio, para no ralentizar el C10. ---
        boolean hayM22 = vals.get("soh") != null || vals.get("socUser") != null || vals.get("cvMax") != null;
        if (hayM22) {
            // El B03X pone la tension de pack en A0 (el B05 la tiene en FE). Solo si FE no dio pack; filtrado por rango plausible.
            if (vals.get("vpack") == null) {
                double va0 = o.lee(new Obd.P("vpack", "2201A0", 3, 0, false, 1, 1000, "V"), log);
                if (!Double.isNaN(validaObd("vpack", va0))) { emiteObd("vpack", va0, hay); vals.put("vpack", va0); }
            }
            // A3/A4 (n. de celda min/max) y 023F (energia): se LEEN y quedan en el log (captura en crudo). No se muestran con escala adivinada.
            o.lee(new Obd.P("celMinN", "2201A3", 2, 0, false, 1, 1, ""), log);
            o.lee(new Obd.P("celMaxN", "2201A4", 2, 0, false, 1, 1, ""), log);
            o.lee(new Obd.P("enerKwh", "22023F", 2, 0, false, 1, 1, ""), log);
        }
        double[] leg = o.leeLegislado(log);
        // El 015B NO es un SOH fiable (salvo el B05 por modo 22, que ya va en "soh"): no lo mostramos como SOH.
        emiteObd("tambObd", leg[1], hay);
        // Nivel de bateria (SoC) por el PID estandar 015B (A*100/255): dato REAL del coche, el mismo que lee cualquier OBD.
        // Sirve sobre todo en C10/B10 (que capan el modo 22): al menos se ve el nivel de bateria desde el movil, sin SOH ni celdas.
        if (leg.length > 2) emiteObd("socObd", leg[2], hay);
        // Batería 12V por el PID estándar 0142 (voltaje del módulo): dato REAL en todos los modelos, también en el C10/B10 que capan el modo 22.
        if (leg.length > 3 && vals.get("v12") == null) emiteObd("v12", leg[3], hay);
        // VIN (bastidor) por el 0902: dato REAL del coche. Identifica el coche desde el movil. Si no lo da, no se muestra.
        try { String vin = o.leeVin(log); if (vin != null && vin.length() >= 11) { aJs("{\"t\":\"obd\",\"k\":\"vin\",\"v\":\"" + jsonEsc(vin) + "\"}"); hay[0]++; } } catch (Exception e) {}
        // Histórico de envejecimiento: SOLO si hay SOH real. Nunca inventa (ver Historial.java).
        Double soh = vals.get("soh");
        if (soh != null) {
            Double cvMax = vals.get("cvMax"), cvMin = vals.get("cvMin"), soc = vals.get("socUser");
            double delta = (cvMax != null && cvMin != null) ? (cvMax - cvMin) * 1000.0 : Double.NaN;
            try {
                boolean nuevo = Historial.registra(this, histClave, "", soh, delta, soc == null ? Double.NaN : soc);
                if (nuevo) aJs("{\"t\":\"histnuevo\"}");
            } catch (Exception e) {}
        }
    }

    /** Clave del histórico: el adaptador de esta sesión, o el último guardado. */
    private String claveHist() {
        if (histClave != null && !histClave.isEmpty()) return histClave;
        String u = getPreferences(0).getString("ultObd", "");
        int k = u.indexOf(';');
        return k > 0 ? u.substring(0, k) : u;
    }

    private void emiteObd(String clave, double v, int[] hay) {
        v = validaObd(clave, v);
        if (Double.isNaN(v)) aJs("{\"t\":\"obd\",\"k\":\"" + clave + "\",\"v\":null}");
        else { hay[0]++; aJs("{\"t\":\"obd\",\"k\":\"" + clave + "\",\"v\":" + v + "}"); }
    }

    /** Filtro anti-invento: descarta valores fuera de rango físico. Si el dato no es creíble para ESTE coche
     *  (p.ej. el 015B en un B10 da un SOH imposible), devuelve NaN para que la pantalla muestre "—" en vez de inventar. */
    private double validaObd(String clave, double v) {
        if (Double.isNaN(v)) return v;
        if (("soh".equals(clave) || "sohLeg".equals(clave)) && (v < 40 || v > 105)) return Double.NaN;        // SOH real nunca > 100%
        if ("tambObd".equals(clave) && (v <= -40 || v > 80)) return Double.NaN;                               // -40 = sin dato
        if (("tMax".equals(clave) || "tMin".equals(clave) || "tAvg".equals(clave)) && (v <= -40 || v > 90)) return Double.NaN;
        if (("socUser".equals(clave) || "socAvg".equals(clave) || "socMin".equals(clave) || "socMax".equals(clave) || "socObd".equals(clave)) && (v < 0 || v > 100)) return Double.NaN;
        if (("cvMax".equals(clave) || "cvMin".equals(clave) || "cvAvg".equals(clave)) && (v < 1.0 || v > 5.0)) return Double.NaN;
        if ("vpack".equals(clave) && (v < 50 || v > 1000)) return Double.NaN;
        if ("v12".equals(clave) && (v < 5 || v > 16)) return Double.NaN;            // batería 12V plausible
        return v;
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == 90 && res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            aJs("{\"t\":\"blepok\"}");
        } else if (code == 90) {
            aJs("{\"t\":\"blepno\"}");
        }
    }

    private final class Puente {
        @JavascriptInterface public void leer(final boolean seguido) {
            runOnUiThread(new Runnable() { @Override public void run() {
                if (tarea != null) return;
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                tarea = new Tarea(seguido);
                tarea.start();
            } });
        }

        @JavascriptInterface public void parar() {
            runOnUiThread(new Runnable() { @Override public void run() { if (tarea != null) tarea.detener(); } });
        }

        @JavascriptInterface public void exportar(final String texto) {
            runOnUiThread(new Runnable() { @Override public void run() {
                informe = texto;
                try {
                    FileOutputStream t = openFileOutput("informe.txt", 0);
                    try { t.write(contenido()); } finally { t.close(); }
                } catch (IOException e) { aJs("{\"t\":\"noguardado\"}"); return; }
                String nombre = "LeapBat-SOH-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt";
                try {
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain")
                            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, nombre), 1);
                } catch (ActivityNotFoundException e) { copiaInterna(nombre); }
            } });
        }

        /** Lo último del registro, para poder fotografiarlo en la pantalla del coche. */
        @JavascriptInterface public String registro() {
            StringBuilder s = new StringBuilder();
            synchronized (registro) {
                int salta = registro.size() - 80;
                for (String l : registro) if (salta-- <= 0) s.append(l).append('\n');
            }
            return s.toString();
        }

        @JavascriptInterface public String sistema() {
            org.json.JSONObject j = new org.json.JSONObject();
            try {
                android.content.pm.PackageInfo p = getPackageManager().getPackageInfo(getPackageName(), 0);
                j.put("version", p.versionName).put("codigo", p.versionCode).put("paquete", p.packageName)
                        .put("equipo", Build.MANUFACTURER + " " + Build.MODEL)
                        .put("android", Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("Chrome/([0-9.]+)")
                        .matcher(android.webkit.WebSettings.getDefaultUserAgent(MainActivity.this));
                j.put("pistas", pistas());
                j.put("webview", m.find() ? m.group(1) : "-");
            } catch (Exception e) { apuntar("SISTEMA " + e); }
            return j.toString();
        }

        /** Solo abre los dos enlaces de apoyo; la página no puede pedir otra dirección. */
        @JavascriptInterface public void abrir(String cual) {
            final String u = "kofi".equals(cual) ? "https://ko-fi.com/juanludetoledo"
                    : "paypal".equals(cual) ? "https://paypal.me/Juanludetoledo" : null;
            if (u == null) return;
            runOnUiThread(new Runnable() { @Override public void run() {
                try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(u))); }
                catch (RuntimeException e) { aJs("{\"t\":\"sinnavegador\"}"); }
            } });
        }

        /** Radiografía de la red interna del coche. Todo es solo lectura: nada se escribe ni se modifica. */
        @JavascriptInterface public String diagnostico() {
            StringBuilder s = new StringBuilder();
            s.append("== DIAGNÓSTICO DE CONEXIÓN ==\n");
            s.append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" · Android ").append(Build.VERSION.RELEASE).append('\n');
            s.append("\n-- Interfaces de red --\n").append(redes()).append('\n');
            s.append("\n-- Puerta por defecto --\n").append(leeArchivo("/proc/net/route", true)).append('\n');
            s.append("\n-- Vecinos (ARP) --\n").append(leeArchivo("/proc/net/arp", false)).append('\n');
            s.append("\n-- Canal del hipervisor --\n").append(hab()).append('\n');
            s.append("\n-- Pruebas de puerto (gateway diagnóstico) --\n");
            for (String ip : new String[]{"192.168.1.1", "198.18.0.1", "198.18.36.1", "10.11.12.1"})
                s.append(ip).append(":30086  ").append(puerto(ip, 30086)).append('\n');
            s.append("192.168.1.1:30087  ").append(puerto("192.168.1.1", 30087)).append('\n');
            s.append("\n-- Config del gateway CAN (ficheros del sistema, solo lectura) --\n");
            for (String ru : new String[]{"/system/etc/gateway/netcfg_lpGwiviCan.xml",
                    "/product/etc/ipconfig/ipSourcefile.txt", "/product/etc/ipconfig/ipSourcefile_dev.txt",
                    "/product/etc/ipconfig/ipSourcefile_pre.txt", "/product/etc/ipconfig/ipSourcefile_test.txt",
                    "/vendor/etc/gpfspath_oem_config.xml"}) {
                String c = volcado(ru, 1800);
                s.append(">> ").append(ru).append('\n').append(c).append('\n');
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d{1,3}(?:\\.\\d{1,3}){3}(?::\\d{2,5})?|port[\"'=> :]*\\d{2,5}").matcher(c);
                StringBuilder d = new StringBuilder();
                while (m.find()) d.append(m.group()).append(' ');
                if (d.length() > 0) s.append("   direcciones: ").append(d).append('\n');
            }
            s.append("\n-- Servicios de datos del coche (la vía que usa Qonecta) --\n");
            for (String pk : new String[]{"com.leapmotor.autosdk.server", "com.leapmotor.carcontrol", "com.leapmotor.system", "com.leapmotor.iotdevices"})
                s.append(pk).append(": ").append(versionDe(pk)).append('\n');
            s.append("\n-- Pistas del sistema --\n");
            org.json.JSONArray p = pistas();
            for (int i = 0; i < p.length(); i++) s.append(p.optString(i)).append('\n');
            return s.toString();
        }

        /** Intenta abrir el puerto 2,5 s. No envía ni recibe datos: solo mira si está abierto, cerrado o sin respuesta. */
        private String puerto(String ip, int p) {
            long t = android.os.SystemClock.elapsedRealtime();
            java.net.Socket so = new java.net.Socket();
            try {
                so.connect(new java.net.InetSocketAddress(ip, p), 2500);
                so.close();
                return "ABIERTO (" + (android.os.SystemClock.elapsedRealtime() - t) + " ms)";
            } catch (java.net.SocketTimeoutException e) {
                return "SIN RESPUESTA (no hay nadie en esa dirección)";
            } catch (java.io.IOException e) {
                String m = String.valueOf(e.getMessage());
                return (m.contains("ECONNREFUSED") || m.contains("refused") ? "CERRADO (puerta rechaza)"
                        : m.contains("ENETUNREACH") || m.contains("EHOSTUNREACH") || m.contains("unreachable") ? "SIN RUTA"
                        : "ERROR: " + e.getClass().getSimpleName()) + " (" + (android.os.SystemClock.elapsedRealtime() - t) + " ms)";
            }
        }

        /** /dev/hab: solo comprueba si existe y con qué permisos. No lo abre. */
        private String hab() {
            java.io.File f = new java.io.File("/dev/hab");
            if (!f.exists()) return "/dev/hab no existe (quizá no es una pantalla virtualizada, o el nombre cambia)";
            return "/dev/hab existe · leer=" + f.canRead() + " escribir=" + f.canWrite();
        }

        /** Primeros maxBytes de un fichero de texto del sistema. Solo lectura. */
        private String volcado(String ruta, int maxBytes) {
            java.io.File f = new java.io.File(ruta);
            if (!f.exists()) return "(no existe)";
            if (!f.canRead()) return "(existe pero no legible; mode protegido)";
            try {
                java.io.FileInputStream in = new java.io.FileInputStream(f);
                try {
                    byte[] b = new byte[maxBytes]; int n = 0, r;
                    while (n < maxBytes && (r = in.read(b, n, maxBytes - n)) > 0) n += r;
                    String t = new String(b, 0, n, java.nio.charset.StandardCharsets.UTF_8).replaceAll("[\\x00-\\x08\\x0e-\\x1f]", "");
                    return t + (f.length() > maxBytes ? "\n… (" + f.length() + " B en total)" : "");
                } finally { in.close(); }
            } catch (java.io.IOException e) { return "(error: " + e.getClass().getSimpleName() + ")"; }
        }

        private String versionDe(String pk) {
            try { return "instalado v" + getPackageManager().getPackageInfo(pk, 0).versionName; }
            catch (Exception e) { return "no está"; }
        }

        private String leeArchivo(String ruta, boolean soloDefecto) {
            StringBuilder s = new StringBuilder();
            try {
                java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(ruta));
                try {
                    int n = 0;
                    for (String l; (l = r.readLine()) != null && n < 40; ) {
                        if (soloDefecto && !l.startsWith("Iface") && !l.contains("\t00000000\t")) continue;
                        s.append(l.replaceAll("\\s+", " ")).append('\n'); n++;
                    }
                } finally { r.close(); }
            } catch (java.io.IOException e) { s.append("(no accesible: ").append(e.getClass().getSimpleName()).append(")"); }
            return s.length() == 0 ? "(vacío)" : s.toString();
        }

        /** Copia al USB los APK de los servicios oficiales del coche, para poder estudiar su interfaz. Solo copia ficheros ya instalados. */
        /** Abre el selector de carpeta para que el usuario elija el USB; la copia se hace al elegirla. */
        @JavascriptInterface public void exportarSdk() {
            runOnUiThread(new Runnable() { @Override public void run() {
                try {
                    startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION), 70);
                } catch (ActivityNotFoundException e) { aJs("{\"t\":\"sdk\",\"texto\":\"No hay selector de carpetas en este sistema.\"}"); }
            } });
        }

        /** Consulta el repo si hay una versión más nueva. */
        @JavascriptInterface public void buscaActualiza() {
            new Thread(new Runnable() { @Override public void run() {
                try {
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(URL_UPD_API).openConnection();
                    c.setInstanceFollowRedirects(true); c.setConnectTimeout(12000); c.setReadTimeout(12000);
                    c.setUseCaches(false);
                    c.setRequestProperty("Accept", "application/vnd.github.raw");
                    c.setRequestProperty("User-Agent", "LeapBat-SOH");
                    c.setRequestProperty("Cache-Control", "no-cache");
                    if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
                    java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(c.getInputStream(), "UTF-8"));
                    StringBuilder sb = new StringBuilder(); String ln; while ((ln = br.readLine()) != null) sb.append(ln).append('\n'); br.close(); c.disconnect();
                    JSONObject j = new JSONObject(sb.toString());
                    int vc = j.optInt("codigo", 0); String vn = j.optString("version", "?"); String apk = j.optString("apk", "");
                    JSONObject notas = j.optJSONObject("notas");
                    int mia = getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
                    boolean hay = vc > mia;
                    JSONObject o = new JSONObject();
                    o.put("t", "upd").put("hay", hay).put("vc", vc).put("vn", vn).put("apk", apk).put("mia", mia);
                    if (notas != null) o.put("notas", notas);
                    aJs(o.toString());
                } catch (Exception e) {
                    aJs("{\"t\":\"upderr\",\"busca\":true,\"m\":\"" + jsonEsc(e.getClass().getSimpleName() + (e.getMessage()!=null?": "+e.getMessage():"")) + "\"}");
                }
            } }, "busca-upd").start();
        }

        /** Elige la carpeta del USB y descarga ahí el APK nuevo. */
        @JavascriptInterface public void descargaActualiza(String url, String nombre) {
            dlUrl = url; dlNombre = nombre;
            runOnUiThread(new Runnable() { @Override public void run() {
                try {
                    startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION), 71);
                } catch (ActivityNotFoundException e) { aJs("{\"t\":\"upderr\",\"m\":\"No hay selector de carpetas.\"}"); }
            } });
        }

        /** Lista de adaptadores Bluetooth emparejados (JSON). */
        @JavascriptInterface public String dispositivosBt() { return Obd.emparejados(); }

        /** Descubre adaptadores Bluetooth Classic cercanos, aunque no estén emparejados. */
        @JavascriptInterface public void buscaClassic() {
            if (!permisosBtOk(90)) { aJs("{\"t\":\"blepem\"}"); return; }
            if (necesitaUbic()) aJs("{\"t\":\"faltaubic\"}");
            new Thread(new Runnable() { @Override public void run() {
                aJs("{\"t\":\"sppest\"}");
                Obd.descubrir(MainActivity.this, 12000, new Obd.Encontrado() {
                    @Override public void dispositivo(String n, String m) {
                        aJs("{\"t\":\"spp\",\"n\":\"" + jsonEsc(n) + "\",\"m\":\"" + m + "\"}");
                    }
                });
                aJs("{\"t\":\"sppfin\"}");
            } }, "spp-scan").start();
        }

        /** Abre los ajustes de Bluetooth del sistema (para emparejar un Classic con su PIN). */
        @JavascriptInterface public void abreAjustesBt() { abreAjustes(); }

        private boolean permisoBtConcedido() {
            if (android.os.Build.VERSION.SDK_INT < 23) return true;
            if (android.os.Build.VERSION.SDK_INT >= 31)
                return checkSelfPermission("android.permission.BLUETOOTH_SCAN") == android.content.pm.PackageManager.PERMISSION_GRANTED
                        && checkSelfPermission("android.permission.BLUETOOTH_CONNECT") == android.content.pm.PackageManager.PERMISSION_GRANTED;
            return checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        }

        /** En Android <12, buscar por Bluetooth EXIGE permiso de Ubicación Y que la Ubicación esté activada.
         *  Si falta, el escaneo no encuentra nada y se queda "Buscando…" sin avisar. Esto lo detecta para avisar claro. */
        private boolean necesitaUbic() {
            if (android.os.Build.VERSION.SDK_INT >= 31) return false;
            boolean perm = checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED;
            return !perm || !ubicacionActiva();
        }
        private boolean ubicacionActiva() {
            try {
                android.location.LocationManager lm = (android.location.LocationManager) getSystemService(LOCATION_SERVICE);
                if (lm == null) return true;
                return lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)
                        || lm.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER);
            } catch (Exception e) { return true; }
        }
        /** Abre los ajustes de Ubicación del sistema (para activarla). */
        @JavascriptInterface public void abreUbicacion() {
            try { startActivity(new Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
            catch (Exception e) { abreAjustes(); }
        }

        private boolean esNombreObd(String s) {
            if (s == null) return false;
            String u = s.toUpperCase();
            return u.equals("V-LINK") || u.contains("OBD") || u.contains("ELM") || u.contains("VLINK")
                    || u.contains("VGATE") || u.contains("VIECAR") || u.contains("ICAR") || u.contains("H100") || u.contains("KONNWEI")
                    || u.contains("LELINK") || u.contains("OBDLINK") || u.contains("VEEPEAK") || u.contains("VPECKER")
                    || u.contains("BAFX") || u.contains("PLX") || u.contains("CARISTA") || u.contains("ANCEL")
                    || u.contains("AUTOPHIX") || u.contains("NEXAS") || u.contains("SCANTOOL") || u.contains("KW9") || u.contains("CAN OBD");
        }

        /** Al abrir la app: busca el OBD y, si lo detecta, conecta y lee solo. Sigue intentándolo hasta encontrarlo,
         *  y si hay VARIOS con nombre compatible, deja que el usuario elija el suyo (por si hay otro cacharro cerca). */
        @JavascriptInterface public void autoConecta() {
            if (!permisoBtConcedido()) return;   // sin permiso concedido no molestamos al abrir
            // RÁPIDO: si recordamos el último adaptador, conectamos directo a ESE (leeObd lo despierta con reintentos).
            String u = getPreferences(0).getString("ultObd", "");
            if (u != null && u.length() > 0) {
                String[] p = u.split(";");
                if (p.length > 0 && p[0].length() > 0) {
                    String tipo = (p.length > 1 && p[1].length() > 0) ? p[1] : "ble";
                    String nombre = (p.length > 2 && p[2].length() > 0) ? p[2] : p[0];
                    aJs("{\"t\":\"autofound\",\"m\":\"" + p[0] + "\",\"n\":\"" + jsonEsc(nombre) + "\",\"tipo\":\"" + tipo + "\",\"g\":true}");
                    return;
                }
            }
            autoBuscaOtros();   // no hay recordado: escanear y elegir/seleccionar
        }

        /** Busca adaptadores OBD (sin usar el guardado): si hay uno conecta, si hay varios deja elegir, si no reintenta. */
        @JavascriptInterface public void autoBuscaOtros() {
            if (!permisoBtConcedido()) return;
            if (quiereAuto) return;
            quiereAuto = true;
            new Thread(new Runnable() { @Override public void run() {
                boolean lanzado = false;
                try {
                    aJs("{\"t\":\"autobuscando\"}");
                    if (necesitaUbic()) aJs("{\"t\":\"faltaubic\"}");
                    int intento = 0;
                    while (quiereAuto && vivo == null) {
                        intento++;
                        final java.util.LinkedHashMap<String, String> enc = new java.util.LinkedHashMap<String, String>();
                        ObdBle.escanear(MainActivity.this, 7000, new ObdBle.Encontrado() {
                            @Override public void dispositivo(String n, String m) { if (!enc.containsKey(m)) enc.put(m, n); }
                        });
                        if (!quiereAuto || vivo != null) break;
                        java.util.ArrayList<String[]> cand = new java.util.ArrayList<String[]>();   // {mac, nombre, tipo}
                        for (java.util.Map.Entry<String, String> e : enc.entrySet()) if (esNombreObd(e.getValue())) cand.add(new String[]{e.getKey(), e.getValue(), "ble"});
                        if (cand.isEmpty()) {   // por BLE no hay: probamos BLUETOOTH CLÁSICO (muchos vLinker/Vgate van en clásico en Android)
                            final java.util.LinkedHashMap<String, String> encC = new java.util.LinkedHashMap<String, String>();
                            Obd.descubrir(MainActivity.this, 6000, new Obd.Encontrado() {
                                @Override public void dispositivo(String n, String m) { if (!encC.containsKey(m)) encC.put(m, n); }
                            });
                            if (!quiereAuto || vivo != null) break;
                            for (java.util.Map.Entry<String, String> e : encC.entrySet()) if (esNombreObd(e.getValue())) cand.add(new String[]{e.getKey(), e.getValue(), "spp"});
                        }
                        if (cand.size() == 1) {
                            String[] c = cand.get(0); quiereAuto = false; lanzado = true;
                            aJs("{\"t\":\"autofound\",\"m\":\"" + c[0] + "\",\"n\":\"" + jsonEsc(c[1]) + "\",\"tipo\":\"" + c[2] + "\"}");
                            break;
                        }
                        if (cand.size() > 1) {   // varios: que elija el usuario
                            StringBuilder js = new StringBuilder("{\"t\":\"autovarios\",\"lista\":[");
                            for (int i = 0; i < cand.size(); i++) { String[] c = cand.get(i); if (i > 0) js.append(','); js.append("{\"m\":\"").append(c[0]).append("\",\"n\":\"").append(jsonEsc(c[1])).append("\",\"tipo\":\"").append(c[2]).append("\"}"); }
                            js.append("]}"); quiereAuto = false; lanzado = true; aJs(js.toString()); break;
                        }
                        aJs("{\"t\":\"autoreintento\",\"n\":" + intento + "}");
                        for (int s = 0; s < 4 && quiereAuto && vivo == null; s++) Thread.sleep(1000);
                    }
                } catch (Exception e) { /* fin */ }
                if (!lanzado && vivo == null) aJs("{\"t\":\"autofin\"}");
            } }, "auto-con").start();
        }

        /** Para la búsqueda automática (sin desconectar lo ya conectado). */
        @JavascriptInterface public void paraAuto() { quiereAuto = false; }

        /** Abre el correo ya rellenado a Juanlu con el registro dentro (el usuario solo toca Enviar). */
        @JavascriptInterface public void enviaRegistro(final String t) {
            runOnUiThread(new Runnable() { @Override public void run() {
                try {
                    Intent i = new Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:"))
                            .putExtra(Intent.EXTRA_EMAIL, new String[]{"juanludetoledo@gmail.com"})
                            .putExtra(Intent.EXTRA_SUBJECT, "Registro LeapBat-SOH (" + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + ")")
                            .putExtra(Intent.EXTRA_TEXT, t);
                    if (i.resolveActivity(getPackageManager()) != null) {
                        startActivity(Intent.createChooser(i, "Enviar registro a Juanlu").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } else {
                        // En el coche no suele haber correo: avisamos de mandarlo por foto.
                        aJs("{\"t\":\"sinmail\"}");
                    }
                } catch (Exception e) { aJs("{\"t\":\"sinmail\"}"); }
            } });
        }

        /** Comparte un texto (el registro) por WhatsApp, correo, etc. */
        @JavascriptInterface public void comparteTexto(final String t) {
            runOnUiThread(new Runnable() { @Override public void run() {
                try {
                    Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, "Registro LeapBat-SOH")
                            .putExtra(Intent.EXTRA_TEXT, t);
                    startActivity(Intent.createChooser(i, "Compartir registro").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception e) {
                    try {
                        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("LeapBat", t));
                    } catch (Exception e2) {}
                }
            } });
        }

        // ================= MODO AVANZADO / TERMINAL (solo administrador) =================

        /** Ejecuta una lista de comandos (uno por línea) en la conexión viva y manda cada respuesta a la web. */
        @JavascriptInterface public void terminalLista(final String texto) {
            termParar = false;
            new Thread(new Runnable() { @Override public void run() {
                LectorBat o = vivo;
                if (o == null) { aJs("{\"t\":\"term\",\"cmd\":\"\",\"resp\":\"" + jsonEsc("\u2014 SIN CONEXION: conectate antes en la pestana OBD \u2014") + "\"}"); aJs("{\"t\":\"termfin\",\"n\":0}"); return; }
                String[] ls = texto.split("\\r?\\n");
                int n = 0;
                for (String ln : ls) {
                    if (termParar) break;
                    String c = ln.trim();
                    if (c.isEmpty() || c.startsWith("#") || c.startsWith("//")) continue;
                    String r; long t0 = System.currentTimeMillis();
                    try { synchronized (lockObd) { r = o.comando(c, 6000); } }
                    catch (Exception e) { r = "ERROR: " + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()); }
                    long ms = System.currentTimeMillis() - t0;
                    aJs("{\"t\":\"term\",\"cmd\":\"" + jsonEsc(c) + "\",\"resp\":\"" + jsonEsc(r) + "\",\"ms\":" + ms + "}");
                    n++;
                }
                aJs("{\"t\":\"termfin\",\"n\":" + n + "}");
            } }).start();
        }

        /** Modo espía: escucha pasiva del bus (ATMA) por rondas, para capturar lo que piden el Autel u otros. */
        @JavascriptInterface public void terminalEspia(final int segundos, final String protocolo) {
            termParar = false;
            new Thread(new Runnable() { @Override public void run() {
                LectorBat o = vivo;
                if (o == null) { aJs("{\"t\":\"term\",\"cmd\":\"\",\"resp\":\"" + jsonEsc("\u2014 SIN CONEXION: conectate antes en la pestana OBD \u2014") + "\"}"); aJs("{\"t\":\"termfin\",\"n\":0}"); return; }
                String sp = (protocolo == null || protocolo.isEmpty()) ? "ATSP6" : protocolo;
                String[] prep = { "ATE0", "ATL0", "ATS1", "ATH1", "ATCAF0", sp };
                try {
                    synchronized (lockObd) {
                        for (String p : prep) { if (termParar) break; String r = o.comando(p, 3000); aJs("{\"t\":\"term\",\"cmd\":\"" + jsonEsc(p) + "\",\"resp\":\"" + jsonEsc(r) + "\"}"); }
                        int total = Math.max(1, segundos), chunk = 5;
                        for (int done = 0; done < total && !termParar; done += chunk) {
                            int w = Math.min(chunk, total - done) * 1000;
                            String r; try { r = o.comando("ATMA", w + 1500); } catch (Exception e) { r = "ERROR: " + e.getMessage(); }
                            aJs("{\"t\":\"term\",\"cmd\":\"ATMA +" + (done + chunk) + "s\",\"resp\":\"" + jsonEsc(r) + "\"}");
                            try { o.comando("ATI", 900); } catch (Exception e) {} // corta el monitor
                        }
                    }
                } catch (Exception e) { aJs("{\"t\":\"term\",\"cmd\":\"\",\"resp\":\"" + jsonEsc("ERROR: " + e.getMessage()) + "\"}"); }
                aJs("{\"t\":\"termfin\",\"n\":0}");
            } }).start();
        }

        @JavascriptInterface public void terminalParar() { termParar = true; }

        /** Baja del repo la última tanda de comandos del barrido (para añadir pruebas sin sacar APK nueva). */
        @JavascriptInterface public String barridoRemoto() {
            try {
                // Rompe-caché: GitHub/CDN cachea el raw; con ?cb=<tiempo> y no-cache forzamos bajar SIEMPRE la última versión.
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(URL_BARRIDO + "?cb=" + System.currentTimeMillis()).openConnection();
                c.setInstanceFollowRedirects(true); c.setConnectTimeout(12000); c.setReadTimeout(20000);
                c.setUseCaches(false); c.setRequestProperty("Cache-Control", "no-cache"); c.setRequestProperty("Pragma", "no-cache");
                c.connect();
                if (c.getResponseCode() != 200) return "";
                java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(c.getInputStream(), "UTF-8"));
                StringBuilder s = new StringBuilder(); String ln; while ((ln = br.readLine()) != null) s.append(ln).append("\n");
                br.close(); c.disconnect();
                return s.toString();
            } catch (Exception e) { return ""; }
        }

        /** Sube el log a un pastebin (paste.rs) y devuelve la URL corta, para compartirlo desde el coche sin apps. */
        @JavascriptInterface public String subeLog(final String texto) {
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL("https://paste.rs/").openConnection();
                c.setRequestMethod("POST"); c.setDoOutput(true);
                c.setConnectTimeout(12000); c.setReadTimeout(20000);
                c.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
                OutputStream o = c.getOutputStream(); o.write(texto.getBytes("UTF-8")); o.flush(); o.close();
                int code = c.getResponseCode();
                java.io.InputStream is = (code >= 200 && code < 300) ? c.getInputStream() : c.getErrorStream();
                java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(is, "UTF-8"));
                StringBuilder s = new StringBuilder(); String ln; while ((ln = br.readLine()) != null) s.append(ln);
                br.close(); c.disconnect();
                String url = s.toString().trim();
                return url.startsWith("http") ? url : "";
            } catch (Exception e) { return ""; }
        }

        /** Escanea adaptadores BLE cercanos (pide permiso de ubicación si hace falta). */
        /** Permisos para escanear/conectar Bluetooth: en Android 12+ son SCAN/CONNECT (dispositivos cercanos); antes, ubicación. Pide los que falten. */
        private boolean permisosBtOk(int code) {
            if (android.os.Build.VERSION.SDK_INT < 23) return true;
            java.util.ArrayList<String> faltan = new java.util.ArrayList<String>();
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                if (checkSelfPermission("android.permission.BLUETOOTH_SCAN") != android.content.pm.PackageManager.PERMISSION_GRANTED) faltan.add("android.permission.BLUETOOTH_SCAN");
                if (checkSelfPermission("android.permission.BLUETOOTH_CONNECT") != android.content.pm.PackageManager.PERMISSION_GRANTED) faltan.add("android.permission.BLUETOOTH_CONNECT");
            } else {
                if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) faltan.add(android.Manifest.permission.ACCESS_FINE_LOCATION);
            }
            if (faltan.isEmpty()) return true;
            final String[] arr = faltan.toArray(new String[0]);
            runOnUiThread(new Runnable() { @Override public void run() { try { requestPermissions(arr, code); } catch (Exception e) {} } });
            return false;
        }

        @JavascriptInterface public void buscaBle() {
            if (!permisosBtOk(90)) { aJs("{\"t\":\"blepem\"}"); return; }
            if (necesitaUbic()) aJs("{\"t\":\"faltaubic\"}");
            new Thread(new Runnable() { @Override public void run() {
                aJs("{\"t\":\"bleest\",\"c\":\"buscando\"}");
                ObdBle.escanear(MainActivity.this, 12000, new ObdBle.Encontrado() {
                    @Override public void dispositivo(String n, String m) {
                        aJs("{\"t\":\"ble\",\"n\":\"" + jsonEsc(n) + "\",\"m\":\"" + m + "\"}");
                    }
                });
                aJs("{\"t\":\"blefin\"}");
            } }, "ble-scan").start();
        }

        /** Lee la batería por el adaptador OBD-Bluetooth (tipo "ble" o "spp"). */
        private LectorBat creaLector(String tipo) {
            if ("ble".equals(tipo)) return new ObdBle(MainActivity.this);
            if ("wifi".equals(tipo)) return new ObdWifi();
            return new Obd();
        }

        /** Busca un adaptador OBD WiFi en las IP:puerto típicas (el WiFi del coche/móvil debe estar ya en la red del OBD). */
        @JavascriptInterface public void buscaWifi() {
            new Thread(new Runnable() { @Override public void run() {
                aJs("{\"t\":\"wifiest\"}");
                String found = ObdWifi.buscar(new Obd.Paso() { @Override public void linea(String s) {
                    aJs("{\"t\":\"obdlog\",\"l\":\"" + jsonEsc(s) + "\"}");
                } });
                if (found != null) aJs("{\"t\":\"wifi\",\"ip\":\"" + jsonEsc(found) + "\"}");
                aJs("{\"t\":\"wififin\",\"ok\":" + (found != null) + "}");
            } }, "wifi-scan").start();
        }

        @JavascriptInterface public void leeObd(final String mac, final String tipo) {
            quiereObd = true; quiereAuto = false;   // ya hay un dispositivo elegido: paramos la búsqueda automática
            histClave = mac == null ? "" : mac;     // clave del histórico = este adaptador OBD
            new Thread(new Runnable() { @Override public void run() { synchronized (obdLock) {
                final int[] hay = {0};
                final Obd.Paso log = new Obd.Paso() { @Override public void linea(String s) {
                    aJs("{\"t\":\"obdlog\",\"l\":\"" + jsonEsc(s) + "\"}");
                } };
                try {
                    String clave = mac + ";" + tipo;
                    boolean reusar = clave.equals(devVivo) && vivo != null;
                    if (!reusar) {
                        cierraVivo();
                        // Modo despertar: sigue reintentando hasta conectar o hasta que el usuario pulse Parar.
                        int intento = 0;
                        while (quiereObd && vivo == null && intento < 6) {
                            intento++;
                            aJs("{\"t\":\"obdintento\",\"n\":" + intento + "}");
                            try {
                                LectorBat o = creaLector(tipo);
                                o.conectar(mac, log);
                                vivo = o; devVivo = clave;
                            } catch (Obd.NecesitaEmparejar pe) {
                                cierraVivo(); quiereObd = false; abreAjustes();
                                aJs("{\"t\":\"obdpair\",\"m\":\"" + jsonEsc(pe.getMessage()) + "\"}");
                                return;
                            } catch (Exception e) { cierraVivo(); }
                            if (vivo != null || !quiereObd) break;
                            // RESCATE POR CLÁSICO: muchos Vgate/vLinker se anuncian mejor por Bluetooth clásico que por BLE.
                            // Si la BLE no engancha en un par de intentos, buscamos el MISMO adaptador por clásico, lo
                            // conectamos y lo RECORDAMOS, para que la próxima vez entre directo y rápido.
                            if ("ble".equals(tipo) && intento >= 2) {
                                try {
                                    if (log != null) log.linea("La BLE no responde; probando por Bluetooth cl\u00e1sico\u2026");
                                    final java.util.LinkedHashMap<String, String> encC = new java.util.LinkedHashMap<String, String>();
                                    Obd.descubrir(MainActivity.this, 5000, new Obd.Encontrado() {
                                        @Override public void dispositivo(String n, String m) { if (!encC.containsKey(m)) encC.put(m, n); }
                                    });
                                    for (java.util.Map.Entry<String, String> e : encC.entrySet()) {
                                        if (!quiereObd || vivo != null) break;
                                        if (!esNombreObd(e.getValue())) continue;
                                        try {
                                            LectorBat oc = creaLector("spp");
                                            oc.conectar(e.getKey(), log);
                                            vivo = oc; devVivo = e.getKey() + ";spp";
                                            ponUltObd(e.getKey() + ";spp;" + e.getValue());
                                            if (log != null) log.linea("Conectado por cl\u00e1sico: " + e.getValue());
                                        } catch (Obd.NecesitaEmparejar pe) {
                                            cierraVivo(); quiereObd = false; abreAjustes();
                                            aJs("{\"t\":\"obdpair\",\"m\":\"" + jsonEsc(pe.getMessage()) + "\"}");
                                            return;
                                        } catch (Exception e2) { cierraVivo(); }
                                    }
                                } catch (Exception ex) {}
                                if (vivo != null) break;
                            }
                            for (int s = 0; s < 1 && quiereObd; s++) Thread.sleep(1000);
                        }
                        if (vivo == null) { aJs("{\"t\":\"obdcancel\",\"parado\":" + (!quiereObd) + "}"); return; }
                    }
                    aJs("{\"t\":\"obdestado\",\"c\":\"leyendo\"}");
                    try {
                        leeTodo(vivo, log, hay);
                        if (hay[0] == 0 && reusar) throw new Exception("reconectar"); // conexión reutilizada caída
                    } catch (Exception lec) {
                        cierraVivo();
                        if (log != null) log.linea("Reconectando\u2026");
                        aJs("{\"t\":\"obdestado\",\"c\":\"conectando\"}");
                        LectorBat o = creaLector(tipo);
                        o.conectar(mac, log);
                        vivo = o; devVivo = clave;
                        hay[0] = 0;
                        aJs("{\"t\":\"obdestado\",\"c\":\"leyendo\"}");
                        leeTodo(vivo, log, hay);
                    }
                    aJs("{\"t\":\"obdfin\",\"hay\":" + hay[0] + ",\"vivo\":true}");
                } catch (Exception e) {
                    cierraVivo();
                    aJs("{\"t\":\"obderr\",\"m\":\"" + jsonEsc(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()) + "\"}");
                } finally { quiereObd = false; }
            } } }, "obd").start();
        }

        /** Corta el modo despertar (deja de reintentar). */
        @JavascriptInterface public void paraObd() { quiereObd = false; quiereAuto = false; }

        /** Cierra la conexión OBD abierta (para liberar el adaptador). */
        @JavascriptInterface public void desconectaObd() {
            quiereObd = false;
            new Thread(new Runnable() { @Override public void run() { synchronized (obdLock) {
                cierraVivo();
                aJs("{\"t\":\"obddesc\"}");
            } } }, "desc").start();
        }

        /** Escanea DIDs candidatos para localizar el array completo de celdas (log en pantalla). */
        @JavascriptInterface public void escaneaCeldas(final String mac, final String tipo) {
            new Thread(new Runnable() { @Override public void run() {
                final Obd.Paso log = new Obd.Paso() { @Override public void linea(String s) {
                    aJs("{\"t\":\"obdlog\",\"l\":\"" + jsonEsc(s) + "\"}");
                } };
                synchronized (obdLock) {
                try {
                    String clave = mac + ";" + tipo;
                    if (!(clave.equals(devVivo) && vivo != null)) {
                        cierraVivo();
                        aJs("{\"t\":\"obdestado\",\"c\":\"conectando\"}");
                        LectorBat o = creaLector(tipo);
                        o.conectar(mac, log);
                        vivo = o; devVivo = clave;
                    }
                    aJs("{\"t\":\"obdestado\",\"c\":\"leyendo\"}");
                    vivo.escaneaCeldas(log);
                    aJs("{\"t\":\"obdscanfin\"}");
                } catch (Exception e) {
                    cierraVivo();
                    aJs("{\"t\":\"obderr\",\"m\":\"" + jsonEsc(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()) + "\"}");
                }
                }
            } }, "scan").start();
        }

        /** Descarga la nueva versión a la caché y lanza el instalador de Android (sin USB). */
        /** Abre el explorador de archivos para elegir un APK y lo instala (método Vivaldi, pero dentro de la app). */
        @JavascriptInterface public void elegirApk() {
            runOnUiThread(new Runnable() { @Override public void run() {
                try {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                    i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/vnd.android.package-archive", "application/octet-stream"});
                    startActivityForResult(i, 72);
                } catch (Exception e) {
                    try { startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 72); }
                    catch (Exception e2) { aJs("{\"t\":\"insterr\",\"m\":\"" + jsonEsc("No hay explorador de archivos en este equipo") + "\"}"); }
                }
            } });
        }

        @JavascriptInterface public void instalaActualiza(final String url) {
            new Thread(new Runnable() { @Override public void run() {
                try {
                    aJs("{\"t\":\"instest\",\"c\":\"bajando\"}");
                    java.io.File f = ApkProvider.fichero(MainActivity.this);
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                    c.setInstanceFollowRedirects(true); c.setConnectTimeout(15000); c.setReadTimeout(30000); c.connect();
                    if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
                    InputStream in = c.getInputStream();
                    try {
                        OutputStream o = new java.io.FileOutputStream(f);
                        try { byte[] b = new byte[65536]; int rd; while ((rd = in.read(b)) > 0) o.write(b, 0, rd); }
                        finally { o.close(); }
                    } finally { in.close(); c.disconnect(); }
                    lanzaInstalador();
                } catch (Exception e) {
                    aJs("{\"t\":\"insterr\",\"m\":\"" + jsonEsc(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()) + "\"}");
                }
            } }, "instala").start();
        }

        @JavascriptInterface public boolean tema() { return getPreferences(0).getBoolean("noche", false); }

        @JavascriptInterface public void ponTema(final boolean noche) {
            getPreferences(0).edit().putBoolean("noche", noche).apply();
            runOnUiThread(new Runnable() { @Override public void run() { aplicaTema(noche); } });
        }

        /** Modo de tema elegido: "dia" / "noche" / "auto". */
        @JavascriptInterface public String temaModo() { return modoTema(); }

        /** Noche efectiva ahora mismo (resuelve "auto" con el dia/noche del coche). Para que la web pinte bien. */
        @JavascriptInterface public boolean nocheActiva() { return nocheEfectiva(); }

        @JavascriptInterface public void ponTemaModo(final String modo) {
            String m = ("dia".equals(modo) || "noche".equals(modo)) ? modo : "auto";
            getPreferences(0).edit().putString("tema", m).apply();
            runOnUiThread(new Runnable() { @Override public void run() { aplicaTema(nocheEfectiva()); } });
        }

        @JavascriptInterface public String ultObd() { return getPreferences(0).getString("ultObd", ""); }
        @JavascriptInterface public void ponUltObd(String s) { getPreferences(0).edit().putString("ultObd", s).apply(); }
        /** Histórico de envejecimiento del SOH para el adaptador actual (o el último usado). */
        @JavascriptInterface public String historialJson() { return Historial.json(MainActivity.this, claveHist()); }
        @JavascriptInterface public String coche() { return getPreferences(0).getString("coche", ""); }

        @JavascriptInterface public void ponCoche(String c) { getPreferences(0).edit().putString("coche", c).apply(); }

        @JavascriptInterface public String idioma() {
            return getPreferences(0).getString("idioma", Locale.getDefault().getLanguage());
        }

        @JavascriptInterface public void ponIdioma(String i) { getPreferences(0).edit().putString("idioma", i).apply(); }
    }
}
