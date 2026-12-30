# Guía de WaveChat

WaveChat hace que el chat de Minecraft se sienta como una app de chat de
verdad: emotes que eliges de una lista, fotos y GIFs dentro del chat,
respuestas y reacciones, mensajes privados que te esperan, y música que
escuchas junto con otros.

Esta guía es para dos tipos de personas. Elige la tuya:

> **Solo quiero jugar.** Instala el mod y ve a [Usar WaveChat](playing.md).
> No necesitas nada más: ni cuenta, ni configurar nada.
>
> **Tengo un server y quiero esto para mis jugadores.** Lee primero
> [Cómo funciona](how-it-works.md) (diez minutos, sin código) y después
> [Montarlo en tu server](run-your-own.md).

## Qué va dónde

| Eres... | Instalas | Dónde |
| --- | --- | --- |
| jugador | el jar de WaveChat + Fabric API | tu carpeta `.minecraft/mods` |
| dueño de server (básico) | nada, o el mismo jar | la carpeta `mods/` del server (opcional) |
| dueño de server (completo) | el hub de WaveChat, con un comando | una máquina que controles (un VPS) |

El **mismo jar** sirve en el juego de un jugador y en un server. En el server
hace una sola cosa: le dice al juego de cada jugador dónde está tu hub.

## Qué trae

- **Emotes**: escribes `:` y sale una lista, igual que con los comandos `/`.
  Los emotes de tu comunidad, y más de 1900 emojis normales si los quieres.
- **Fotos en el chat**: Ctrl+V a una captura o un GIF y todos lo ven. Las
  capturas del juego se mandan sin salir del juego.
- **Respuestas, reacciones y ediciones**: clic derecho en un mensaje, como en
  Discord.
- **Mensajes privados** que llegan aunque la otra persona estuviera
  desconectada.
- **Música**: pones una canción desde el juego y otros la escuchan contigo
  desde el mismo segundo (una *jam*).
- **Un chat más bonito**: caras al lado de los nombres, la hora en la
  esquina, espacio entre personas, fondo compacto.

## Las páginas

1. [Cómo funciona](how-it-works.md): todo el sistema explicado con dibujos y
   ejemplos. Empieza aquí si te da curiosidad o si tienes un server.
2. [Por dentro](under-the-hood.md): cada mecánica, cómo funciona, y el
   problema que resolvió cada detalle raro.
3. [Usar WaveChat](playing.md): cada función, según lo que quieras hacer.
4. [Montarlo en tu server](run-your-own.md): el hub, paso a paso.
5. [Conectar tu Discord](discord.md): el bot, tus emotes y quién puede mandar
   fotos y a dónde.
6. [Cuando algo falla](troubleshooting.md): los problemas según lo que ves.

Las preguntas y los bugs van al [Discord de MineWave](https://discord.gg/keyy8As).
Para un bug, incluye el código que te muestra WaveChat (más sobre eso en
[cuando algo falla](troubleshooting.md)).
