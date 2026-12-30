<div align="center">

# 🔋 LeapBat-SOH

**Mira la salud y el estado de la batería de alta tensión de tu Leapmotor, celda por celda, en la propia pantalla del coche.**

4 idiomas · optimizada para la pantalla de 14,6"

![versión](https://img.shields.io/badge/versión-0.16-00b3a4) ![plataforma](https://img.shields.io/badge/Android-11%2B-3ddc84) ![estado](https://img.shields.io/badge/estado-experimental-orange)

Hecha por **Juanlu de Toledo** — [@juanludetoledo](https://youtube.com/@juanludetoledo)
YouTube · Instagram · TikTok · Facebook

</div>

---

## ¿Qué hace?

LeapBat-SOH tiene **dos modos**:

### 1) Sin adaptador (lo que da la pantalla)
Lee directamente del servicio de la pantalla, sin nada más:
- **Carga (SOC)**, **autonomía**, **potencia**, **temperatura exterior** y **modelo** del coche.

> La salud (SOH) y el detalle de las celdas **no** están disponibles por aquí: el coche no los expone en el lado Android de la pantalla. Para eso hace falta el modo OBD. 👇

### 2) Con adaptador OBD (SOH y celdas) 🔌
Con un adaptador **OBD-II Bluetooth** enchufado al coche, lee a fondo la BMS:
- **Salud de la batería (SOH)**
- **SOC** (usuario, medio, mínimo y máximo)
- **Tensión del pack** y **corriente**
- **Celda máxima, mínima y media**, con **qué número de celda** es cada una, y el **delta** (diferencia entre celdas)
- **Temperaturas**: máxima, mínima, media, entrada y salida
- **Energía restante** y **batería de 12V**

---

## 🚗 Compatibilidad del SOH (salud) por OBD

El dato de **salud real (SOH)** y el detalle de las celdas solo se pueden leer en los modelos cuya BMS responde al **modo 22** por OBD. **No todos lo permiten:**

| Modelo | SOH / celdas por OBD |
|---|---|
| **B05** | ✅ **Funciona** |
| **C10 (2024-2026 · MY24-MY26)** | ❌ **No compatible** — el coche bloquea el modo 22 |
| **B10** | ❌ **No compatible** — el coche bloquea el modo 22 |
| **B03X** | ❓ Sin probar |
| **C10 (2027 · MY27) y otros** | ❓ Sin probar |

En los modelos que bloquean el modo 22, la app **no se inventa el dato**: muestra claramente **"SOH no compatible en este coche"**. Aun así puede leer otros valores (como la temperatura) si el coche los expone.

¿Pruebas la app en un modelo "sin probar"? **¡Cuéntamelo!** Desde la app puedes enviarme el registro (pestaña OBD → Registro) y así la vamos adaptando a más Leapmotor.

---

## 🛒 Qué necesitas para el modo OBD

Un **adaptador OBD-II Bluetooth con chip ELM327**. Suelen costar **entre 15 y 50 €**. Valen tanto los **BLE (Bluetooth 4.0)** como los **clásicos**. Por ejemplo:

- **El que yo uso y recomiendo** ✅ → [adaptador OBD-II Bluetooth para híbridos y eléctricos](https://amzn.eu/d/056tth0h) (Vgate iCar Pro, BLE)
- **Vgate iCar Pro** (Bluetooth 3.0 / clásico)
- **Viecar 4.0**
- **vLinker / VCar Pro**
- Cualquier **ELM327 v1.5 Bluetooth** genérico

La app conecta tanto con adaptadores **BLE (Bluetooth 4.0 Low Energy)** como **clásicos (SPP)**, así que vale casi cualquier ELM327.

El conector **OBD-II** del Leapmotor está **abajo a la izquierda del salpicadero**.

---

## 📖 Cómo leer la batería por OBD

Enciende el coche y enchufa el ELM327 al conector **OBD-II**.

**Desde la pantalla del coche (recomendado):**
1. Abre LeapBat-SOH → pestaña **OBD**.
2. Pulsa **Buscar adaptador** (o **Conectar al último** si ya lo usaste) y elígelo de la lista — normalmente el que pone **IOS-Vlink (BLE)**.
3. Pulsa **Leer por OBD**.

Desde el coche **no hace falta contraseña ni emparejarlo** en los ajustes: el adaptador **se selecciona desde la propia app**. La primera vez te pedirá **permiso de ubicación** (Android lo exige para buscar por Bluetooth); acéptalo y vuelve a pulsar Buscar.

**Desde un móvil o tablet Android:**
Primero **empareja** el adaptador en los **ajustes de Bluetooth** del teléfono (el PIN suele ser **1234** o **0000**). Luego abre la app → **OBD** → elígelo → **Leer por OBD**. Desde el móvil obtienes **los mismos datos de batería** (SOH, celdas, pack, temperaturas, SoC); lo único que no sale en el móvil es la **autonomía, potencia y modelo**, que los da el sistema interno del coche.

> ⚠️ El adaptador solo admite **una conexión a la vez**. Para leer desde el coche, el móvil no puede estar conectado al adaptador a la vez (apaga su Bluetooth o "olvida" el adaptador en el teléfono). Y con el móvil, ponte **dentro del coche**: la señal BLE no llega bien desde fuera.

Verás el **SOH** en grande, la rejilla de **celdas** (máx/mín/media y cuál es la más floja) y el resto de datos. Debajo queda un **registro en bruto** por si algún valor hay que ajustar.

### 📶 Conexión por WiFi (en pruebas)

Además del Bluetooth, la app admite adaptadores **OBD-II WiFi (ELM327 WiFi)**. ⚠️ **Esta opción es nueva y está por probar** — si la pruebas, ¡cuéntame cómo va!

1. Enchufa el adaptador WiFi al conector **OBD-II** del coche.
2. En los **ajustes WiFi** del coche (o del móvil), conéctate a la **red del adaptador** (suele llamarse **VLINK**, **WiFi_OBDII**, **OBD2**…). Si pide contraseña, normalmente es `12345678`.
   - En el coche, los **datos 4G siguen funcionando**, así que no te quedas sin internet mientras usas la WiFi del OBD.
3. Abre LeapBat-SOH → pestaña **OBD** → **Buscar WiFi**. La app prueba sola las IP:puerto típicas (la más común es **`192.168.0.10:35000`**).
4. Si tu adaptador usa otra dirección, escríbela a mano en el campo (formato `IP:puerto`) y pulsa **Conectar**.

> El dato de salud (SOH) depende del modelo igual que por Bluetooth (ver tabla de compatibilidad). Un adaptador WiFi también admite **una conexión a la vez**.

---

## 📥 Instalar

1. Descarga el APK más reciente de la carpeta [**`/apk`**](apk).
2. Cópialo a un **pendrive USB**, pínchalo en el coche y ábrelo con el **gestor de archivos** para instalarlo.
3. Cada versión se instala **encima de la anterior** sin desinstalar nada.

## 🔄 Actualizar desde la app

En **Acerca de → Buscar actualización** la app comprueba si hay versión nueva en este repositorio y la **descarga al USB**. Luego la abres con el gestor de archivos del coche. Sin cables.

## 🌍 Idiomas

Español · English · Português · 中文

## ❤️ Apoyar el proyecto

- **Ko-fi** → [ko-fi.com/juanludetoledo](https://ko-fi.com/juanludetoledo)
- **PayPal** → [paypal.me/Juanludetoledo](https://paypal.me/Juanludetoledo)

## ⚠️ Aviso

App experimental, de uso personal y para la comunidad. Solo **lee** información; no modifica nada del coche. Úsala bajo tu propia responsabilidad.

## 🛠️ Notas técnicas

- El modo OBD habla con la BMS por la cabecera **722** (UDS servicio 0x22). Funciona en el **B05**; el **C10 2024-2026** y el **B10** **bloquean el modo 22**, así que en ellos no hay SOH real por OBD (la app lo detecta y avisa, no inventa valores). La app prueba automáticamente varias cabeceras y protocolos por si otros modelos sí responden.
- De momento el detalle de celdas es **máx/mín/media** y la celda más floja — no el voltaje de cada una de las ~90 celdas (ese identificador aún no está localizado).
- APK nativa, optimizada para 2560×1440. Todas las versiones van firmadas con la misma clave para instalarse unas sobre otras.
- La **clave de firma no está en el repositorio** y nunca lo estará.

---

<div align="center">

### LeapBat-SOH — English

Native app to read your Leapmotor's battery health **on the car's screen**. **Without any adapter** it shows dashboard data (charge, range, power, model). **With a cheap OBD-II Bluetooth adapter (ELM327, ~€15–50)** it reads **SOH, cell max/min/average, cell spread, temperatures and pack voltage** from the BMS. The adapter I use and recommend (for hybrids & EVs): [link](https://amzn.eu/d/056tth0h).

**SOH compatibility (OBD):** ✅ **B05 works** · ❌ **C10 (2024-2026)** and **B10** are **not supported** (the car blocks UDS mode 22, so there is no real SOH over OBD) · ❓ **B03X** and **C10 (2027/MY27)** untested. On cars that block mode 22 the app never makes up a value — it clearly shows **"SOH not supported on this car"**. Tested it on an untested model? Please send me the log from the app!

Use OBD mode: open the **OBD** tab → **Find adapter** (or **Connect to last**) → pick it (usually **IOS-Vlink, BLE**) → **Read via OBD**. From the **car screen** you just pick it in the app — no pairing or PIN. From a **phone/tablet**, pair the ELM327 in Bluetooth settings first (PIN 1234/0000); you get the same battery data there. The adapter allows **one connection at a time**.

**WiFi (beta, untested):** the app also supports **OBD-II WiFi (ELM327 WiFi)** adapters — this is new and **still untested**, feedback welcome. First connect the car's (or phone's) WiFi to the adapter network (**VLINK**, **WiFi_OBDII**…; password often `12345678`); the car's 4G keeps working. Then open the **OBD** tab → **Scan WiFi** (it tries the common IP:port, usually **`192.168.0.10:35000`**), or type the `IP:port` manually and tap **Connect**.

Install: download the latest APK from [`/apk`](apk), copy to a USB drive, open from the car's file manager. Support: [Ko-fi](https://ko-fi.com/juanludetoledo) · [PayPal](https://paypal.me/Juanludetoledo)

</div>
