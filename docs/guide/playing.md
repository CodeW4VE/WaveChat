# Using WaveChat

WaveChat turns itself on for servers that have a hub (MineWave, and any server
that announces one). Everywhere else it stays out of the way, and `/wc here`
turns it on for the server you are on. Features that need the hub (pictures,
messages, music) only appear where the hub offers them.

## Install it

1. Install [Fabric Loader](https://fabricmc.net/use/) for your Minecraft
   version (1.21, 1.21.1, 1.21.4, 1.21.6 to 1.21.8, 1.21.10 or 1.21.11).
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) and the WaveChat jar
   for your version in `.minecraft/mods`.
3. Start the game. Type `/wc` in chat: if the settings screen opens, you are
   done.

From then on, WaveChat updates itself: when a new version is out it tells you
in chat, and one click installs it for the next start.

## Emotes

**Type `:` in chat.** A list opens above the chat box, the same one `/`
commands use. Keep typing to filter (`:sku` finds `:skull:`), then click one
or use the arrows and Tab.

```
you type:     gg :monke:
everyone sees: gg 🐒   (the community's monke emote, drawn as a picture)
```

- **The picker button**: the little wave next to the chat box opens a grid of
  every emote, with a search box.
- **Discord emoji**: 1900+ standard ones (`:fire:`, `:skull:`) are off by
  default so the list stays short. Turn them all on in `/wc`, or add only the
  few you use.
- **Emotes from other Discord servers**: right click one in chat and choose
  save. It shows up in your picker from then on.
- **On signs**: a small button next to Done opens the picker. Typing
  `:name:` on a sign stays as text on purpose.
- **In commands**: `/msg`, `/tell`, `/w`, `/r`, `/me` turn `:name:` into
  emotes in the message part, never in the player name.

## Pictures and screenshots

| You want to | Do this |
| --- | --- |
| send a picture you copied | **Ctrl+V** in chat, write a caption if you like, Enter |
| send a file from your computer | drag it onto the game window with chat open |
| send a screenshot you just took | press F2 as usual, then open **Pictures** (the shelf in the pause menu, or a key you bind in Controls) |
| crop or draw on it first | open it in Pictures and use the tools above it |
| look at a picture bigger | click it in chat |
| delete screenshots from disk | in Pictures, click the bin twice; Ctrl+click picks several and Delete twice removes them |
| share it with the whole server for good | press **A** on it: it goes to the **server album** (Pictures > Server album) |

GIFs move. Videos sent from Discord show their first seconds moving with a
"▶ 0:25" badge; click to watch the whole video in your browser.

## Replies, reactions and edits

**Right click any message** for the menu: reply, react, copy, edit (your own
messages only), save emote, open the picture.

- **Reply fast**: Shift + right click a message.
- **Reply from the keyboard**: with chat open, Shift + ↑ picks the message
  above (again to go further), Shift + ↓ comes back, Esc lets go. What you
  already typed stays.
- **React**: right click > React... and pick an emote. Click your reaction
  again to take it back. With the Discord bridge on, it shows on Discord too.
- **Mentions**: type `@na` and press Tab to pick a Discord member. It turns
  into a real ping on Discord.

A reply to a whisper stays a whisper: it goes to that person, never to public
chat.

## Private messages

Open them with the **mail button** next to chat, `/wc dm`, or `/wc dm Steve`
to go straight to Steve. You can also right click a player's line in chat.

- Messages wait for people who are offline, and follow everyone between the
  servers that share a hub.
- `/r <message>` answers the last private conversation.
- Conversations are split by day ("Today at 14:32", "Yesterday at 23:14"), and
  several lines in a row from the same person share one bubble.

## Music

Open **Music** from the Escape menu (or the ♪ on the title screen).

1. Type a song or an album, or paste a YouTube, Spotify or VK Music link.
2. Press play. The first time, WaveChat offers to download **yt-dlp** (and
   ffmpeg if needed) with a progress bar. That is the tool that fetches songs.
3. Albums open as a record: **Play album**, **Queue album**, or the + on one
   song. The queue survives closing the game.

**Jams** are listening together. The **Now** tab shows what everybody is
playing; press join and you hear the same song from the same second. Pause,
skip and the needle are shared: the jam is one record player for everyone in
it. Give a jam a name and it becomes a **group**, with its own chat, still
there tomorrow.

Useful commands: `/wc music invite` (a clickable invite in chat),
`/wc music vol 50`, `/wc music stop`.

## Make the chat look the way you like

`/wc` > Chat > **Chat look...**:

| Setting | What it does | Default |
| --- | --- | --- |
| Space between people | a thin gap when somebody else starts talking, like Discord | on |
| Space between every message | a gap after every message | off |
| Compact background | the dark box hugs each message instead of the whole width | off |
| Time in the corner | a small HH:mm on each message (hides Tweakeroo's `[HH:mm:ss]`) | off |
| Faces | the head of whoever wrote | off |
| Slide-in messages | new lines slide in from the left | off |
| Keep chat on /server | changing server in a network keeps the chat | on |

## Commands

| Command | What it does |
| --- | --- |
| `/wc` | open the settings (also `/wavechat`) |
| `/wc dm [player]` | open private messages |
| `/wc music` | open music; `invite`, `stop`, `vol <%>`, `seek <s>`, `fwd`, `back` |
| `/wc sync` | fetch new emotes from the hub right now |
| `/wc hub` | show this server's hub and what it offers |
| `/wc hub <address>` | tell WaveChat where this server's hub is |
| `/wc here` | turn WaveChat on for the server you are on (it stays off on servers it does not know) |
| `/wc update` | check for a new version now |
| `/wc notes` | show what changed in this version |
| `/wc oops` | show the last error code again (see [troubleshooting](troubleshooting.md)) |
| `/wc media clear` | empty the picture cache |
| `/r <message>` | answer your last private conversation |

Every setting is also in `config/wavechat.json`, but the `/wc` screen is the
easy way: Tweakeroo-style On/Off switches with a description under each.

## Advanced: change the size of Discord emoji

The Discord emoji share one size (a server's own emotes have a fixed one). The
jar is a zip: open `assets/wavechat/font/emoji.json` inside it and change every
`"height": 16` to the size you want (bigger number, bigger emotes).
`"ascent"` moves them up or down; `ascent = height - 5` is a safe rule.
Restart the game.

Building from source, one command does it:

```bash
python tools/set_emote_size.py 20      # height 20, ascent 15
./gradlew build
```
