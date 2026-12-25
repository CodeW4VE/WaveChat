# Cómo funciona WaveChat

En esta página no hay código. Si alguna vez usaste Discord, ya entiendes casi
todo.

## La única idea detrás de todo

El chat de Minecraft solo puede llevar **texto**. No puede llevar una foto,
una canción ni un mensaje para alguien que está desconectado. Así que
WaveChat nunca intenta meter esas cosas por Minecraft. Las guarda en otro
lado y por el chat solo manda un **nombre** corto.

Piénsalo como el guardarropa de una fiesta. Entregas tu chaqueta (la foto),
te dan un tiquete con un número (el nombre), y cualquiera con el tiquete
puede recoger la chaqueta. El tiquete cabe en una bolsa. La chaqueta no.

![El panorama completo](../img/big-picture.svg)

Hay cuatro partes, y solo la primera es obligatoria:

| Parte | Qué es | Quién la corre |
| --- | --- | --- |
| **El mod** | el jar en tu carpeta `mods/` | cada jugador |
| **El hub** | un pequeño servicio web que guarda fotos, mensajes, emotes y la cola de música | el dueño del server |
| **El jar del server** | el *mismo* jar en el `mods/` del server, que le dice a los juegos dónde está el hub | el dueño del server (opcional) |
| **El puente con Discord** | copia el chat entre Minecraft y un canal de Discord | el dueño del server (opcional) |

## Cuatro ejemplos, de principio a fin

### 1. Mandas una foto

![El viaje de una foto](../img/picture-trip.svg)

1. Copias una foto y aprietas **Ctrl+V** en el chat (o arrastras el archivo
   encima del juego). WaveChat la achica para que no pese 12 MB y te muestra
   una vista previa con un espacio para escribir algo.
2. Aprietas Enter. La foto se va al **hub** por HTTPS, igual que cuando un
   navegador sube un archivo. El server de Minecraft nunca la ve.
3. El hub la guarda con un nombre hecho a partir de su contenido (así la
   misma foto mandada dos veces se guarda una sola vez) y te contesta con una
   etiqueta corta, tipo `[img:a1b2c3:800x450]`.
4. Esa etiqueta pasa por el chat normal. Cada jugador con WaveChat ve la
   etiqueta, le pide esa foto al hub y la dibuja en su chat. Un jugador sin el
   mod solo ve la etiqueta como texto. A él no se le rompe nada.

**¿Cómo sabe el hub que de verdad eres tú?** El server donde juegas ya sabe
quién eres, porque Mojang te revisó cuando entraste. Con el jar del server
instalado, el server firma una notita: "este es Steve, vale dos minutos, una
sola vez". El mod le enseña esa nota al hub. Sin el jar del server, el hub le
pregunta directo a Mojang. De las dos formas, nadie puede subir cosas
haciéndose pasar por ti.

### 2. Escribes un emote

1. Escribes `:mon` y sale una lista con `:monke:`, `:monkaS:`...
2. Eliges uno. Lo que entra en tu mensaje es un solo carácter especial, de
   los que las fuentes de Minecraft dejan vacíos a propósito (el *área de uso
   privado*).
3. Tu juego dibuja ese carácter como la imagen del emote. Lo mismo hace cada
   jugador con WaveChat. En los servers que además mandan un resource pack con
   esas imágenes, hasta los jugadores sin el mod ven el emote.

**¿De dónde salen los emotes nuevos?** Cuando entras, el mod le pide al hub
su lista de emotes. Si alguien agregó un emote en Discord esta mañana, ya lo
tienes, sin actualizar el mod. El jar no trae emotes de ninguna
comunidad: cada server trae los suyos, y se guardan los últimos que tuviste
para cuando no se puede llegar a su hub.

### 3. Le mandas un mensaje privado a alguien desconectado

1. Abres los mensajes (el botón del sobre al lado del chat, o
   `/wc dm Steve`) y escribes.
2. El mensaje se va al hub, dirigido a la cuenta de Minecraft de Steve, no a
   su nombre (los nombres cambian, las cuentas no).
3. Mañana Steve entra, a cualquier server que use el mismo hub. Su mod le
   pregunta al hub "¿hay algo para mí?" y ahí está el mensaje, con toda la
   conversación.

Los mensajes son privados frente a los otros jugadores. No tienen cifrado de
extremo a extremo: quien corre el hub podría leerlos, igual que el dueño de
cualquier server de Discord.

### 4. Tú y un amigo escuchan la misma canción

1. Abres **Música** (el menú de Escape, o la ♪ de la pantalla de inicio),
   buscas "in rainbows" y le das play.
2. Tu computadora baja la canción con **yt-dlp**, una herramienta gratis que
   WaveChat te ofrece instalar una vez. La música suena en *tu* computadora.
3. El mod le avisa al hub: "suena esta canción, empezó a las 19:02:10".
4. Tu amigo te ve en la lista de **Jams** y le da a unirse. Su computadora
   busca la misma canción y la arranca en el mismo segundo que la tuya.
   Cuando pausas, saltas o mueves la aguja, el hub le avisa a todos los de la
   jam.

El hub solo pasa *qué canción* y *en qué segundo*. No tiene que guardar ni
transmitir música, por eso la música casi no le cuesta nada a un server. Si
la computadora de alguien no puede conseguir una canción (YouTube bloquea
algunas conexiones), otro jugador que aceptó ayudar se la baja.

## Cómo encuentra tu juego el hub

Cuando entras a un server, WaveChat busca el hub de ese server en este orden:

1. **El jar del server** se lo dice directo. Los jugadores no configuran
   nada.
2. **Un registro DNS** al lado de la dirección del server. Para
   `play.example.com` el mod mira `_wavechat.play.example.com` y encuentra
   `hub=https://chat.example.com`.
3. **Tú se lo dijiste**, una vez, con `/wc hub https://chat.example.com`.

Después le hace una sola pregunta al hub, `/hello`: "¿qué sabes hacer?". La
respuesta dice si ese hub tiene fotos, mensajes, música, puente con Discord.
**El mod esconde lo que el hub no tiene**, en vez de mostrar un botón que no
hace nada.

Un server sin ninguna de las tres cosas no tiene hub, y **ahí WaveChat no se
mete**: el chat se ve y funciona como Minecraft normal. Es a propósito.
Alguien que también juega en un server de pruebas o en otra comunidad no
quiere que el mod le cambie el chat donde no tiene nada que ofrecer. Si igual
lo quieres prendido, `/wc here` lo prende en el server donde estás, y en `/wc`
> Servers está la lista.

En resumen, WaveChat está prendido cuando pasa **cualquiera** de estas:

- el server es MineWave (el mod ya viene sabiendo esas direcciones);
- el server anunció un hub (jar del server o registro DNS);
- tú lo agregaste con `/wc here` o `/wc hub`.

## Qué agrega el puente con Discord

Sin Discord, WaveChat está completo: fotos, mensajes, emotes y música
funcionan. Con el puente prendido:

- el chat se copia en los dos sentidos entre Minecraft y un canal de Discord;
- `@nombre` + Tab menciona a alguien de Discord, y le llega como ping de
  verdad;
- las fotos de Discord salen en el juego, y los videos con una vista previa
  que se mueve;
- las reacciones que pones en el juego salen en Discord, y al revés.

## Tu configuración y tus datos

- La configuración vive en `config/wavechat.json` en tu computadora, y en la
  pantalla que abres con `/wc`.
- Las caras y los emotes se guardan en `config/wavechat/` para que salgan al
  toque la próxima vez. `/wc media clear` vacía el caché de fotos.
- El mod busca actualizaciones en la dirección de WaveChat, nunca en el server
  donde juegas. Si haces clic, baja el jar nuevo, revisa su huella (SHA-256) y
  solo entonces reemplaza el viejo.

## Qué sale de tu computadora, y hacia dónde

- **Al hub del server donde juegas:** las fotos que tú mandas, tus mensajes
  privados, respuestas y reacciones, y las canciones que pides o compartes. El
  hub es de quien lleva ese server, y esa persona puede ver lo que pasa por ahí.
- **A Mojang:** la misma comprobación de cuenta que se hace al entrar a un
  server, para que nadie suba cosas con tu nombre. Tu contraseña no se manda.
- **A `mine.w4ve.xyz`:** la pregunta "¿hay versión nueva?", con tu versión de
  WaveChat. Solo en servers donde WaveChat está activo. Se apaga con
  `updateCheckEnabled: false` en `config/wavechat.json`.
- **Solo si usas la música:** se busca en YouTube y en catálogos como Deezer,
  iTunes y MusicBrainz. WaveChat te pregunta antes de bajar yt-dlp y ffmpeg. Si
  además aceptas ayudar (lo pregunta una vez, y empieza en no), tu computadora
  baja canciones que YouTube les negó a otros jugadores del server.
