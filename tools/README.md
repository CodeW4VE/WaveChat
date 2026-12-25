# tools

## Regresión de álbumes y salas (sin Minecraft)

`QueueAlbumCheck` ejecuta el avance real con un álbum de 12 pistas sin ID,
resolución/descarga simuladas, fallo de red y cancelación. Comprueba el orden,
que el fallo conserve la cola y que una solicitud vieja no arranque una pista.
Se compila con el classpath del cliente descrito abajo y no abre el juego ni
el dispositivo de sonido. Comprueba también que el prefetch no cambie el orden
ni vuelva a agregar una fila eliminada. Las pruebas previas `QueueAdvanceCheck`, `JamSyncCheck` y
`StreamDownloadCheck` siguen disponibles.

`python backend/test_rooms.py` ejecuta los handlers reales del backend con reloj,
identidades y almacenamiento simulados. Cubre pausa larga, latidos durante pausa,
reanudación, cliente atrasado, selección explícita, entrada a sala pausada,
estadísticas y saltos. No accede a producción ni requiere paquetes externos.

Comprobaciones que corren **fuera del juego**, contra las clases del mod ya
compiladas. Sirven para lo que no se puede ver de un vistazo: que el decoder de
GIF arme bien el atlas, que el token del chat se expanda como toca.

## Como se corren

```bash
cd ~/Documentos/W4VE/WaveMotes
JAVA_HOME=~/.local/opt/jdk-21 ./gradlew compileClientJava

# El classpath del sourceSet client, sin tocar el build.gradle
JAVA_HOME=~/.local/opt/jdk-21 ./gradlew -I tools/init-cp.gradle printClientClasspath -q \
  | grep '^CLIENT_CP=' | cut -c11- > /tmp/cp.txt

CP="$(cat /tmp/cp.txt)"
JAVA_HOME=~/.local/opt/jdk-21
$JAVA_HOME/bin/javac -cp "$CP" -d /tmp/harness tools/*.java
$JAVA_HOME/bin/java -cp "/tmp/harness:$CP" DecoderCheck <un.gif> <una.png>
$JAVA_HOME/bin/java -cp "/tmp/harness:$CP" ChatMediaCheck
$JAVA_HOME/bin/java -cp "/tmp/harness:$CP" Quick <archivos...>   # tamanos y VRAM
```

- **DecoderCheck**: GIF real a cuadros, colores por celda del atlas, delays,
  reduccion proporcional, reparto de cuadros cuando sobran y presupuesto de
  megapixeles. Sale con codigo 1 si algo falla.
- **ChatMediaCheck**: `[img:...]` a lineas marcadoras, medidas segun ancho del
  chat y escala, varias imagenes por mensaje, y que un id invalido se quede como
  texto sin descargar nada.
- **Quick**: informe suelto de un archivo (cuadros, atlas, VRAM, duracion).
- **NetProbeCheck**: el diagnostico de red. La primera mitad SI comprueba (sin
  red): lee la respuesta real que le llego a kades en el 443 y exige que salga
  `www.safebrowse.io` como culpable, que el 400 en claro de Cloudflare no acuse
  a nadie, y que a `mine.w4ve.xyz` no se le eche la culpa al DNS por no estar
  detras de Cloudflare. La segunda mitad no comprueba, ENSEÑA: corre el informe
  de verdad contra `api.w4ve.xyz` y contra un host inventado, y lo que hay que
  mirar es la salida, porque un diagnostico equivocado manda a buscar el fallo
  donde no esta. Asi se vio que Cloudflare SI contesta texto en claro en el 443,
  que era lo contrario de lo que decia la primera version.
- **MirrorRescueCheck**: el caso de kades ENTERO, reproducido aqui. Se falsean
  dos cosas y nada mas: un proveedor de DNS que manda `api.w4ve.xyz` a esta
  maquina (eso es lo que hace un filtro) y un socket que contesta su pagina de
  bloqueo palabra por palabra, en claro, que es lo que hace que Java diga
  `Unrecognized SSL message`. Lo que se comprueba es lo unico que le importa al
  jugador: que la descarga **llegue igual** por el espejo, y que la segunda ya
  no pague los dos handshakes muertos. Necesita red.
- **MirrorCheck**: la reescritura al espejo de `workers.dev` (ver `mirror/`),
  que es la salida para las redes que bloquean `w4ve.xyz` por nombre. Comprueba
  que se conserven ruta, query, metodo, cabeceras y cuerpo, y sobre todo que
  **un host que no es nuestro no se reescriba jamas**. No necesita red.
- **HttpFallbackCheck**: `WaveHttp` con el reintento en HTTP/1.1. Levanta un
  servidor que contesta texto nada mas conectar (asi se reproduce el
  `Unrecognized SSL message` de kades; un HttpServer normal se queda callado y
  solo da un timeout). Necesita red.
- **UpdateCheck**: baja el `wavechat-latest.json` que hay publicado AHORA y
  comprueba que las dos versiones que se envian estan ahi, que el enlace y el
  sha256 cuadran, que un 3.5.0 sale por debajo, y que cada forma de fallar le
  llega al jugador con su motivo. Necesita red. Sale con codigo 1 si algo falla.
- **StreamDownloadCheck**: que una cancion se pueda oir MIENTRAS baja. Con
  archivos de verdad y sin red: que el lector arranque a los 100 ms en vez de
  esperar los 8 MB, que **espere** al que escribe en vez de dar el final por
  bueno, que una pagina de error no se guarde ni se entregue, y que el marcador
  de "a medias" desaparezca al acabar. Aqui salio el fallo de `read` con
  longitud cero, que colgaba el audio 30 s: `readAllBytes` pide cero bytes cada
  vez que llena su buffer.
- **YouTubeSearchCheck**: la busqueda rapida contra YouTube de verdad. Ademas de
  comprobar que vuelven id, titulo y duracion, **cronometra**, que es la razon
  de que exista: yt-dlp tardaba 1,8 s (0,67 solo en arrancarse) y esto tiene que
  bajar de eso con holgura. Necesita red; si no la hay, avisa y no falla.
- **JamsCheck**: las jams por el lado del cliente, salas con nombre incluidas. Dos cosas distintas: que la
  respuesta se lea bien (JSON de ejemplo, sin red) y que el servidor de verdad
  siga contestando lo que este codigo espera (contra api.w4ve.xyz, comprueba
  cada clave de `/music/stats`). Lo segundo avisa el dia que el backend mueva
  una clave de sitio.

Del lado del servidor, `WaveChat-Server/mw-music/test_jams_stats.py` corre EN el
Hetzner sobre una copia del `app.py` de verdad con su propia base de datos:
comprueba que dos parejas oyendo la misma cancion sean DOS jams, que los minutos
salgan de los huecos reales entre latidos y que un cliente dormido tres horas no
aparezca escuchando tres horas.
- **GaplessCheck**: el relevo entre dos canciones, que es lo que hace que un
  disco con temas pegados no se rompa. Mide cuanto tarda la siguiente en empezar
  a escribir despues de que la anterior diga "terminada": tiene que entrar dentro
  del medio segundo que la tarjeta aun esta soltando. Medido: **11 ms**.
  ⚠️ La clave es que la pista NO hace `drain()` al acabar y la linea **no se
  vacia** al pasar el testigo; solo se vacia cuando alguien PARA.
- **JamSyncCheck**: la regla entera de una jam, que es **que suene lo mismo para
  todos**. Fija los casos que solo aparecen con DOS personas y que costo una
  tarde encontrar: cuando hay que contarle algo a la sala (cambio de pista o
  salto de mas de 2 s, no el desajuste de relojes), que **solo uno** avance la
  cola al acabar una cancion (si avanzan todos, la sala se parte en tantas
  canciones como gente), que **parar no sea irse**, y que quien sigue a la sala
  anote la pista ANTES de ponerla (si no, dos que se siguen rebotan la sala
  entre dos canciones).
- **OopsCheck**: la linea entre "esto te lo explico" y "esto es un bug mio".
  Si un "nadie ha traido esa cancion" pidiera reportar, la gente reportaria el
  uso normal y dejaria de leer los avisos; si un fallo de verdad se disfrazara
  de mensaje normal, no se enteraria nadie. Ademas comprueba lo que hace util
  al codigo: que **dos personas con el mismo fallo den el MISMO codigo**, que
  cambie con el sitio y con la clase de fallo, y que se pueda leer de una
  captura (mayusculas y numeros).

También hay pruebas para la revisión 4.9.2-dev:

- **QueueAlbumCheck** ejecuta el avance usado por MusicService: resolución de IDs de un álbum, orden, fallo sin consumir el resto, solicitudes obsoletas y filas eliminadas durante la precarga.
- **ChatTimelineCheck** comprueba IDs de mensajes repetidos, metadatos que llegan antes del texto, reacciones, ediciones, citas, markdown, emotes y nonce de reintento.
- **ChatRendererCheck** ejecuta el renderer real sobre una superficie de registro, sin ventana, audio ni OpenGL. Comprueba dibujo, ajuste de líneas, blanco del mensaje, fondo negro, identificación con el cursor y desvanecimiento contra el método de vanilla. Puede recibir un JSON de anchos de glifos y una ruta para guardar las órdenes dibujadas.
- **chat_preview.py** prepara fuentes a partir de un Minecraft local y convierte esas órdenes en un PNG. Uso: `prepare minecraft-client.jar fixture [assets/indexes/17.json]`, luego `render fixture frame.json preview.png`. El índice opcional permite recuperar Unicode de los assets locales. No descarga archivos.
- Las pruebas HTTP del servicio y de los webhooks están documentadas en `backend/README.md`. No necesitan abrir Minecraft ni enviar mensajes reales.
- **MixinIntegrationCheck** inicializa Fabric/Knot sin llamar a Minecraft.main y verifica la aplicación real de los mixins. Al recibir el directorio del harness ejecuta **ChatMixinBehaviorCheck** dentro del classloader transformado: mensajes, render, respuesta por clic, borrador, edición (incluyendo citas con `<...>`), scroll, barra gris, marcadores GIF y borrado de historial. Usa el classpath de desarrollo de Minecraft 1.21 y fixtures de memoria; no abre ventana, OpenGL ni audio.

```sh
javac -encoding UTF-8 -proc:none -cp "$CP" -d /tmp/harness tools/ChatRendererCheck.java tools/ChatMixinBehaviorCheck.java tools/MixinIntegrationCheck.java
java -cp "/tmp/harness:$CP" MixinIntegrationCheck /tmp/harness
```

Los helpers y mixins se prueban sin GPU. La revisión de Fedora también comprobó el cliente real de TECHMC con OpenGL. Ver `backend/README.md` para el alcance y los límites.

## Emotes en comandos (5.0.0)

- **CommandMessageCheck**: `:shortcode:` dentro de `/msg`, `/tell`, `/w`, `/r`, `/me`, `/teammsg`, `/tm` y `/say`. Comprueba dónde empieza el texto libre (nombres, UUID y selectores con espacios, comillas y llaves) y, sobre todo, lo que NO puede cambiar: el destinatario, `/tp` y cualquier otro comando, un selector todavía abierto, un doble espacio. No necesita abrir Minecraft: `java -cp "/tmp/harness:$CP" CommandMessageCheck`.

## Revisión Fedora 4.9.2

- `ChatTimelineCheck`: metadatos y reacciones propias recibidas antes del texto, respuesta inmediata, clics rápidos y orden estable de los botones.
- `ChatRendererCheck`: fondos antes de los glifos, para que ninguna fila oscurezca la mitad superior de un emote.
- `MusicSafetyCheck`, `LocalMusicCheck`, `PausedSeekCheck`: cancelación, descargas fragmentadas, caché, pistas locales y salto manteniendo pausa con JavaSound real.
- `ImageCropCheck`: recorte exacto, incluyendo un píxel, y conservación de transparencia.
- `client-qa`: auxiliar local del cliente de pruebas para accionar pantallas reales y recoger estado/capturas. Retirarlo de `mods` al terminar.

Classpath reproducible después de compilar:

```sh
JAVA_HOME=~/.local/opt/jdk-21 ./gradlew -I tools/classpath.init.gradle wavechatClientClasspath -q > /tmp/wavechat-classpath-output.txt
sed -n 's/^CLIENT_CP=//p' /tmp/wavechat-classpath-output.txt > /tmp/wavechat-classpath.txt
```

## VK Music y controles de reproducción

Los controles de `MusicScreen` usan `MusicControlButton`, dibujado en píxeles de
GUI, para no heredar los emojis del chat. Conservan navegación por teclado,
etiquetas para el narrador y tooltips, también para los saltos de diez segundos.

`VkMusicLinks` lee nombres y orden de playlists/álbumes públicos de VK, sin cuenta,
cookies ni claves. Acepta `vk.com`/`vk.ru`, enlaces móviles, `audio_playlist` y
`music/playlist`. La cola resuelve el audio por nombre en YouTube, como Spotify.
No admite bibliotecas privadas ni enlaces de canciones sueltas. El endpoint web
`al_audio.php` no es una API estable: un cambio de VK puede requerir adaptar el lector.
El límite es de 2000 pistas; si VK devuelve menos que el total, la pantalla avisa
cuántas importó. No arranca la reproducción al abrir una lista.

Con el classpath del cliente y el harness descritos arriba:

```bash
$JAVA_HOME/bin/javac -proc:none -cp "$CP" -d /tmp/harness tools/VkMusicCheck.java
$JAVA_HOME/bin/java -cp "/tmp/harness:$CP" VkMusicCheck
```

Opcionalmente recibe primero un JSON capturado y después una URL pública para
comprobar la red real. Los checks de red esperan la lista pública de Metallica
`https://vk.com/music/playlist/-21034152_61_af52d8460376ab55ec` (10 pistas).

## Emotes solo donde son nuestros (4.9.10)

`GlyphOwnerCheck` cuida el bug de PyraLeft (16-nov-2026): nuestros emotes empiezan en
U+E000, que es donde cualquier resource pack pone sus iconos, y la 4.9.8 reconocía un
emote solo por el carácter, así que pintaba GIFs encima de las imágenes del pack.
Comprueba que `AnimatedGlyphs` solo anima PNG de `minecraft:font/emote/` y
`minecraft:font/emote_dyn/`, y que el chat solo trata como emote un glifo de la fuente
por defecto o de `wavechat:emoji`. No abre Minecraft:

```bash
$JAVA_HOME/bin/javac -proc:none -cp "$CP" -d /tmp/harness tools/GlyphOwnerCheck.java
$JAVA_HOME/bin/java -cp "/tmp/harness:$CP" GlyphOwnerCheck
```

La prueba visual (un pack de mentira con una imagen en ``, el emote animado en el
mismo carácter y dos capturas del framebuffer) se hizo con una sonda sobre una copia del
árbol (`multiversion.prepare` + clase de prueba + `Screenshot.grab`): con la 4.9.9 el
cuadrado del pack sale pisado por `comeherekid`; con la 4.9.10 queda intacto y el emote
sigue moviéndose.

## Emotes de prueba

El jar no trae emotes de ninguna comunidad. Los checks del catálogo usan los nombres de
`tools/fixtures/`: hay que poner esa carpeta en el classpath
(`java -cp salida:tools/fixtures:... CatalogDedupeCheck`).
