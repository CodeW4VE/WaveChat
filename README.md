# WaveChat

[![Modrinth](https://img.shields.io/modrinth/dt/wavemotes?label=modrinth)](https://modrinth.com/mod/wavemotes)
![Minecraft](https://img.shields.io/badge/minecraft-1.21%20to%201.21.11-62B47A)
[![License](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

A client mod that adds emotes, pictures, replies, private messages and shared music to the Minecraft chat.

![A picture arrives in the chat. Right click, Reply, and the answer quotes the message](docs/chat.gif)

*A picture inside the chat, and a reply with right click.*

[Trailer](https://youtu.be/XGDlrXtEGco) · [Guide](https://docs.w4ve.xyz/guide/wavechat/) · [Español](README_es.md) · [Changelog](CHANGELOG.md) · [Discord](https://discord.gg/keyy8As)

## Features

- **Emotes from a list.** Type `:` and pick, the same as `/` commands. New
  community emotes arrive without updating the mod. [More](docs/guide/playing.md#emotes)
- **Pictures and GIFs in chat.** Ctrl+V a screenshot and everyone sees it.
  Crop, draw, delete and share to a server album without leaving the game.
  [More](docs/guide/playing.md#pictures-and-screenshots)
- **Replies, reactions, edits, mentions.** Right click a message, like on
  Discord. [More](docs/guide/playing.md#replies-reactions-and-edits)
- **Private messages that wait for you**, and follow you between servers.
  [More](docs/guide/playing.md#private-messages)
- **Music and jams.** Put a song on in game; friends join and hear it from
  the same second. [More](docs/guide/playing.md#music)
- **Chat layout.** Faces, time in the corner, spacing between people.
  [More](docs/guide/playing.md#make-the-chat-look-the-way-you-like)

![The emoji picker, open next to the chat box](docs/picker.jpg)

*The emoji picker. Typing `:` in the chat filters the same list.*

## Installation

1. Install [Fabric Loader](https://fabricmc.net/use/) for Minecraft 1.21, 1.21.1, 1.21.4, 1.21.6 to 1.21.8, 1.21.10 or 1.21.11.
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) and the WaveChat jar
   for your version in `.minecraft/mods`.
3. Start the game and type `/wc`.

WaveChat turns on by itself on servers that have
a WaveChat hub (like [MineWave](https://discord.gg/keyy8As)) and stays off
everywhere else; `/wc here` turns it on for any server.

## How it works

![The big picture](docs/guide/img/big-picture.svg)

Minecraft chat only carries text, so pictures, messages and music go to a
small web service (the **hub**) and only a short name for them travels
through chat. [The full explanation](docs/guide/how-it-works.md) is in the guide.

## Is it safe?

The whole source is in this repository, and you can [build it yourself](#building-from-source).

- **Discord or your browser warned you about the file?** They do that with every
  `.jar`, whatever is inside. Download it from Modrinth or from the releases here.
- **It runs two programs, only for music, and asks first.** yt-dlp and ffmpeg come
  from their own GitHub releases and are checked against the checksum published
  there. If YouTube turns you away, WaveChat gets a newer copy of its own yt-dlp.
- **Your computer downloads songs for other players only if you say yes.** Then it
  opens a YouTube address and shares the audio. Nobody can send you a program that way.
- **It updates only when you click**, from WaveChat's own address, and refuses a
  file whose SHA-256 does not match.

[What it sends, and where](docs/guide/how-it-works.md)

## The guide

| I want to... | Read |
| --- | --- |
| understand what happens when I send a picture, a DM, a song | [How it works](docs/guide/how-it-works.md) |
| know how each mechanic works inside, and why | [Under the hood](docs/guide/under-the-hood.md) |
| learn every feature | [Using WaveChat](docs/guide/playing.md) |
| give my own server pictures, DMs and music | [Run it on your server](docs/guide/run-your-own.md) |
| fix something | [When something goes wrong](docs/guide/troubleshooting.md) |

The same guide, nicer to read, is at **[docs.w4ve.xyz](https://docs.w4ve.xyz/guide/wavechat/)**.
What changed in each version is in the [changelog](CHANGELOG.md).

## Help

- Questions: the [MineWave Discord](https://discord.gg/keyy8As).
- Bugs: the same Discord. If WaveChat showed you an error code (like
  `JOIN-BA9F`), include it: it points straight at the problem.

## Building from source

```bash
export JAVA_HOME=/path/to/jdk-21
./gradlew build                      # the 1.21 jar, in build/libs/
python3 tools/multiversion.py        # every other Minecraft version
```

`tools/README.md` explains the test harness, which runs the mod's logic and
its mixins without opening the game.

## License

[MIT](LICENSE) © tvtvirus / CodeW4VE.

The jar carries no community emotes: each server brings its own from its
Discord. Discord emoji pictures are
[Twemoji](https://github.com/jdecked/twemoji) (CC-BY 4.0), and flags come from
Noto Color Emoji (SIL Open Font License).
