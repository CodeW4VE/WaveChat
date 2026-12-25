# Montar WaveChat en tu server

Esta página es para dueños de servers. Si solo juegas, te la puedes saltar.

> **Estado, diciembre 2026:** el hub está empaquetado como pieza de W4VE
> (`wavechat-server`) y corre MineWave todos los días, pero el paquete
> todavía no está publicado en el catálogo. Hasta entonces,
> `w4ve install wavechat-server` contesta "todavía no hay nada que bajar".
> Esta página describe cómo va a funcionar, para que sepas qué esperar.
> Pregunta en el [Discord de MineWave](https://discord.gg/keyy8As) si lo
> quieres probar antes.

## ¿De verdad necesitas un hub?

| Quieres | Necesitas |
| --- | --- |
| que tus jugadores tengan la lista de emotes y el chat bonito | nada. Los jugadores instalan el mod y agregan tu server con `/wc here` |
| fotos, mensajes privados, el álbum del server | el hub |
| jams de música | el hub, con la música prendida |
| el chat copiado desde y hacia Discord | el hub, más un token de bot de Discord |

## Lo que necesitas antes de empezar

- **Una máquina que controles**: un VPS o un server dedicado, con Linux. Los
  hostings compartidos de Minecraft (Aternos, Shockbyte y parecidos) no dejan
  correr un segundo programa al lado del juego, así que no pueden correr el
  hub.
- **[W4VE](https://github.com/CodeW4VE/w4ve)** instalado ahí. W4VE es lo que
  instala y cuida el hub, igual que cuida el server de Minecraft.
- **Una dirección https** para el hub, tipo `https://chat.example.com`,
  apuntando a esa máquina, y un servidor web adelante (Caddy es el fácil: saca
  el certificado solo). Tiene que ser https: el chat de comunidad y el
  emparejamiento de servers no hablan con un hub sin cifrar.
  **¿No tienes dominio?** En un VPS con IP pública, W4VE te ofrece un nombre
  gratis tipo `https://203-0-113-7.sslip.io` (tu IP con guiones, ya apunta a tu
  máquina). Enter y listo.

No tienes que armar Python a mano: W4VE le prepara al hub su propio entorno de
Python cuando lo instalas.

## Instalarlo, paso a paso

**1. Instala la pieza.**

```sh
w4ve install wavechat-server
```

Te hace sus preguntas ahí mismo:

| Te pregunta | Para qué |
| --- | --- |
| Dirección pública | de dónde bajan los juegos de los jugadores las fotos y los mensajes; tiene que ser https (si no tienes dominio, te sugiere un nombre sslip.io) |
| Solo jugadores en la whitelist | prendido por defecto: una cuenta real de Minecraft **y** tu whitelist |
| Música | apagada por defecto |
| Token del bot de Discord | opcional; sin él no hay puente |

Nunca te pide pegar un ID. Dale el token de Discord y te lista tus servers,
canales y roles de Discord por nombre; tú eliges un número.

**2. Deja que prepare su Python.** Justo después de las preguntas te dice que
el hub necesita su propio entorno de Python y pregunta `Prepare it now?`. Dale
Enter: arma un entorno aparte e instala los paquetes ahí, sin tocar nada más de
la máquina. Más o menos un minuto.

Si a tu sistema le falta `python3-venv` (típico en un Ubuntu recién
instalado), te lo dice y te da la línea que lo instala y vuelve a intentar.
¿Te lo saltaste? Corre `w4ve prepare wavechat-hub` después.

**3. Ponlo detrás de tu servidor web.** W4VE te escribe la configuración. Con
Caddy (`sudo apt install caddy` en Ubuntu o Debian), W4VE conoce tu dirección y
escribe el sitio entero, listo para usar:

```sh
w4ve http caddy | sudo tee /etc/caddy/Caddyfile
sudo systemctl reload caddy
```

Eso reemplaza el Caddyfile. Si ya sirves otros sitios con Caddy, corre
`w4ve http caddy` solo y pega su bloque en el tuyo.

Con nginx:

```sh
w4ve http nginx | sudo tee /etc/nginx/snippets/wavechat.conf >/dev/null
# en el server { } de tu dirección https, agrega:  include snippets/wavechat.conf;
sudo nginx -t && sudo systemctl reload nginx
```

**4. Arranca todo.**

```sh
w4ve run
```

`w4ve run` arranca el server de Minecraft *y* el hub, y vuelve a levantar el
hub si alguna vez se cae. ¿Cambiaste la dirección pública después? Corre
`w4ve restart`: el mod del server la lee solo cuando Minecraft arranca.

**5. Revísalo desde afuera.**

```sh
w4ve doctor
```

Además de los paquetes de Python, los ajustes y el disco, `doctor` ahora le
pregunta a cada ruta pública desde afuera, igual que el juego de un jugador: la
dirección, el certificado, la configuración del servidor web y si el servidor
web puede leer lo que sirve. Lo que reconoce viene con un código y el arreglo
exacto, por ejemplo:

- `[HTTPS-NEEDED]`: la dirección es http, así que el chat de comunidad queda
  apagado.
- `[HTTP-ROUTE]`: falta una ruta, o no recargaste el servidor web.
- `[HTTP-PERM]`: el servidor web no puede leer una carpeta. Ubuntu deja las
  carpetas home cerradas (750), y eso rompía las fotos y los emotes.

Cada código está explicado, con su arreglo, en
[la página de arreglos de W4VE](https://docs.w4ve.xyz/guide/w4ve/fixes.html).
`w4ve http check` corre solo la parte de afuera, ruta por ruta.

## Dile a los juegos de tus jugadores dónde está

Elige **una**:

- **Un registro DNS** (no instala nada en el server de Minecraft):

  ```
  _wavechat.play.example.com.   TXT   "hub=https://chat.example.com"
  ```

- **El jar de WaveChat en el `mods/` del server**, con una línea en el
  `config/wavechat/wavechat-server.json` que escribe la primera vez que
  arranca:

  ```json
  "hub": "https://chat.example.com"
  ```

  Usa esta cuando la dirección no es tuya para cambiarla (una IP pelada, o un
  hosting que es dueño del dominio). Además el jar deja que el server dé fe
  de sus jugadores, así las subidas no dependen de que Mojang responda.

- **Ninguna**: los jugadores escriben `/wc hub https://chat.example.com` una
  vez.

## Extras opcionales del jar del server

En `config/wavechat/wavechat-server.json` (el archivo explica cada línea
adentro):

- **Emotes para todos**: `:shortcode:` se vuelve el emote hasta para los
  jugadores sin el mod, porque el server reescribe el mensaje. Lee tu lista de
  `config/wavechat/server-emotes.json`: copia ahí el `manifest.json` de emotes
  del hub. Préndelo solo
  si también mandas un resource pack con las imágenes de los emotes, o los
  jugadores vanilla ven cuadritos vacíos.
- **Citas revisadas**: una respuesta cita un texto, y cualquiera podría
  inventarse una escribiéndola a mano. El server sabe qué se dijo de verdad;
  una cita que no encuentra conserva sus palabras pero pierde la flechita,
  así se lee como algo que alguien dice, no como una cita.

## Espacio en disco

El hub guarda tres carpetas y las mantiene dentro de un tope solito:

| Carpeta | Tope | Regla |
| --- | --- | --- |
| fotos (`media`) | 1 GB | se borran a los 7 días |
| canciones (`music`) | 2 GB | primero las más viejas *sin escuchar*, así las populares sobreviven |
| emotes | 256 MB | se quedan |

`w4ve storage` muestra qué tan llena está cada una. Quitar la pieza nunca
borra estos datos.

## Varios servers, una comunidad

Si tienes más de un server (survival, creativo, uno de pruebas), todos pueden
compartir un hub, así los mensajes privados y el álbum siguen a los
jugadores:

```sh
w4ve community invite creative                       # en el server del hub
w4ve join https://chat.example.com W4-7K2P-9QXM      # en el server creativo
```

El código de invitación sirve una vez, por 30 minutos. Más en la
[guía de W4VE](https://docs.w4ve.xyz/es/).

## Cambiar algo después

Todo vive en tu `w4ve.toml`, con la explicación encima de cada línea:

```sh
w4ve configure wavechat-server --show       # qué está puesto (nunca muestra secretos)
w4ve configure wavechat-server --set music=yes
```

El token de Discord no está en ese archivo. Vive en `w4ve/secrets.json`, que
solo puedes leer tú.
