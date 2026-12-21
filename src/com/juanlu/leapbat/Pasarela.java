package com.juanlu.leapbat;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;

/**
 * Cliente de la pasarela CAN del coche. SOLO LECTURA: lo único que sabe enviar es
 * el servicio UDS 0x22 (leer dato) y el control de flujo necesario para respuestas largas.
 */
public final class Pasarela {
    public interface Registro { void linea(String s); }

    public static final class Respuesta {
        public final int id, nrc;
        public final byte[] datos;
        Respuesta(int id, int nrc, byte[] datos) { this.id = id; this.nrc = nrc; this.datos = datos; }
    }

    private static final class Trama {
        final int id; final byte[] d;
        Trama(int id, byte[] d) { this.id = id; this.d = d; }
    }

    private final Socket socket = new Socket();
    private final Registro reg;
    private final Celdas celdas;
    private InputStream in;
    private byte[] buf = new byte[4096];
    private int len;
    /** Mientras se lee el bastidor no se apuntan las respuestas: es un dato personal. */
    private boolean reservado;
    private final ArrayDeque<Trama> cola = new ArrayDeque<Trama>();
    /** Identificadores CAN vistos y cuántas veces: sirve para adaptar la app a otros modelos. */
    public final Map<Integer, Integer> vistos = new TreeMap<Integer, Integer>();

    public Pasarela(Registro reg, Celdas celdas) { this.reg = reg; this.celdas = celdas; }

    public void conectar(String host, int puerto) throws IOException {
        socket.connect(new InetSocketAddress(host, puerto), 2500);
        socket.setTcpNoDelay(true);
        in = socket.getInputStream();
        reg.linea("CONECTADO " + socket.getLocalAddress().getHostAddress() + " -> " + host + ":" + puerto);
    }

    public void cerrar() { try { socket.close(); } catch (IOException e) { /* ya cerrado */ } }

    private void enviar(int id, byte[] d) throws IOException {
        byte[] p = new byte[24];
        p[0] = 1; p[1] = (byte) 0xFE; p[2] = 1; p[3] = (byte) 0x80; p[4] = 16;
        p[8] = (byte) id; p[9] = (byte) (id >> 8);
        p[12] = 8;
        System.arraycopy(d, 0, p, 13, 8);
        reg.linea("TX " + Integer.toHexString(id).toUpperCase() + " " + hex(d));
        socket.getOutputStream().write(p);
        socket.getOutputStream().flush();
    }

    /** Siguiente trama CAN, o null si se agota el tiempo. Un corte a mitad de paquete no pierde datos. */
    private Trama siguiente(long fin) throws IOException {
        while (true) {
            Trama t = cola.poll();
            if (t != null) return t;
            if (extraer()) continue;
            long queda = (fin - System.nanoTime()) / 1000000L;
            if (queda <= 0) return null;
            socket.setSoTimeout((int) Math.max(1, queda));
            int r;
            try { r = in.read(buf, len, buf.length - len); }
            catch (SocketTimeoutException e) { return null; }
            if (r < 0) throw new EOFException("pasarela cerrada");
            len += r;
        }
    }

    private boolean extraer() throws IOException {
        if (len < 8) return false;
        long n = u32(buf, 4);
        if (buf[0] != 1 || (buf[1] & 255) != 0xFE || buf[2] != 2 || (buf[3] & 255) != 0x80
                || n < 16 || n > 2048 || n % 16 != 0)
            throw new IOException("formato " + hex(Arrays.copyOf(buf, Math.min(len, 16))));
        int tot = 8 + (int) n;
        if (len < tot) return false;
        for (int o = 8; o < tot; o += 16) {
            int id = (int) u32(buf, o), dlc = buf[o + 4] & 255;
            if (dlc > 8) continue;
            byte[] d = Arrays.copyOfRange(buf, o + 5, o + 5 + dlc);
            Integer c = vistos.get(id);
            if (c != null || vistos.size() < 600) vistos.put(id, c == null ? 1 : c + 1);
            if (id == Celdas.ID) celdas.aceptar(d);
            else if (id >= 0x700 && id <= 0x7FF) {
                if (!reservado) reg.linea("RX " + Integer.toHexString(id).toUpperCase() + " " + hex(d));
                cola.add(new Trama(id, d));
            }
        }
        System.arraycopy(buf, tot, buf, 0, len - tot);
        len -= tot;
        return true;
    }

    /** Primeros 8 caracteres del bastidor (marca y modelo). El resto, que identifica a cada coche, se descarta aquí. */
    public String bastidor8(int ecu) throws IOException {
        reservado = true;
        try {
            Respuesta r = leer(ecu, 0xF190, 700);
            String t = r == null || r.nrc >= 0 ? "" : texto(r.datos);
            return t.length() == 17 ? t.substring(0, 8) : "";
        } finally { reservado = false; }
    }

    public static String texto(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) if (x >= 32 && x < 127 && x != '"' && x != '\\' && x != '<') s.append((char) x);
        return s.toString().trim();
    }

    /** Lee un dato (DID). null = no ha contestado a tiempo. */
    public Respuesta leer(int peticion, int did, int ms) throws IOException {
        enviar(peticion, new byte[]{3, 0x22, (byte) (did >> 8), (byte) did,
                (byte) 0xBB, (byte) 0xBB, (byte) 0xBB, (byte) 0xBB});
        long fin = System.nanoTime() + ms * 1000000L;
        byte[] largo = null;
        int origen = -1, puesto = 0, sec = 1;
        Trama t;
        while ((t = siguiente(fin)) != null) {
            byte[] d = t.d;
            if (t.id == peticion || d.length < 1) continue;
            int tipo = (d[0] & 255) >> 4;
            if (tipo == 0) {
                int n = d[0] & 15;
                if (n < 3 || n > 7 || n + 1 > d.length) continue;
                byte[] u = Arrays.copyOfRange(d, 1, n + 1);
                if ((u[0] & 255) == 0x7F && u[1] == 0x22 && t.id == peticion + 8) {
                    if ((u[2] & 255) == 0x78) { fin = System.nanoTime() + 3000L * 1000000L; continue; }
                    return new Respuesta(t.id, u[2] & 255, new byte[0]);
                }
                if (esDe(u, did)) return new Respuesta(t.id, -1, Arrays.copyOfRange(u, 3, n));
            } else if (tipo == 1 && d.length == 8 && largo == null) {
                int n = (d[0] & 15) << 8 | (d[1] & 255);
                if (n < 8 || !esDe(Arrays.copyOfRange(d, 2, 8), did)) continue;
                largo = new byte[n]; origen = t.id;
                System.arraycopy(d, 2, largo, 0, 6); puesto = 6;
                enviar(peticion, new byte[]{0x30, 0, 0, (byte) 0xBB, (byte) 0xBB, (byte) 0xBB, (byte) 0xBB, (byte) 0xBB});
            } else if (tipo == 2 && largo != null && t.id == origen) {
                if ((d[0] & 15) != sec) throw new IOException("formato: secuencia ISO-TP");
                sec = (sec + 1) & 15;
                int c = Math.min(d.length - 1, largo.length - puesto);
                System.arraycopy(d, 1, largo, puesto, c); puesto += c;
                if (puesto == largo.length) return new Respuesta(origen, -1, Arrays.copyOfRange(largo, 3, puesto));
            }
        }
        return null;
    }

    /** Solo escucha, sin enviar nada, hasta tener todas las celdas o agotar el tiempo. */
    public void escuchar(int ms, Control ctl) throws IOException {
        long fin = System.nanoTime() + ms * 1000000L;
        while (!celdas.completa() && !ctl.parado() && System.nanoTime() < fin)
            siguiente(Math.min(fin, System.nanoTime() + 200000000L));
    }

    public interface Control { boolean parado(); }

    private static boolean esDe(byte[] u, int did) {
        return u[0] == 0x62 && (u[1] & 255) == did >> 8 && (u[2] & 255) == (did & 255);
    }

    private static long u32(byte[] b, int o) {
        return (b[o] & 255L) | (b[o + 1] & 255L) << 8 | (b[o + 2] & 255L) << 16 | (b[o + 3] & 255L) << 24;
    }

    public static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(Character.forDigit((x & 255) >> 4, 16)).append(Character.forDigit(x & 15, 16));
        return s.toString().toUpperCase();
    }
}
