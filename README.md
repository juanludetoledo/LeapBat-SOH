<div align="center">

# 🔋 LeapBat-SOH

**Mira la salud y el estado de la batería de alta tensión de tu Leapmotor, celda por celda, en la propia pantalla del coche.**

Sin adaptador OBD · 4 idiomas · optimizada para la pantalla de 14,6"

![versión](https://img.shields.io/badge/versión-0.14-00b3a4) ![plataforma](https://img.shields.io/badge/Android-11%2B-3ddc84) ![estado](https://img.shields.io/badge/estado-experimental-orange)

Hecha por **Juanlu de Toledo** — [@juanludetoledo](https://youtube.com/@juanludetoledo)
YouTube · Instagram · TikTok · Facebook

</div>

---

## ¿Qué hace?

LeapBat-SOH es una app nativa para la pantalla del coche que muestra a fondo los datos de la batería de un Leapmotor:

- **Salud de la batería (SOH)** y capacidad estimada.
- **Estado de carga (SOC)**.
- **Celda por celda**: tensión máxima, mínima, media y diferencia entre celdas.
- **Temperaturas** del pack y **tensión/corriente** de la batería.
- Datos del coche vía el servicio oficial de la pantalla: autonomía, potencia, temperatura exterior y modelo.

Todo con textos grandes y claros, pensados para leerse de un vistazo en el coche.

## 🧪 Sin adaptador OBD (experimental)

La mayoría de apps necesitan un **adaptador OBD Bluetooth** para leer la batería. Esta versión intenta hacerlo **sin ningún adaptador**, a través del servicio interno de la propia pantalla del coche.

Es un trabajo en curso para la comunidad: la app enseña los **valores en bruto** que devuelve el coche para poder calibrarlos. Solo **lee** datos — **nunca escribe nada** en el coche ni toca la batería.

## 🚗 Modelos

Pensada sobre todo para **Leapmotor C10** y **B05**, con selección automática de modelo y opción manual para el resto de la gama (T03, B03, B03X, B10, C11, C16…) y sus variantes de batería.

## 📥 Instalar

1. Descarga el APK más reciente de la carpeta [**`/apk`**](apk).
2. Cópialo a un **pendrive USB**.
3. Pínchalo en el coche y, desde el **gestor de archivos**, abre el APK para instalarlo.
4. Cada versión se instala **encima de la anterior** sin desinstalar nada.

## 🔄 Actualizar desde la app

En **Acerca de → Buscar actualización** la app comprueba si hay una versión nueva en este repositorio y la **descarga directamente al USB**. Luego solo tienes que abrirla con el gestor de archivos del coche. Sin cables.

## 🌍 Idiomas

Español · English · Português · 中文

## ❤️ Apoyar el proyecto

Si te resulta útil, puedes invitar a un café:

- **Ko-fi** → [ko-fi.com/juanludetoledo](https://ko-fi.com/juanludetoledo)
- **PayPal** → [paypal.me/Juanludetoledo](https://paypal.me/Juanludetoledo)

## ⚠️ Aviso

App experimental, de uso personal y para la comunidad. Úsala bajo tu propia responsabilidad. Solo lee información; no modifica nada del coche.

## 🛠️ Notas técnicas

- APK nativa (WebView + servicios del sistema), optimizada para 2560×1440.
- Todas las versiones van firmadas con la misma clave para poder instalarse unas sobre otras.
- La **clave de firma no está en el repositorio** y nunca lo estará.

---

<div align="center">

### LeapBat-SOH — English

Native app to read the **high-voltage battery health (SOH) and per-cell state** of a Leapmotor car, right on the car's screen. This build tries to read the battery **without an OBD adapter**, through the screen's internal service, and shows the raw values for calibration. Read-only — it never writes anything to the car.

Install: download the latest APK from [`/apk`](apk), copy it to a USB drive, and open it from the car's file manager. In-app updates: **About → Check for update** downloads the newest version to the USB.

Support: [Ko-fi](https://ko-fi.com/juanludetoledo) · [PayPal](https://paypal.me/Juanludetoledo)

</div>
