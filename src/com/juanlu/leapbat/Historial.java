package com.juanlu.leapbat;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.BufferedReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;

/**
 * Histórico de envejecimiento del SOH, fiable y sin inventos:
 *  - Guarda SOLO lecturas reales (SOH válido). Nunca inventa.
 *  - Máx. 1 lectura por día. Un punto CONFIRMADO necesita ≥3 lecturas en ≥3 días distintos.
 *  - El punto confirmado es la MEDIANA de esas lecturas (una lectura errónea suelta no mueve la mediana).
 *  - Si las lecturas van muy dispares, no confirma: espera a tener más (señal de lectura dudosa).
 *  - Todo se guarda en el propio teléfono (filesDir). No sale de aquí. Clave = adaptador OBD.
 */
public final class Historial {
    private static final String FICH = "historial_soh.json";

    private static JSONObject carga(Context c) {
        try {
            File f = new File(c.getFilesDir(), FICH);
            if (!f.exists()) return new JSONObject();
            BufferedReader r = new BufferedReader(new FileReader(f));
            StringBuilder s = new StringBuilder(); String l;
            while ((l = r.readLine()) != null) s.append(l);
            r.close();
            return new JSONObject(s.toString());
        } catch (Exception e) { return new JSONObject(); }
    }
    private static void guarda(Context c, JSONObject o) {
        try { FileWriter w = new FileWriter(new File(c.getFilesDir(), FICH)); w.write(o.toString()); w.close(); } catch (Exception e) {}
    }
    private static String dia(long t) {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.setTimeInMillis(t);
        return cal.get(java.util.Calendar.YEAR) + "-" + cal.get(java.util.Calendar.DAY_OF_YEAR);
    }
    private static double round(double v, int d) { double p = Math.pow(10, d); return Math.round(v * p) / p; }
    private static double mediana(ArrayList<Double> xs) {
        ArrayList<Double> a = new ArrayList<>(xs); Collections.sort(a);
        int n = a.size(); if (n == 0) return Double.NaN;
        return n % 2 == 1 ? a.get(n/2) : (a.get(n/2 - 1) + a.get(n/2)) / 2.0;
    }

    /** Registra una lectura real. Devuelve true si se ha confirmado un nuevo punto del histórico. */
    public static synchronized boolean registra(Context c, String clave, String modelo, double soh, double delta, double soc) {
        if (clave == null || clave.isEmpty() || Double.isNaN(soh) || soh < 40 || soh > 100.5) return false;
        try {
            JSONObject raiz = carga(c);
            JSONObject serie = raiz.optJSONObject(clave);
            if (serie == null) { serie = new JSONObject(); serie.put("pend", new JSONArray()); serie.put("hist", new JSONArray()); }
            if (modelo != null && !modelo.isEmpty()) serie.put("modelo", modelo);
            JSONArray pend = serie.getJSONArray("pend");
            long now = System.currentTimeMillis();
            String hoy = dia(now);
            for (int i = 0; i < pend.length(); i++) if (hoy.equals(dia(pend.getJSONObject(i).getLong("t")))) { guarda(c, raiz); return false; } // ya hay lectura de hoy
            JSONObject m = new JSONObject();
            m.put("t", now); m.put("soh", round(soh, 1));
            if (!Double.isNaN(delta)) m.put("delta", round(delta, 0));
            if (!Double.isNaN(soc)) m.put("soc", round(soc, 0));
            pend.put(m);
            if (pend.length() > 8) pend.remove(0); // no acumular indefinidamente
            boolean creado = consolida(serie);
            raiz.put(clave, serie);
            guarda(c, raiz);
            return creado;
        } catch (Exception e) { return false; }
    }

    private static boolean consolida(JSONObject serie) throws Exception {
        JSONArray pend = serie.getJSONArray("pend");
        HashSet<String> dias = new HashSet<>();
        ArrayList<Double> sohs = new ArrayList<>(), dels = new ArrayList<>(), socs = new ArrayList<>();
        long tmax = 0;
        for (int i = 0; i < pend.length(); i++) {
            JSONObject m = pend.getJSONObject(i);
            dias.add(dia(m.getLong("t")));
            sohs.add(m.getDouble("soh"));
            if (m.has("delta")) dels.add(m.getDouble("delta"));
            if (m.has("soc")) socs.add(m.getDouble("soc"));
            tmax = Math.max(tmax, m.getLong("t"));
        }
        if (pend.length() < 3 || dias.size() < 3) return false;                 // ≥3 lecturas en ≥3 días distintos
        double spread = Collections.max(sohs) - Collections.min(sohs);
        if (spread > 3.0 && pend.length() < 6) return false;                     // muy dispares: espera más lecturas
        JSONObject p = new JSONObject();
        p.put("t", tmax);
        p.put("soh", round(mediana(sohs), 1));
        if (!dels.isEmpty()) p.put("delta", round(mediana(dels), 0));
        if (!socs.isEmpty()) p.put("soc", round(mediana(socs), 0));
        p.put("n", pend.length());
        serie.getJSONArray("hist").put(p);
        serie.put("pend", new JSONArray());                                      // vacía el buffer para el siguiente punto
        return true;
    }

    /** JSON para la pantalla: {modelo, hist:[{t,soh,delta,soc,n}], pendn, penddias, resumen:{...}}. */
    public static synchronized String json(Context c, String clave) {
        try {
            JSONObject raiz = carga(c);
            JSONObject serie = (clave == null) ? null : raiz.optJSONObject(clave);
            JSONObject out = new JSONObject();
            if (serie == null) { out.put("hist", new JSONArray()); out.put("pendn", 0); out.put("penddias", 0); return out.toString(); }
            JSONArray hist = serie.optJSONArray("hist"); if (hist == null) hist = new JSONArray();
            JSONArray pend = serie.optJSONArray("pend"); if (pend == null) pend = new JSONArray();
            out.put("modelo", serie.optString("modelo", ""));
            out.put("hist", hist);
            HashSet<String> d = new HashSet<>();
            for (int i = 0; i < pend.length(); i++) d.add(dia(pend.getJSONObject(i).getLong("t")));
            out.put("pendn", pend.length());
            out.put("penddias", d.size());
            if (hist.length() >= 2) {
                JSONObject a = hist.getJSONObject(0), b = hist.getJSONObject(hist.length() - 1);
                double perdido = a.getDouble("soh") - b.getDouble("soh");
                long ms = b.getLong("t") - a.getLong("t");
                double anios = ms / (365.25 * 86400000.0);
                JSONObject rs = new JSONObject();
                rs.put("desde", a.getLong("t")); rs.put("hasta", b.getLong("t"));
                rs.put("sohIni", a.getDouble("soh")); rs.put("sohFin", b.getDouble("soh"));
                rs.put("perdido", round(perdido, 1));
                rs.put("dias", Math.round(ms / 86400000.0));
                rs.put("ritmoAnual", anios > 0.08 ? round(perdido / anios, 1) : Double.NaN); // ritmo solo con ≥1 mes
                out.put("resumen", rs);
            }
            return out.toString();
        } catch (Exception e) { return "{\"hist\":[],\"pendn\":0,\"penddias\":0}"; }
    }
}
