# Usar WaveChat

WaveChat se prende solo en los servers que tienen un hub (MineWave, y
cualquier server que anuncie uno). En los demás no se mete, y `/wc here` lo
prende en el server donde estás. Las funciones que necesitan el hub (fotos,
mensajes, música) solo aparecen donde el hub las ofrece.

## Instalarlo

1. Instala [Fabric Loader](https://fabricmc.net/use/) para tu versión de
   Minecraft (1.21, 1.21.1, 1.21.4, 1.21.6 a 1.21.8, 1.21.10 o
   1.21.11).
2. Pon [Fabric API](https://modrinth.com/mod/fabric-api) y el jar de WaveChat
   de tu versión en `.minecraft/mods`.
3. Abre el juego. Escribe `/wc` en el chat: si se abre la pantalla de
   configuración, listo.

De ahí en adelante WaveChat se actualiza solo: cuando sale una versión nueva
te avisa en el chat, y con un clic queda instalada para la próxima vez que
abras el juego.

## Emotes

**Escribe `:` en el chat.** Se abre una lista encima de la caja del chat, la
misma que usan los comandos `/`. Sigue escribiendo para filtrar (`:sku`
encuentra `:skull:`) y elige con un clic, o con las flechas y Tab.

```
escribes:   gg :monke:
todos ven:  gg 🐒   (el emote monke de la comunidad, dibujado como imagen)
```

- **El botón de emotes**: la olita al lado de la caja del chat abre una
  cuadrícula con todos los emotes y un buscador.
- **Emojis de Discord**: más de 1900 normales (`:fire:`, `:skull:`) vienen
  apagados para que la lista no sea eterna. Préndelos todos en `/wc`, o
  agrega solo los que usas.
- **Emotes de otros servers de Discord**: clic derecho en uno en el chat y
  guárdalo. Desde ahí sale en tu lista.
- **En carteles**: un botoncito al lado de Listo abre la lista. Escribir
  `:nombre:` en un cartel se queda como texto a propósito.
- **En comandos**: `/msg`, `/tell`, `/w`, `/r`, `/me` convierten `:nombre:`
  en emotes en la parte del mensaje, nunca en el nombre del jugador.

## Fotos y capturas

| Quieres | Haz esto |
| --- | --- |
| mandar una foto que copiaste | **Ctrl+V** en el chat, escribe algo si quieres, Enter |
| mandar un archivo de tu compu | arrástralo encima de la ventana del juego con el chat abierto |
| mandar una captura que acabas de tomar | F2 como siempre, después abre **Capturas** (la repisa del menú de pausa, o una tecla que asignes en Controles) |
| recortarla o dibujarle encima antes | ábrela en Capturas y usa las herramientas de arriba |
| ver una foto más grande | clic en ella en el chat |
| borrar capturas del disco | en Capturas, clic dos veces en la papelera; Ctrl+clic elige varias y Supr dos veces las borra |
| compartirla con todo el server para siempre | aprieta **A**: se va al **álbum del server** (Capturas > Álbum del server) |

Los GIFs se mueven. Los videos que mandan desde Discord muestran sus primeros
segundos moviéndose con una etiqueta "▶ 0:25"; con un clic ves el video
entero en el navegador.

## Respuestas, reacciones y ediciones

**Clic derecho en cualquier mensaje** para el menú: responder, reaccionar,
copiar, editar (solo tus mensajes), guardar emote, abrir la foto.

- **Responder rápido**: Shift + clic derecho en el mensaje.
- **Responder con el teclado**: con el chat abierto, Shift + ↑ elige el
  mensaje de arriba (otra vez para ir más atrás), Shift + ↓ vuelve, Esc
  suelta. Lo que ya escribiste se queda.
- **Reaccionar**: clic derecho > Reaccionar... y elige un emote. Clic otra
  vez en tu reacción para quitarla. Con el puente de Discord prendido, sale
  en Discord también.
- **Mencionar**: escribe `@no` y aprieta Tab para elegir a alguien de
  Discord. Le llega como ping de verdad.

Una respuesta a un susurro sigue siendo susurro: le llega a esa persona,
nunca al chat público.

## Mensajes privados

Ábrelos con el **botón del sobre** al lado del chat, `/wc dm`, o
`/wc dm Steve` para ir directo a Steve. También puedes darle clic derecho a
la línea de un jugador en el chat.

- Los mensajes esperan a quien está desconectado, y siguen a todos entre los
  servers que comparten un hub.
- `/r <mensaje>` responde la última conversación privada.
- Las conversaciones se separan por día ("Hoy a las 14:32", "Ayer a las
  23:14"), y varias líneas seguidas de la misma persona van en una sola
  burbuja.

## Música

Abre **Música** desde el menú de Escape (o la ♪ de la pantalla de inicio).

1. Escribe una canción o un álbum, o pega un link de YouTube, Spotify o VK
   Music.
2. Dale play. La primera vez, WaveChat te ofrece bajar **yt-dlp** (y ffmpeg
   si hace falta) con una barra de progreso. Esa es la herramienta que
   consigue las canciones.
3. Los álbumes se abren como un disco: **Tocar álbum**, **Encolar álbum**, o
   el + en una sola canción. La cola sobrevive a cerrar el juego.

Las **jams** son escuchar juntos. La pestaña **Ahora** muestra lo que todos
están escuchando; le das a unirse y oyes la misma canción desde el mismo
segundo. La pausa, los saltos y la aguja son compartidos: la jam es un solo
tocadiscos para todos los que están adentro. Ponle nombre a una jam y se
vuelve un **grupo**, con su propio chat, y sigue ahí mañana.

Comandos útiles: `/wc music invite` (una invitación con clic en el chat),
`/wc music vol 50`, `/wc music stop`.

## Deja el chat como te guste

`/wc` > Chat > **Aspecto del chat…**:

| Opción | Qué hace | Por defecto |
| --- | --- | --- |
| Espacio entre personas | un espacio fino cuando empieza a hablar otra persona, como en Discord | prendido |
| Espacio entre todos los mensajes | un espacio después de cada mensaje | apagado |
| Fondo compacto | el fondo oscuro abraza cada mensaje en vez de todo el ancho | apagado |
| Hora en la esquina | un HH:mm chiquito en cada mensaje (esconde el `[HH:mm:ss]` de Tweakeroo) | apagado |
| Caras | la cabeza de quien escribió | apagado |
| Mensajes que entran deslizando | las líneas nuevas entran desde la izquierda | apagado |
| Conservar chat en /server | cambiar de server en una red no borra el chat | prendido |

## Comandos

| Comando | Qué hace |
| --- | --- |
| `/wc` | abre la configuración (también `/wavechat`) |
| `/wc dm [jugador]` | abre los mensajes privados |
| `/wc music` | abre la música; `invite`, `stop`, `vol <%>`, `seek <s>`, `fwd`, `back` |
| `/wc sync` | trae los emotes nuevos del hub ya mismo |
| `/wc hub` | muestra el hub de este server y lo que ofrece |
| `/wc hub <dirección>` | le dice a WaveChat dónde está el hub de este server |
| `/wc here` | prende WaveChat en el server donde estás (en los que no conoce se queda apagado) |
| `/wc update` | busca una versión nueva ahora |
| `/wc notes` | muestra qué cambió en esta versión |
| `/wc oops` | vuelve a mostrar el último código de error (ver [cuando algo falla](troubleshooting.md)) |
| `/wc media clear` | vacía el caché de fotos |
| `/r <mensaje>` | responde tu última conversación privada |

Todas las opciones también están en `config/wavechat.json`, pero la pantalla
de `/wc` es la forma fácil: interruptores On/Off estilo Tweakeroo, con una
explicación debajo de cada uno.

## Avanzado: cambiar el tamaño de los emoji de Discord

Los emoji de Discord comparten un tamaño (los emotes de cada server tienen uno
fijo). El jar es un zip: abre
`assets/wavechat/font/emoji.json` adentro y cambia cada `"height": 16` por
el tamaño que quieras (número más grande, emotes más grandes). `"ascent"` los
sube o baja; `ascent = height - 5` es una regla segura. Reinicia el juego.

Si lo compilas tú, un comando lo hace:

```bash
python tools/set_emote_size.py 20      # height 20, ascent 15
./gradlew build
```
