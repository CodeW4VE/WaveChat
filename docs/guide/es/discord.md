# Conectar tu Discord

Esta página es para dueños de servers que ya tienen el hub andando
([Montar WaveChat en tu server](run-your-own.md)). Toma unos diez minutos y te
da:

- el mismo chat en Minecraft y en un canal de Discord, en las dos direcciones;
- **los emotes de tu Discord en el juego**, solos;
- que cada jugador elija a qué canal de Discord va una captura, con los
  permisos que tu Discord ya tiene.

## 1. Crea el bot

1. Abre el [portal de desarrolladores de Discord](https://discord.com/developers/applications)
   y aprieta **New Application**. El nombre que le pongas es el del bot.
2. Ve a **Bot**. Enciende **Message Content Intent** y guarda. Sin eso Discord
   rechaza al bot.
3. En esa misma página aprieta **Reset Token** y copia el token. Es una
   contraseña: no lo publiques en ningún lado.

## 2. Invítalo a tu Discord

Ve a **OAuth2 > URL Generator**, marca `bot` y `applications.commands`, y
después estos permisos:

| Permiso | Para qué |
| --- | --- |
| View Channels, Send Messages, Read Message History | el chat |
| Embed Links, Attach Files | fotos y capturas |
| Add Reactions, Use External Emojis | reacciones y emotes |
| Manage Webhooks | que cada jugador hable con su nombre y su cara |

Abre el link que te da y elige tu server. No necesita ser administrador. Si el
canal es privado, agrega también el bot a ese canal.

## 3. Dale el token a WaveChat

```sh
w4ve configure wavechat-server --all
```

Pega el token cuando lo pida. Te lista tus canales y roles por nombre: elige el
canal que va a reflejar el chat de Minecraft. Después:

```sh
w4ve restart
w4ve doctor
```

Escribe algo en el canal: aparece en el juego con `[dc]`.

## Tus emotes

No hay nada que importar a mano. El hub toma todos los emotes de tu Discord
cuando el bot se conecta, y otra vez cuando agregas o quitas uno (en cinco
minutos como mucho). Los jugadores escriben `:` y los ven.

Un emote que borras de Discord sale de la lista, y los carteles y libros que ya
lo usan conservan el dibujo.

## Quién puede mandar fotos

Hay dos direcciones y cada una tiene su regla.

**De Discord al juego.** Por defecto, quien pueda adjuntar archivos en el canal
del chat. Para dejarlo solo a algunos roles, elígelos en *Quién puede mandar
imágenes al juego*:

```sh
w4ve configure wavechat-server --all
```

**Del juego a Discord.** Cuando un jugador comparte una captura, WaveChat le
muestra los canales de Discord que *ese jugador* puede usar. Lo decides con los
permisos normales de cada canal en Discord:

| Quieres | Pon esto en Discord |
| --- | --- |
| que solo los builders publiquen en `#builds` | en `#builds`, quítale **Adjuntar archivos** a `@everyone` y dáselo al rol Builder |
| que nadie mande capturas a `#anuncios` | quítale ahí a `@everyone` **Enviar mensajes** o **Adjuntar archivos** |
| un canal que solo ve el staff | nada: a quien no lo ve no le sale en la lista |

Para que WaveChat sepa los roles de un jugador, tiene que vincular su cuenta
una vez: escribe `/link` en Minecraft, recibe un código y corre `/link` con ese
código en Discord. Mientras no lo haga, solo le salen los canales abiertos a
todos.

Si quieres que vincularse sea obligatorio, enciende *Exigir vincular Discord
antes de jugar* en los mismos ajustes. A quien no esté vinculado lo desconecta con un
código y las instrucciones.

## Si algo no funciona

| Lo que ves | Qué revisar |
| --- | --- |
| no cruza nada en ninguna dirección | **Message Content Intent** está apagado, o el token cambió. `w4ve logs wavechat-hub` dice cuál |
| los mensajes salen del bot y no de cada jugador | al bot le falta **Manage Webhooks** en ese canal |
| falta un canal en la lista de capturas | el jugador o el bot no pueden verlo, escribir o adjuntar ahí; o el jugador no ha usado `/link` |
| no aparecen los emotes | el bot tiene que estar en el Discord que los tiene; espera cinco minutos y mira `w4ve logs wavechat-hub` |
