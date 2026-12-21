package com.juanlu.leapbat;

/** Un valor que se pide al coche y cómo se convierte. */
public final class Dato {
    static final int BMS = 0x722, VCU = 0x720;
    final String clave; final int ecu, did, inicio, largo; final boolean signo; final double factor, suma, min, max;

    Dato(String clave, int ecu, int did, int inicio, int largo, boolean signo, double factor, double suma, double min, double max) {
        this.clave = clave; this.ecu = ecu; this.did = did; this.inicio = inicio; this.largo = largo;
        this.signo = signo; this.factor = factor; this.suma = suma; this.min = min; this.max = max;
    }

    private static Dato b(String c, int did, int largo, boolean s, double f, double min, double max) {
        return new Dato(c, BMS, did, 0, largo, s, f, 0, min, max);
    }

    /** Identificadores tomados del perfil C11; pendientes de confirmar en C10 y B05. */
    public static final Dato[] TODOS = {
        b("soh", 0x01F2, 2, false, .1, 1, 110),
        b("soc", 0x01F1, 2, false, .1, 0, 101),
        b("vpack", 0x01A0, 4, false, .001, 50, 1000),
        b("ipack", 0x01B2, 4, true, .001, -1500, 1500),
        b("cmax", 0x01A2, 2, false, .001, 1, 5),
        b("cmin", 0x01A1, 2, false, .001, 1, 5),
        b("cavg", 0x0200, 2, false, .001, 1, 5),
        b("ncmax", 0x01A4, 1, false, 1, 0, 255),
        b("ncmin", 0x01A3, 1, false, 1, 0, 255),
        b("socmax", 0x01EF, 2, false, .1, 0, 101),
        b("socmin", 0x01EE, 2, false, .1, 0, 101),
        b("socavg", 0x01F0, 2, false, .1, 0, 101),
        b("tmax", 0x01A6, 1, true, 1, -50, 110),
        b("tmin", 0x01A5, 1, true, 1, -50, 110),
        b("tavg", 0x0223, 1, true, 1, -50, 110),
        b("tin", 0x01A9, 1, true, 1, -50, 110),
        b("tout", 0x01AA, 1, true, 1, -50, 110),
        b("tobj", 0x0235, 1, true, 1, -50, 110),
        b("ireq", 0x01B6, 4, false, .001, 0, 1500),
        // Sin unidad confirmada: se enseña el número tal cual.
        b("erest", 0x023F, 4, false, 1, 0, 1e12),
        b("bal", 0x01C0, 1, false, 1, 0, 255),
        b("est", 0x022E, 1, false, 1, 0, 255),
        new Dato("v12", VCU, 0x0113, 0, 1, false, .1, 0, 5, 18),
        new Dato("tdcp", VCU, 0x0113, 3, 1, false, 1, -40, -40, 150),
        new Dato("tdcn", VCU, 0x0113, 4, 1, false, 1, -40, -40, 150),
    };

    /** NaN si la longitud no cuadra o el resultado no es creíble. */
    double valor(byte[] d) {
        if (inicio + largo > d.length || (ecu == BMS && d.length != largo)) return Double.NaN;
        long v = 0;
        for (int i = 0; i < largo; i++) v = v << 8 | (d[inicio + i] & 255);
        if (signo && (v & 1L << (largo * 8 - 1)) != 0) v -= 1L << (largo * 8);
        double r = v * factor + suma;
        return r < min || r > max ? Double.NaN : Math.round(r * 1000) / 1000.0;
    }
}
