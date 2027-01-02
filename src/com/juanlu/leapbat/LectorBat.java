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
    /** Abre sesion extendida (1003) + tester present en la cabecera del BMS, si este modelo lo exige (p.ej. B03X). No hace nada si no hace falta. */
    void abreSesion(Obd.Paso log);
    /** Envia un comando en bruto (AT o PID) y devuelve la respuesta cruda. Solo para el modo avanzado/terminal. */
    String comando(String cmd, int ms) throws Exception;
    /** Lee el VIN (bastidor) por el 0902 (modo 09 legislado). Devuelve null si el coche no lo da. */
    String leeVin(Obd.Paso log);
    void cerrar();
}
