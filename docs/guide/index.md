# WaveChat guide

WaveChat makes Minecraft chat feel like a modern chat app: emotes you pick
from a list, pictures and GIFs right in the chat, replies and reactions,
private messages that wait for you, and music you can listen to together.

This guide is for two kinds of people. Pick yours:

> **I just want to play.** Install the mod and go to [Using WaveChat](playing.md).
> You need nothing else: no account, no setup.
>
> **I run a server and want this for my players.** Read [How it works](how-it-works.md)
> first (ten minutes, no code), then [Run it on your server](run-your-own.md).

## What goes where

| You are... | You install | Where |
| --- | --- | --- |
| a player | the WaveChat jar + Fabric API | your `.minecraft/mods` folder |
| a server owner (basic) | nothing, or the same jar | the server's `mods/` folder (optional) |
| a server owner (full) | the WaveChat hub, with one command | a machine you control (a VPS) |

The **same jar** works on a player's game and on a server. On a server it
only does one thing: it tells players' games where your hub is.

## What you get

- **Emotes**: type `:` and a list pops up, the same as `/` commands. Your
  community's emotes, plus 1900+ standard emoji if you want them.
- **Pictures in chat**: Ctrl+V a screenshot or a GIF and everyone sees it.
  Screenshots from the game go out without leaving the game.
- **Replies, reactions and edits**: right click a message, like on Discord.
- **Private messages** that arrive even if the other person was offline.
- **Music**: put a song on from inside the game, and listen along with others
  from the same second (a *jam*).
- **A chat that looks better**: faces next to names, time in the corner,
  spacing between people, a compact background.

## The pages

1. [How it works](how-it-works.md): the whole system explained with
   pictures and examples. Start here if you are curious or run a server.
2. [Under the hood](under-the-hood.md): every mechanic, how it works, and the
   problem each odd detail solved.
3. [Using WaveChat](playing.md): every feature, by what you want to do.
4. [Run it on your server](run-your-own.md): the hub, step by step.
5. [Connect your Discord](discord.md): the bot, your emotes, and who can send
   pictures where.
6. [When something goes wrong](troubleshooting.md): problems by symptom.

Questions and bug reports go to the [MineWave Discord](https://discord.gg/keyy8As).
For a bug, include the code WaveChat shows you (more on that in
[troubleshooting](troubleshooting.md)).
