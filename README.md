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

## 🛒 Qué necesitas para el modo OBD

Un **adaptador OBD-II Bluetooth con chip ELM327** (Bluetooth clásico, no solo BLE). Son baratos (unos **10–15 €**). Valen, por ejemplo:

- **Vgate iCar Pro BLE 4.0** ✅ (el recomendado y probado con esta app)
- **Vgate iCar Pro** (Bluetooth 3.0 / clásico)
- **Viecar 4.0**
- **vLinker / VCar Pro**
- Cualquier **ELM327 v1.5 Bluetooth** genérico

La app conecta tanto con adaptadores **BLE (Bluetooth 4.0 Low Energy)** como **clásicos (SPP)**, así que vale casi cualquier ELM327.

El conector **OBD-II** del Leapmotor está **abajo a la izquierda del salpicadero**.

---

## 📖 Cómo leer la batería por OBD

1. **Empareja** el adaptador: enciende el coche, enchufa el ELM327 al OBD y, en los **ajustes de Bluetooth** (del coche o del móvil/tablet donde uses la app), empareja el adaptador. El PIN suele ser **1234** o **0000**.
2. Abre LeapBat-SOH y ve a la pestaña **OBD**.
3. Pulsa **Elegir adaptador** y selecciónalo de la lista.
4. Pulsa **Leer por OBD**.

Los adaptadores **BLE no hace falta emparejarlos** en los ajustes: aparecen al pulsar **Buscar adaptador**. La primera vez la app pedirá **permiso de ubicación** (Android lo exige para buscar por Bluetooth); acéptalo y vuelve a pulsar Buscar. Los adaptadores **clásicos** sí se emparejan antes en los ajustes de Bluetooth (PIN 1234/0000).

Verás el **SOH** en grande, la rejilla de **celdas** (máx/mín/media y cuál es la más floja) y el resto de datos. Debajo queda un **registro en bruto** por si algún valor hay que ajustar.

> 💡 La app corre en la **pantalla del coche** y también en un **móvil o tablet** Android. Si el Bluetooth del coche no quiere emparejarse con el adaptador, úsala desde el móvil.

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

- El modo OBD habla con la BMS por la cabecera **722** (UDS servicio 0x22), perfil **C11** (válido para el C10).
- De momento el detalle de celdas es **máx/mín/media** y la celda más floja — no el voltaje de cada una de las ~90 celdas (ese identificador aún no está localizado).
- APK nativa, optimizada para 2560×1440. Todas las versiones van firmadas con la misma clave para instalarse unas sobre otras.
- La **clave de firma no está en el repositorio** y nunca lo estará.

---

<div align="center">

### LeapBat-SOH — English

Native app to read your Leapmotor's battery health **on the car's screen**. **Without any adapter** it shows dashboard data (charge, range, power, model). **With a cheap OBD-II Bluetooth adapter (ELM327, ~€10–15)** it reads **SOH, cell max/min/average, cell spread, temperatures, pack voltage and current** from the BMS.

Use OBD mode: pair the ELM327 in Bluetooth settings (PIN 1234/0000), open the **OBD** tab → **Choose adapter** → **Read via OBD**. Runs on the car screen and on an Android phone/tablet.

Install: download the latest APK from [`/apk`](apk), copy to a USB drive, open from the car's file manager. Support: [Ko-fi](https://ko-fi.com/juanludetoledo) · [PayPal](https://paypal.me/Juanludetoledo)

</div>
