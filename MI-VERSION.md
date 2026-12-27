# Mi versión de CleanYourTV

Esta es una versión propia de [CleanYourTV](https://github.com/Gathin23/cleanyourtv), de Gathin, hecha para un
televisor Caixun con Google TV (Android 11). El proyecto original es la base: la pantalla de inicio, la limpieza de
aplicaciones y los temas son suyos. Se usa con su licencia MIT, que está completa en [LICENSE](LICENSE).

## Lo que agregué

| Novedad | Qué hace | Archivo |
|---|---|---|
| Mensajes desde el celular | El TV abre una página en el Wi-Fi de la casa. Desde el celular se escribe, se dibuja o se manda una foto, y sale en un cuadro arriba a la derecha, encima de cualquier aplicación. | `PhoneMessages.java`, `res/raw/phone.html` |
| Encendido con fondo | Al prender el TV sale el fondo de pantalla con el saludo y luego pasa a las aplicaciones. | `PowerOnIntro.java` |
| Saludo con voz | Al prender, el TV saluda con una voz colombiana grabada. | `VoiceGreeting.java`, `res/raw/greeting.mp3` |
| Saludo propio | El texto encima del reloj es el que uno quiera. | `MainActivity.java`, `config.xml` |

Los archivos `.java` están en `launcher/app/src/main/java/com/gathin/tvhome/`. `HomeKeyService.java` es el que prende
todo lo anterior.

## Opciones

En `launcher/app/src/main/res/values/config.xml`:

| Opción | Para qué sirve |
|---|---|
| `custom_greeting` | El texto del saludo. Vacío: vuelve el saludo original. |
| `speak_greeting` | `false` apaga la voz. |
| `power_on_intro` | `false` quita el encendido con fondo. |
| `header_text_shadow` | `false` quita el borde suave de las letras, hecho para fondos sin oscurecer. |
| `phone_messages` | `false` apaga la página de mensajes. |

También cambié dos opciones que ya existían, por este televisor: `key_filter` en `false` y `stock_home_redirect` con
el inicio de Google TV.

## Cambiar la voz del saludo

La voz es un archivo grabado, así que al cambiar el texto hay que volver a grabarla:

```
pip install edge-tts
python tools/saludo.py "Hola, ¿qué haremos hoy?" launcher/app/src/main/res/raw/greeting.mp3
```

Ese programa envía el texto a un servicio de voz de Microsoft.

## Instalar

En Windows, con Java 17, el SDK de Android y la depuración activa en el TV:

```
powershell -ExecutionPolicy Bypass -File launcher\build-and-install.ps1 -TvHost <dirección del TV> -StockLauncher none -HomeKeyService
```

Para enviar mensajes, desde un celular en el mismo Wi-Fi: `http://<dirección del TV>:8765`

## Para tener en cuenta

- La página de mensajes no pide clave: cualquiera conectado al mismo Wi-Fi puede enviar. Solo acepta direcciones de la
  red local y no guarda los mensajes.
- Los fondos de juegos no están aquí porque sus imágenes tienen derechos de autor. Se pone una carpeta propia con
  `tools\theme.ps1`.
- El proyecto original promete que su inicio no usa la red. Esta versión sí la usa, solo para los mensajes, y por
  eso no pasa `tests/test_launcher_no_network.py`.
