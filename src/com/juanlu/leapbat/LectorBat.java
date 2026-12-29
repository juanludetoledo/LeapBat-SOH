package com.juanlu.leapbat;

/** Lector de batería completo (SPP o BLE). Permite mantener la conexión viva y reutilizarla. */
public interface LectorBat {
    void conectar(String mac, Obd.Paso log) throws Exception;
    double lee(Obd.P p, Obd.Paso log);
    void testerPresent();
    double[] leeLegislado(Obd.Paso log);
    void escaneaCeldas(Obd.Paso log);
    /** Detecta la cabecera del BMS de este coche y adapta las lecturas (se hace una vez por conexión). */
    void autodetecta(Obd.Paso log);
    void cerrar();
}
