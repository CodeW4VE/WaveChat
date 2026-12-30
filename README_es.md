# WaveChat

[![Modrinth](https://img.shields.io/modrinth/dt/wavemotes?label=modrinth)](https://modrinth.com/mod/wavemotes)
![Minecraft](https://img.shields.io/badge/minecraft-1.21%20a%201.21.11-62B47A)
[![Licencia](https://img.shields.io/badge/licencia-MIT-blue)](LICENSE)

Un mod de cliente que agrega emotes, fotos, respuestas, mensajes privados y música compartida al chat de Minecraft.

![Llega una foto al chat. Clic derecho, Reply, y la respuesta cita el mensaje](docs/chat.gif)

*Una foto dentro del chat y una respuesta con clic derecho.*

[Tráiler](https://youtu.be/XGDlrXtEGco) · [Guía](https://docs.w4ve.xyz/es/guide/wavechat/) · [English](README.md) · [Changelog](CHANGELOG.md) · [Discord](https://discord.gg/keyy8As)

## Funciones

- **Emotes de una lista.** Escribes `:` y eliges, igual que los comandos
  `/`. Los emotes nuevos de la comunidad llegan sin actualizar el mod.
  [Más](docs/guide/es/playing.md#emotes)
- **Fotos y GIFs en el chat.** Ctrl+V a una captura y todos la ven.
  Recorta, dibuja, borra y compártela en un álbum del server sin salir del
  juego. [Más](docs/guide/es/playing.md#fotos-y-capturas)
- **Respuestas, reacciones, ediciones, menciones.** Clic derecho en un
  mensaje, como en Discord. [Más](docs/guide/es/playing.md#respuestas-reacciones-y-ediciones)
- **Mensajes privados que te esperan**, y te siguen entre servers.
  [Más](docs/guide/es/playing.md#mensajes-privados)
- **Música y jams.** Pones una canción en el juego; tus amigos se unen y
  la oyen desde el mismo segundo. [Más](docs/guide/es/playing.md#música)
- **Aspecto del chat.** Caras, la hora en la esquina, espacio entre
  personas. [Más](docs/guide/es/playing.md#deja-el-chat-como-te-guste)

![El selector de emojis, abierto junto al chat](docs/picker.jpg)

*El selector de emojis. Escribir `:` en el chat filtra la misma lista.*

## Instalación

1. Instala [Fabric Loader](https://fabricmc.net/use/) para Minecraft 1.21, 1.21.1, 1.21.4, 1.21.6 a 1.21.8, 1.21.10 o 1.21.11.
2. Pon [Fabric API](https://modrinth.com/mod/fabric-api) y el jar de WaveChat
   de tu versión en `.minecraft/mods`.
3. Abre el juego y escribe `/wc`.

WaveChat se prende solo en los
servers que tienen un hub de WaveChat (como
[MineWave](https://discord.gg/keyy8As)) y en los demás queda apagado; `/wc here`
lo prende en cualquier server.

## Cómo funciona

![El panorama completo](docs/guide/img/big-picture.svg)

El chat de Minecraft solo lleva texto, así que las fotos, los mensajes y la
música van a un pequeño servicio web (el **hub**) y por el chat solo pasa un
nombre corto. [La explicación completa](docs/guide/es/how-it-works.md) está en la guía.

## ¿Es seguro?

Todo el código está en este repositorio, y puedes compilarlo tú.

- **¿Discord o el navegador te avisó del archivo?** Lo hacen con cualquier `.jar`,
  tenga lo que tenga adentro. Bájalo de Modrinth o de los releases de aquí.
- **Usa dos programas, solo para la música, y pregunta antes.** yt-dlp y ffmpeg
  salen de sus propios releases de GitHub y se revisan contra la suma publicada
  ahí. Si YouTube te rechaza, WaveChat baja una copia más nueva de su yt-dlp.
- **Tu computadora baja canciones para otros solo si dices que sí.** Lo que hace es
  abrir una dirección de YouTube y compartir el audio. Por ahí nadie te puede
  mandar un programa.
- **Se actualiza solo cuando haces clic**, desde la dirección de WaveChat, y rechaza
  un archivo cuyo SHA-256 no coincide.

[Qué manda y a dónde](docs/guide/es/how-it-works.md)

## La guía

| Quiero... | Lee |
| --- | --- |
| entender qué pasa cuando mando una foto, un mensaje privado, una canción | [Cómo funciona](docs/guide/es/how-it-works.md) |
| saber cómo funciona cada mecánica por dentro, y por qué | [Por dentro](docs/guide/es/under-the-hood.md) |
| aprender todas las funciones | [Usar WaveChat](docs/guide/es/playing.md) |
| darle fotos, mensajes y música a mi propio server | [Montarlo en tu server](docs/guide/es/run-your-own.md) |
| arreglar algo | [Cuando algo falla](docs/guide/es/troubleshooting.md) |

La misma guía, más cómoda de leer, está en
**[docs.w4ve.xyz](https://docs.w4ve.xyz/es/guide/wavechat/)**. Lo que cambió en
cada versión está en el [changelog](CHANGELOG.md) (en inglés).

## Ayuda

- Preguntas: el [Discord de MineWave](https://discord.gg/keyy8As).
- Bugs: el mismo Discord. Si WaveChat te mostró un código de error (tipo
  `JOIN-BA9F`), inclúyelo: apunta directo al problema.

## Compilar desde el código

```bash
export JAVA_HOME=/ruta/a/jdk-21
./gradlew build                      # el jar de 1.21, en build/libs/
python3 tools/multiversion.py        # todas las demás versiones de Minecraft
```

`tools/README.md` explica las pruebas, que corren la lógica del mod y sus
mixins sin abrir el juego.

## Licencia

[MIT](LICENSE) © tvtvirus / CodeW4VE.

El jar no trae emotes de ninguna comunidad: cada server trae los suyos desde su
Discord. Las imágenes de emojis de Discord son
[Twemoji](https://github.com/jdecked/twemoji) (CC-BY 4.0), y las banderas
vienen de Noto Color Emoji (SIL Open Font License).
