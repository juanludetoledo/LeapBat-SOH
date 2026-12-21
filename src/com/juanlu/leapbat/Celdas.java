package com.juanlu.leapbat;

/** Reconstruye la tabla de celdas que la batería emite sola en la trama CAN 0x613 (3 celdas por trama). */
public final class Celdas {
    public static final int ID = 0x613;
    private int total;
    private int[] mv;
    private boolean[] marca;
    private boolean[] visto;

    /** Devuelve true cuando ya se han recibido todas las celdas. */
    public boolean aceptar(byte[] d) {
        if (d.length != 8) return false;
        int n = d[0] & 255, base = (d[1] & 255) * 3;
        if (n < 1 || n > 250 || base >= n) return false;
        int[] w = new int[3];
        for (int i = 0; i < 3 && base + i < n; i++) {
            w[i] = (d[2 + i * 2] & 255) | (d[3 + i * 2] & 255) << 8;
            if ((w[i] & 0xC000) != 0 || (w[i] & 0x1FFF) > 5000) return false;
        }
        if (n != total) {
            total = n; mv = new int[n]; marca = new boolean[n]; visto = new boolean[n];
        }
        for (int i = 0; i < 3 && base + i < n; i++) {
            mv[base + i] = w[i] & 0x1FFF;
            marca[base + i] = (w[i] & 0x2000) != 0;
            visto[base + i] = true;
        }
        return completa();
    }

    public boolean completa() {
        if (total == 0) return false;
        for (int i = 0; i < total; i++) if (!visto[i]) return false;
        return true;
    }

    public void reiniciar() { total = 0; }

    public String json() {
        StringBuilder a = new StringBuilder("{\"t\":\"celdas\",\"v\":["), b = new StringBuilder();
        for (int i = 0; i < total; i++) {
            if (i > 0) { a.append(','); b.append(','); }
            a.append(visto[i] ? String.valueOf(mv[i]) : "null");
            b.append(marca[i] ? 1 : 0);
        }
        return a.append("],\"m\":[").append(b).append("]}").toString();
    }

    public int total() { return total; }
}
