# Cuando algo falla

Busca lo que te está pasando. Cada caso dice qué ocurre y qué hacer.

## El error con un código

> *You should not be seeing this. Tell virus what you were doing, and this:
> JOIN-BA9F*

Eso es WaveChat diciendo "esto es un bug, no es culpa tuya". **Dale clic al
mensaje**: el código queda copiado. Pégalo en Discord junto con lo que
estabas haciendo. El mismo código está en tu log al lado del detalle
completo, así nadie tiene que reproducir nada. Si el chat ya lo dejó atrás,
`/wc oops` lo vuelve a mostrar.

Los mensajes *sin* código (sin resultados, YouTube no quiso, nadie agregó esa
canción) son situaciones normales, no bugs.

## No pasa nada: ni lista de emotes, ni fotos

Lo más probable es que WaveChat esté **apagado en este server**. Solo se
prende solo en los servers que tienen un hub. Escribe `/wc here` para
prenderlo en el server donde estás, o revisa la lista en `/wc` > Servers.

¿Sigue sin pasar nada? Revisa que el jar sea de tu versión de Minecraft (el
nombre termina con ella, tipo `wavechat-5.1.0+1.21.4.jar`) y que Fabric API
también esté en `mods/`.

## Los emotes salen como cuadritos vacíos (▯)

- **Solo algunos**: son más nuevos que lo que tiene tu juego. `/wc sync`
  vuelve a traer la lista ya mismo.
- **Todos, en un server**: ese server no tiene un hub que te dé sus emotes,
  o un resource pack los está tapando. Prueba en otro server para comparar.
- **Los otros jugadores ven cuadritos**: no tienen WaveChat, y el server no
  manda un resource pack con las imágenes. No hay nada que arreglar de tu
  lado.

## "This server's WaveChat does not take images"

El hub del server tiene las fotos apagadas. Es decisión del server, no un
problema de tu juego. `/wc hub` (sin dirección) muestra qué hub estás usando
y qué ofrece, por ejemplo `upload, dm, music`.

## Una foto no se sube

- Revisa que puedas abrir la dirección del hub en el navegador (`/wc hub`
  sin dirección muestra cuál se está usando).
- Algunas redes de colegio, trabajo o de "navegación segura" bloquean el
  hub. WaveChat dice en el error qué parte de la conexión falló, y en
  MineWave puede pasarse a un espejo solito.
- Los archivos muy grandes se achican antes de mandarse; si igual falla,
  prueba con una foto más chiquita para descartar el tamaño.

## Música

| Lo que ves | Qué hacer |
| --- | --- |
| "falta yt-dlp" | acepta la oferta de bajarlo en la pantalla de Música |
| "sign in to confirm you're not a bot" o "403" | YouTube rechazó tu conexión. WaveChat actualiza yt-dlp una vez y le pide a otro jugador que te baje la canción. Espera unos segundos |
| no suena nada pero la canción "está sonando" | revisa el volumen de Música y General de Minecraft, y `/wc music vol` |
| en una Mac falta ffmpeg | `brew install ffmpeg` |
| la jam se desincroniza | sal y vuelve a entrar; la sala le dice a todos el segundo correcto |

## Los mensajes privados no llegan

- Los dos necesitan el mod y estar en servers que comparten el **mismo
  hub**. Un mensaje mandado en MineWave no le llega a alguien en un server
  que no tiene nada que ver.
- Los mensajes van atados a la cuenta de Minecraft. Si la otra persona se
  cambió el nombre hace poco, igual funciona: escríbele con su nombre nuevo.

## La actualización no se instaló

WaveChat baja el jar nuevo, revisa su huella y reemplaza el viejo. Si el jar
viejo está bloqueado (Windows), se borra cuando cierras el juego. Si ves dos
jars de WaveChat en `mods/`, borra el más viejo a mano: el juego te dice el
nombre en el chat.

## El juego se cae

1. Fíjate en el archivo más nuevo de `.minecraft/crash-reports/`.
2. Prueba una vez solo con Fabric API y WaveChat en `mods/`. Si no se cae,
   otro mod se está peleando con él: vuelve a meter los demás de a poquitos.
3. Repórtalo con el crash report adjunto.

## Dónde preguntar

- Preguntas y "¿esto es normal?": el
  [Discord de MineWave](https://discord.gg/keyy8As).
- Bugs: el mismo Discord, con el código de error o el crash report. (El
  código fuente es privado por ahora, así que no hay issue tracker público.)
