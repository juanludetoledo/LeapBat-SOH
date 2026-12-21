package com.juanlu.leapbat;

import java.io.EOFException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.Map;

/** Una vuelta completa: pide los datos y después escucha las celdas. */
public final class Lector {
    public interface Salida extends Pasarela.Registro, Pasarela.Control { void evento(String json); }

    private volatile Pasarela activa;
    private boolean identificado;

    public void cortar() { Pasarela p = activa; if (p != null) p.cerrar(); }

    /** Pregunta a las centralitas qué coche es (identificadores UDS estándar, solo lectura). Si falla, no pasa nada. */
    private void identificar(Pasarela p, Salida s) {
        String b = "";
        StringBuilder n = new StringBuilder();
        try {
            for (int ecu : new int[]{Dato.VCU, Dato.BMS, 0x736}) {
                if (s.parado()) return;
                if (b.isEmpty()) b = p.bastidor8(ecu);
                Pasarela.Respuesta r = p.leer(ecu, 0xF197, 700);
                String t = r == null || r.nrc >= 0 ? "" : Pasarela.texto(r.datos);
                if (!t.isEmpty()) n.append(n.length() > 0 ? "," : "").append('"').append(t).append('"');
            }
            identificado = true;
        } catch (IOException e) { s.linea("ID " + e); }
        s.linea("COCHE bastidor=" + b + "... centralitas=" + n);
        s.evento("{\"t\":\"coche\",\"b\":\"" + b + "\",\"n\":[" + n + "]}");
    }

    /** Devuelve true si se leyó al menos un dato o una celda. */
    public boolean vuelta(String host, int puerto, Salida s) {
        Celdas celdas = new Celdas();
        int ok = 0, sinResp = 0, i = 0, reint = 0, mudos = 0;
        int leido = -1;
        Pasarela.Respuesta r = null;
        Pasarela p = null;
        try {
            while (true) {
                try {
                    if (p == null) {
                        s.evento("{\"t\":\"estado\",\"c\":\"conectando\"}");
                        p = new Pasarela(s, celdas);
                        activa = p;
                        if (s.parado()) return false;
                        p.conectar(host, puerto);
                        s.evento("{\"t\":\"estado\",\"c\":\"leyendo\"}");
                    }
                    while (i < Dato.TODOS.length && !s.parado()) {
                        Dato d = Dato.TODOS[i];
                        int cual = d.ecu << 16 | d.did;
                        if (cual != leido) { r = p.leer(d.ecu, d.did, 1200); leido = cual; }
                        i++;
                        if (r == null) {
                            sinResp++;
                            s.evento("{\"t\":\"v\",\"k\":\"" + d.clave + "\",\"e\":\"mudo\"}");
                            // Si nadie contesta a los primeros, no hacemos esperar medio minuto.
                            if (++mudos >= 5 && ok == 0) i = Dato.TODOS.length;
                            continue;
                        }
                        if (r.nrc >= 0) {
                            sinResp++;
                            s.evento("{\"t\":\"v\",\"k\":\"" + d.clave + "\",\"e\":\"nrc\",\"x\":\"" + Integer.toHexString(r.nrc).toUpperCase() + "\"}");
                            continue;
                        }
                        ok++;
                        double v = d.valor(r.datos);
                        s.evento("{\"t\":\"v\",\"k\":\"" + d.clave + "\",\"n\":" + (Double.isNaN(v) ? "null" : String.valueOf(v))
                                + ",\"x\":\"" + Pasarela.hex(r.datos) + "\"}");
                    }
                    if (s.parado()) return ok > 0;
                    s.evento("{\"t\":\"estado\",\"c\":\"celdas\"}");
                    p.escuchar(12000, s);
                    break;
                } catch (IOException e) {
                    p.cerrar(); 
                    if (s.parado()) return ok > 0;
                    s.linea("ERROR " + e);
                    boolean corte = e instanceof EOFException
                            || (e instanceof SocketException && !(e instanceof ConnectException) && !(e instanceof NoRouteToHostException));
                    if (corte && reint < 4) {
                        reint++; p = null;
                        try { Thread.sleep(300); } catch (InterruptedException x) { return ok > 0; }
                        continue;
                    }
                    if (ok == 0 && celdas.total() == 0) {
                        String c = e instanceof SocketTimeoutException || e instanceof NoRouteToHostException ? "sinruta"
                                : e instanceof ConnectException ? (String.valueOf(e.getMessage()).contains("ECONNREFUSED")
                                        || String.valueOf(e.getMessage()).contains("refused") ? "rechazada" : "sinruta")
                                : corte ? "cortada" : "formato";
                        s.evento("{\"t\":\"error\",\"c\":\"" + c + "\"}");
                        return false;
                    }
                    break;
                }
            }
            if (celdas.total() > 0) s.evento(celdas.json());
            if (!identificado && ok > 0 && !s.parado()) identificar(p, s);
            StringBuilder ids = new StringBuilder("IDS ");
            for (Map.Entry<Integer, Integer> e : p.vistos.entrySet())
                ids.append(Integer.toHexString(e.getKey()).toUpperCase()).append('x').append(e.getValue()).append(' ');
            s.linea(ids.toString());
            if (ok == 0 && celdas.total() == 0) {
                s.evento("{\"t\":\"error\",\"c\":\"mudo\"}");
                return false;
            }
            s.evento("{\"t\":\"fin\",\"ok\":" + ok + ",\"mal\":" + sinResp + ",\"nc\":" + celdas.total() + "}");
            return true;
        } finally {
            if (p != null) p.cerrar();
            activa = null;
        }
    }
}
