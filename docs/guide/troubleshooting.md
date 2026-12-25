# When something goes wrong

Find your symptom. Each entry says what is happening and what to do.

## The error with a code

> *You should not be seeing this. Tell virus what you were doing, and this:
> JOIN-BA9F*

That is WaveChat saying "this is a bug, not you". **Click the message**: the
code is copied. Paste it in Discord along with what you were doing. The same
code is in your log next to the full detail, so nobody has to reproduce
anything. If the chat already scrolled away, `/wc oops` shows it again.

Messages *without* a code (no results, YouTube refused, nobody added that
song) are normal situations, not bugs.

## Nothing happens at all: no picker, no pictures

WaveChat is probably **off on this server**. It only turns on by itself on
servers that have a hub. Type `/wc here` to turn it on for the server you are
on, or check the list in `/wc` > Servers.

Still nothing? Make sure the jar is for your Minecraft version (the file name
ends in it, like `wavechat-5.1.0+1.21.4.jar`) and that Fabric API is in
`mods/` too.

## Emotes show as empty squares (▯)

- **Only some emotes**: they are newer than what your game has. `/wc sync`
  fetches the list again right now.
- **All of them, on one server**: that server has no hub to give you its
  emotes, or a resource pack is covering them. Try another server to compare.
- **Other players see squares**: they do not have WaveChat, and the server
  does not push a resource pack with the pictures. Nothing to fix on your side.

## "This server's WaveChat does not take images"

The server's hub has pictures turned off. It is the server's choice, not a
problem with your game. `/wc hub` (with no address) shows which hub you are
using and what it offers, for example `upload, dm, music`.

## A picture does not upload

- Check that you can open the hub address in a browser
  (`/wc hub` with no address shows which one is in use).
- Some school, work or "safe browsing" networks block the hub. WaveChat
  reports which part of the connection failed in the error, and on MineWave it
  can fall back to a mirror by itself.
- Very large files are shrunk before sending; if it still fails, try a
  smaller picture to rule out the size.

## Music

| Symptom | What to do |
| --- | --- |
| "yt-dlp is missing" | accept the offer to download it in the Music screen |
| "sign in to confirm you're not a bot" or "403" | YouTube refused your connection. WaveChat updates yt-dlp once and asks another player to fetch the song for you. Wait a few seconds |
| no sound but the song is "playing" | check Minecraft's Music and Master volume, and `/wc music vol` |
| on a Mac, ffmpeg is missing | `brew install ffmpeg` |
| the jam drifts apart | leave and join again; the room tells everyone the right second |

## Private messages do not arrive

- Both of you need the mod and must be on servers that share the **same
  hub**. A message sent on MineWave will not reach somebody on an unrelated
  server.
- Messages are tied to the Minecraft account. If the other person changed
  their name recently, it still works: write to them by their new name.

## The update did not install

WaveChat downloads the new jar, checks its fingerprint and replaces the old
one. If the old jar is locked (Windows), it is deleted once the game closes.
If you see two WaveChat jars in `mods/`, delete the older one by hand: the
game tells you its name in chat.

## The game crashes

1. Note the newest file in `.minecraft/crash-reports/`.
2. Try once with only Fabric API and WaveChat in `mods/`. If it does not crash,
   another mod is fighting with it: add the others back a few at a time.
3. Report it with the crash report attached.

## Where to ask

- Questions and "is this normal?": the [MineWave Discord](https://discord.gg/keyy8As).
- Bugs: the same Discord, with the error code or the crash report. (The
  source code is private for now, so there is no public issue tracker.)
