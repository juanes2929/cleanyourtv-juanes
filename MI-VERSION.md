# CleanYourTV, versión de Juanes

Un inicio limpio para Google TV y Android TV, con mensajes desde el celular, encendido con fondo y saludo con voz.

Es una versión propia de [CleanYourTV](https://github.com/Gathin23/cleanyourtv), de Gathin. La pantalla de inicio, la
limpieza de aplicaciones y los temas son del proyecto original. Está probada en un solo televisor: un Caixun con
Google TV (Android 11).

## Lo que agregué

| Desde el celular | En el TV |
|---|---|
| <img src="docs/mi-version/celular.jpg" width="240" alt="Página para escribir, poner una foto o dibujar"> | <img src="docs/mi-version/tv.jpg" width="370" alt="Cuadro del mensaje en el TV"> |

| Novedad | Qué hace | Archivo |
|---|---|---|
| Mensajes desde el celular | Se escribe, se dibuja o se manda una foto, y sale en un cuadro arriba a la derecha, encima de la aplicación abierta. | `PhoneMessages.java`, `res/raw/phone.html` |
| Música en el inicio | La canción que sigue sonando al salir de Spotify, con botones para devolver, pausar y pasar. También sale en el reposo: las flechas y OK manejan la música, y Atrás o Inicio lo quitan. | `NowPlaying.java`, `MusicAccess.java` |
| Encendido con fondo | Al prender el TV sale el fondo de pantalla con el saludo y luego pasa a las aplicaciones. Al arrancar tapa el inicio de fábrica hasta que este esté listo. | `PowerOnIntro.java` |
| Saludo con voz | Al prender, el TV saluda con una voz colombiana grabada. | `VoiceGreeting.java`, `res/raw/greeting.mp3` |
| Saludo propio | El texto encima del reloj es el que uno quiera. | `MainActivity.java`, `config.xml` |
| Letras con borde suave | La hora se lee sobre cualquier fondo sin oscurecer la imagen. | `MainActivity.java` |

Los archivos `.java` están en `launcher/app/src/main/java/com/gathin/tvhome/`. `HomeKeyService.java` es el que prende
los mensajes, el encendido y la voz.

## Instalar en Windows

### 1. Lo que se necesita

- Un TV con Google TV o Android TV, Android 8 o más nuevo, en el mismo Wi-Fi que el computador.
- [Git](https://git-scm.com/), [Python 3](https://www.python.org/), Java 17 y el SDK de Android. Si Java y el SDK no
  están en su lugar habitual, se indican con `JAVA_HOME` y `ANDROID_HOME`.

### 2. Preparar el TV

1. En **Ajustes → Sistema → Información**, oprimir varias veces **Compilación** hasta que avise que ya es
   desarrollador.
2. En **Ajustes → Sistema → Opciones para desarrolladores**, activar **Depuración por USB**.
3. Anotar la dirección IP del TV, que sale en **Ajustes → Redes e Internet**.

Los nombres cambian un poco según la marca.

### 3. Descargar e instalar

En PowerShell:

```powershell
git clone https://github.com/juanes2929/cleanyourtv-juanes.git
cd cleanyourtv-juanes
py -3 -m venv tools\venv
tools\venv\Scripts\pip install -r tools\requirements.txt
powershell -ExecutionPolicy Bypass -File launcher\build-and-install.ps1 -TvHost 192.168.1.50 -StockLauncher none -HomeKeyService
```

Hay que cambiar `192.168.1.50` por la dirección del TV. La primera vez, el TV pregunta si permite la conexión: hay que
aceptar.

`-StockLauncher none` deja activo el inicio de fábrica, para poder volver a él. `-HomeKeyService` hace que el botón de
inicio del control abra este, y es lo que hace funcionar los mensajes, el encendido y la voz.

Para ver la música en el inicio hay que dar un permiso, una sola vez. Android lo llama acceso a notificaciones:

```powershell
adb connect 192.168.1.50
adb shell cmd notification allow_listener com.gathin.tvhome/com.gathin.tvhome.MusicAccess
```

El TV entra en reposo y se apaga solo según estos dos tiempos, en milisegundos. Al apagarse, Spotify se pausa. Aquí son 5 minutos
para el reposo y 3 horas para el apagado:

```powershell
adb shell settings put system screen_off_timeout 300000
adb shell settings put secure sleep_timeout 10800000
```

Para macOS y Linux, el [README](README.md) original explica los pasos con `launcher/build-and-install.sh`.

## Prender al volver la luz

Esto no lo hace el inicio: es una opción del TV. En el Caixun Apollo Premium2K viene en `STANDBY`, y por eso se queda apagado
cuando vuelve la luz. Se cambia en el menú de fábrica, que se abre así:

```powershell
adb shell am start -n com.expressluck.facmenu/.activitys.MainActivity
```

> [!WARNING]
> El menú abre con **SHIPPING INIT** seleccionado. Esa opción borra todo el TV: no oprimir OK ahí. Cambiar otras opciones
> puede dañar la imagen o el arranque.

1. Bajar con la flecha hasta **GENERAL SETTING** y oprimir OK.
2. Bajar a **POWER MODE** y cambiarlo con la flecha derecha. Después de cada cambio la selección vuelve a la primera fila.
3. Salir con Atrás.

| Valor | Al volver la luz |
|---|---|
| `STANDBY` | Se queda apagado. |
| `ON` | Prende siempre. |
| `LAST` | Queda como estaba: prende solo si estaba prendido. |

Todavía no está probado con un corte de luz real: la tabla dice lo que indica el nombre de cada valor en el menú.

## Enviar mensajes

1. Con el celular en el mismo Wi-Fi, abrir `http://192.168.1.50:8765`, con la dirección del TV.
2. Elegir **Escribir**, **Foto** o **Dibujar**.
3. Elegir cuánto dura: 30 segundos, 1 minuto, 10 minutos o hasta quitarlo.
4. Oprimir **Enviar al TV**. **Quitar del TV** lo borra antes de tiempo.

Si la pantalla está apagada y el TV sigue conectado al Wi-Fi, el mensaje sale al prenderla.

## Opciones

En `launcher/app/src/main/res/values/config.xml`. Después de cambiarlas hay que instalar otra vez.

| Opción | Para qué sirve |
|---|---|
| `custom_greeting` | El texto del saludo. Vacío: vuelve el saludo original. |
| `speak_greeting` | `false` apaga la voz. |
| `power_on_intro` | `false` quita el encendido con fondo. |
| `header_text_shadow` | `false` quita el borde suave de las letras. |
| `now_playing` | `false` quita el cuadro de la música. |
| `phone_messages` | `false` apaga la página de mensajes. |

También cambié dos opciones que ya existían, por mi televisor: `key_filter` en `false` y `stock_home_redirect` con el
inicio de Google TV.

### Cambiar el saludo

El saludo dice "Hola Juanes". Para poner otro hay que cambiar `custom_greeting` y volver a grabar la voz, porque es un
archivo:

```powershell
tools\venv\Scripts\pip install edge-tts
tools\venv\Scripts\python -I tools\saludo.py "Hola, ¿qué haremos hoy?" launcher\app\src\main\res\raw\greeting.mp3
```

Ese programa envía el texto a un servicio de voz de Microsoft.

### Poner fondos propios

Los fondos de juegos que uso no están aquí, porque sus imágenes tienen derechos de autor. Para poner otros se arma una
carpeta con un `config.json` y las imágenes en `wallpapers`, y se envía así:

```powershell
tools\theme.ps1 -TvHost 192.168.1.50 mi-tema
```

Un `config.json` para fondos nítidos que cambian cada 10 minutos:

```json
{
  "wallpaper": true,
  "wallpaper_rotation_minutes": 10,
  "wallpaper_order": "sequential",
  "wallpaper_dim": 0,
  "header_white": true
}
```

Todas las opciones de los temas están en [themes/README.md](themes/README.md).

## Volver a como estaba

```powershell
adb connect 192.168.1.50
adb uninstall com.gathin.tvhome
```

Con eso vuelve el inicio de fábrica, si se instaló con `-StockLauncher none`. Al terminar conviene apagar **Depuración
por USB** en el TV.

## Privacidad y seguridad

- La página de mensajes no pide clave: cualquiera conectado al mismo Wi-Fi puede enviar. Para no usarla, poner
  `phone_messages` en `false`.
- Solo responde a direcciones de la red local. No se debe abrir el puerto 8765 en el módem.
- Los mensajes y las fotos no se guardan ni salen de la casa: van directo del celular al TV.
- El acceso a notificaciones también permite leerlas. Esta versión no las lee: solo usa la canción, el artista, la
  carátula y los botones. Se quita con `adb shell cmd notification disallow_listener` y el mismo nombre.
- El proyecto original promete que su inicio no usa la red. Esta versión sí la usa, solo para los mensajes, y por eso
  no pasa `tests/test_launcher_no_network.py`. Tampoco pasa `tests/test_switches.py`, que pide una captura por opción.

## Problemas comunes

| Pasa esto | Revisar |
|---|---|
| La página no abre en el celular | Que esté en el mismo Wi-Fi, no en datos ni en la red de invitados. El módem también puede haberle cambiado la dirección al TV. |
| No saluda ni salen mensajes | Que **Botón Inicio** esté activo en los ajustes de accesibilidad del TV, o instalar otra vez con `-HomeKeyService`. |
| El botón de inicio abre el de fábrica | Lo mismo: falta `-HomeKeyService`. |
| El instalador no encuentra el TV | Que **Depuración por USB** siga activa y que la dirección sea la correcta. |

## Licencia y créditos

El proyecto original es de [Gathin](https://github.com/Gathin23) y sus colaboradores, con licencia MIT. El texto
completo está en [LICENSE](LICENSE), y mis cambios se comparten con la misma licencia.
