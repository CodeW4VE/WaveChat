# How WaveChat works

No code on this page. If you have ever used Discord, you already understand
most of it.

## The one idea behind everything

Minecraft chat can only carry **text**. It cannot carry a picture, a song or
a message for somebody who is offline. So WaveChat never tries to push those
through Minecraft. It puts them somewhere else and sends only a short **name**
for them through the chat.

Think of a coat check. You hand over your coat (the picture), you get a small
ticket with a number (the name), and anybody with the ticket can get the coat
back. The ticket fits in a pocket. The coat would not.

![The big picture](img/big-picture.svg)

There are four parts, and only the first one is required:

| Part | What it is | Who runs it |
| --- | --- | --- |
| **The mod** | the jar in your `mods/` folder | every player |
| **The hub** | a small web service that keeps pictures, messages, emotes and the music queue | the server owner |
| **The server jar** | the *same* jar in the server's `mods/`, telling games where the hub is | the server owner (optional) |
| **The Discord bridge** | copies chat between Minecraft and a Discord channel | the server owner (optional) |

## Four examples, start to finish

### 1. You send a picture

![The trip of a picture](img/picture-trip.svg)

1. You copy a picture and press **Ctrl+V** in chat (or drag the file onto the
   game). WaveChat shrinks it so it is not 12 MB, and shows you a preview with
   a box for a caption.
2. You press Enter. The picture goes to the **hub** over HTTPS, the same way a
   browser uploads a file. The Minecraft server never sees it.
3. The hub stores it under a name made from its contents (so the same picture
   sent twice is stored once) and answers with a short tag, like
   `[img:a1b2c3:800x450]`.
4. That tag goes through normal chat. Every player with WaveChat sees the tag,
   asks the hub for that picture, and draws it in their chat. A player without
   the mod just sees the tag as text. Nothing breaks for them.

**How does the hub know it is really you?** The server you are playing on
already knows who you are, because Mojang checked you when you joined. With
the server jar installed, the server signs a tiny note: "this is Steve, valid
for two minutes, once". The mod shows that note to the hub. Without the server
jar, the hub asks Mojang directly. Either way, nobody can upload pretending to
be you.

### 2. You type an emote

1. You type `:mon` and a list pops up with `:monke:`, `:monkaS:`...
2. You pick one. What goes into your message is a single special character,
   one that Minecraft fonts leave empty on purpose (the *private use area*).
3. Your game draws that character as the emote picture. So does every other
   player with WaveChat. On servers that also push a resource pack with those
   pictures, even players without the mod see the emote.

**Where do new emotes come from?** When you join, the mod asks the hub for its
emote list. If somebody added an emote on Discord this morning, you have it
now, without updating the mod. The jar carries no community emotes: each server
brings its own, and the last ones you had are kept for when its hub cannot be
reached.

### 3. You send a private message to somebody offline

1. You open messages (the mail button next to chat, or `/wc dm Steve`) and
   write.
2. The message goes to the hub, addressed to Steve's Minecraft account, not to
   his name (names change, accounts do not).
3. Tomorrow Steve joins, any server that uses the same hub. His mod asks the
   hub "anything for me?" and the message is there, with the whole
   conversation.

Messages are private from other players. They are not end-to-end encrypted:
whoever runs the hub could read them, the same as any Discord server owner.

### 4. You and a friend listen to the same song

1. You open **Music** (Escape menu, or the ♪ on the title screen), search
   "in rainbows" and press play.
2. Your computer downloads the song with **yt-dlp**, a free tool WaveChat
   offers to install for you once. The music plays on *your* computer.
3. The mod tells the hub: "playing this song, started at 19:02:10".
4. Your friend sees you in the **Jams** list and presses join. Their computer
   fetches the same song and starts it at the same second as yours. When you
   pause, skip or move the needle, the hub tells everyone in the jam.

The hub passes around only *which song* and *which second*. It does not need
to store or stream any music, which is why music costs a server almost
nothing. If somebody's computer cannot get a song (YouTube blocks some
connections), another player who agreed to help fetches it for them.

## How your game finds the hub

When you join a server, WaveChat looks for that server's hub in this order:

1. **The server jar** tells it directly. Nothing to configure for players.
2. **A DNS record** next to the server address. For `play.example.com` the
   mod looks at `_wavechat.play.example.com` and finds
   `hub=https://chat.example.com`.
3. **You told it**, once, with `/wc hub https://chat.example.com`.

Then it asks the hub one question, `/hello`: "what can you do?". The answer
says whether that hub has pictures, messages, music, a Discord bridge. **The
mod hides whatever the hub does not have**, instead of showing a button that
does nothing.

A server with none of the three has no hub, and **WaveChat stays out of the
way there**: the chat looks and behaves like plain Minecraft. That is on
purpose. Somebody who also plays on a test server or on another community
does not want the mod rewriting chat where it has nothing to offer. If you
want it on anyway, `/wc here` turns it on for the server you are on, and `/wc`
> Servers keeps the list.

In short, WaveChat is on when **any** of these is true:

- the server is MineWave (the mod comes knowing those addresses);
- the server announced a hub (server jar or DNS record);
- you added it yourself with `/wc here` or `/wc hub`.

## What the Discord bridge adds

Without Discord, WaveChat is complete: pictures, messages, emotes and music
all work. With the bridge on:

- chat is copied both ways between Minecraft and a Discord channel;
- `@name` + Tab mentions a Discord member, and it becomes a real ping;
- pictures from Discord show up in game, and videos get a moving preview;
- reactions you add in game appear on Discord, and the other way round.

## Your settings and your data

- Settings live in `config/wavechat.json` on your computer, and in the screen
  you open with `/wc`.
- Faces and emotes are cached in `config/wavechat/` so they show at once next
  time. `/wc media clear` empties the picture cache.
- The mod checks for updates at WaveChat's own address, never at the server
  you play on. If you click, it downloads the new jar, checks its fingerprint
  (SHA-256), and only then replaces the old one.

## What leaves your computer, and where it goes

- **To the hub of the server you play on:** the pictures you choose to send,
  your private messages, replies and reactions, and the songs you ask for or
  share. The hub belongs to whoever runs that server, and they can see what
  goes through it.
- **To Mojang:** the same account check that happens when you join a server, so
  nobody can upload things under your name. Your password is never sent.
- **To `mine.w4ve.xyz`:** the question "is there a newer version?", with your
  WaveChat version. Only on servers where WaveChat is on. Turn it off with
  `updateCheckEnabled: false` in `config/wavechat.json`.
- **Only if you use music:** searches go to YouTube and to catalogs like Deezer,
  iTunes and MusicBrainz. WaveChat asks before it downloads yt-dlp and ffmpeg.
  If you also say yes to helping (it asks once, and starts as no), your computer
  downloads songs YouTube refused to other players on the server.
