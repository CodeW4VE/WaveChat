# Changelog

## 5.1.1

- Fixed: some GIFs from Discord (one shared from Twitter/X, for example) showed "Image failed. Click to open it" even though they open fine in a browser. They carry one stray byte that WaveChat did not forgive.
- For server owners, with WaveChat Server 1.1.1: the **server album** works on your own hub too. Before, the **A** button there sent the picture to the public chat instead. Operators can delete any picture.
- New guide page: connect your Discord, bring its emotes, and choose who can send pictures and where.

## 5.1.0

- **Chat survives /server.** Moving between servers of a network (Velocity's `/server`) used to wipe the whole chat. It stays now, like it does when you only change dimension. Settings > Chat > **Keep chat on /server** (on by default) if you prefer the old way.
- **Delete screenshots from the game.** In Pictures (and on the shelf of the pause menu) each screenshot has a bin: click it twice and it is gone from disk. In the gallery, Ctrl or Shift+click picks several, and pressing Delete twice removes them all.
- **Server album.** The **A** button on a screenshot adds it to a folder the whole server shares. Pictures > **Server album** shows everyone's: open it full size, save it to your own screenshots, or delete the ones you added. On a server without an album the button says so and nothing breaks.
- **Updating cleans up after itself.** Until now every update left the old jar behind as `.jar.disabled` (four WaveChats in one mods folder, PyraLeft counted). The old jar is deleted now (on Windows, the next time you start the game), and the first start of 5.1 sweeps the `.disabled` copies earlier updates left. Only WaveChat jars at your version or older are touched; anything else in `mods/` is never opened.
- Fixed (music): when YouTube answered "403 Forbidden" the song just stopped. YouTube does that at random, about one time in four on the connection we measured, so WaveChat now fetches the same song a second way (HLS) and it just plays. If that is refused too, it updates yt-dlp once and then asks another player to fetch it for you.
- **No emotes in the jar.** The emotes you see are the ones the server you play on publishes from its Discord, and only those. The 87 MineWave pictures that came inside are gone; on MineWave they still arrive from its hub. Standard Discord emoji stay.
- Fixed: on a server with a hub, icons from that server's own resource pack (ranks, menus) could show as empty boxes.
- For server owners: the option that turns `:name:` into an emote for players without the mod reads your own list now, `config/wavechat/server-emotes.json`.
- **Your computer only downloads songs for others if you say yes.** Until now, having yt-dlp was enough. The music screen asks once, the answer starts as no, and it can be changed in Music > **...** > **Download songs for others**.
- **Community servers (native chat) look like WaveChat again.** On a server that announces a WaveChat hub, chat was drawn by plain Minecraft: no faces, no spacing, no time in the corner. WaveChat draws it now, with right click, replies, reactions and "jump to the original" working on its own rows.
- **For server owners: why community chat is off.** When a server's community chat cannot start (an http address, a hub that is down, a missing pairing), ops now get a line in chat when they join that says why, with the fix (click to copy) and a link to the page that explains it. When it starts working again, ops online hear that too. Everybody else sees nothing new.
- Native chat: lines from Discord carry the author's Discord picture, like on MineWave.
- Native chat: a player's name takes their scoreboard team colour, as in plain chat (players on the same server).
- Native chat: emotes in lines from the hub (`:name:`) show as the emote, not as text.
- Fixed (native chat): a reply or an edit with an emote reached Discord and players without the mod as a strange character instead of `:name:`.
- Fixed: on a server on your own computer (localhost) with a hub, "WaveChat is off here" could show up for a moment while the hub was still connecting.
- **In your language.** Everything WaveChat shows follows your game's language: English, or Spanish if your game is in Spanish. Native chat, your profile, `/wc music stats` and some error messages were in Spanish for everyone.
- **Discord spoilers stay covered.** On community servers a spoiler, text or picture, arrives covered: click it to see it. Players without the mod read `[spoiler]`.
- **Updates only come from WaveChat's own address.** A server could name the file an update was downloaded from. It cannot any more, and an update without a SHA-256 fingerprint is refused.
- Linux (Wayland): pasting a picture no longer takes the focus away from the game, and Ctrl+V works with a file copied in the file manager.
- Fixed: `/wc`, `/wc dm`, `/wc music`, `/wc notes` and `/wc music invite` did nothing. The screen opened and the chat, closing right after the command, closed it again. They open now.
- Fixed (1.21.6 to 1.21.11): titles and labels were missing from WaveChat's screens (the native chat title, "No friends or conversations yet", the settings title and more). From 1.21.6 Minecraft does not draw text whose colour has no transparency value, and ours had none.
- Fixed (1.21.6 to 1.21.11): the Messages, Music and Jams tabs were almost unreadable on the messages screen.
- Fixed (1.21.11): spoilers, animated emotes and pictures inside chat lines did not work at all on 1.21.11; the part that draws each line never loaded.
- Fixed: "What changed" showed the notes of 4.9.14 since 5.0.0. It shows this version's now, and a release can no longer go out with old notes.
- `/wc music stats` on a server with music off says so, instead of an error asking you to report it. Private messages say in words when Minecraft did not sign you in, and the message no longer covers the tabs.
- When Mojang's login servers hiccup, editing a message, sending a picture, the server album and private messages try again once on their own. If Mojang is still down, they say so ("Mojang's login servers did not answer") instead of "Couldn't edit it: Status: 503" (PyraLeft).

## 5.0.5

- Fixed (1.21.6 to 1.21.8): server emotes newer than the mod showed as a box (▯), in chat and in the emote list. The ones that came inside the jar were fine, which is why only some of them broke. Several 5.0 pieces were switched off on these versions for the same reason, and are on now.
- Fixed (1.21.11): drawing a scaled-down image in chat could crash the game.
- 1.21.6 to 1.21.11: emotes on signs keep their colours, and button labels that are too long shrink to fit instead of being cut off, like on 1.21 and 1.21.4.

## 5.0.4

- **Video previews.** A video sent from Discord shows its first seconds playing in chat, with a "▶ 0:25" badge so it does not pass for a GIF. Click it (or right click > **Open video**) to watch the whole thing in your browser. Big videos used to arrive as a bare link: the bridge downloaded the whole file and gave up past 12 MB; now it reads only the first seconds, whatever the size.
- **Search box in the emote picker.** Typing always filtered the picker, but nothing said so (the only hint was the tab title turning into `:abc`). There is a box under the tabs now that says "Type to search..." and shows what you type. Works in chat, on signs and in React....
- Fixed: letters typed to search the picker could also end up in the chat box behind it.
- Fixed: searching followed a QWERTY keyboard whatever your layout was; it uses the letters you actually type now.
- Fixed: a message from Discord with a line break (Shift+Enter) showed the face of a Minecraft player with that name instead of the sender's Discord avatar.

## 5.0.3

- Fixed: the same image could go out twice. Pressing Ctrl+V twice (or holding it) stacked two "send image" windows; after sending the top one, the one below came back without text and Enter sent it again. Now the same image never opens twice, and sending always returns to chat.
- **Tab in the image text.** In the text that goes with an image, Tab completes names like in chat: with `@` it lists Discord members (and the ping works), without it the players online. Shift+Tab goes back. Typing `@` shows the same little list chat shows.
- **React with MineWave emotes.** React... has two tabs now: **Emotes** (the server's own, which also live on the Discord server) and **Discord** (the regular emojis). It opens on Emotes and remembers the last one.

## 5.0.2

- Fixed: a reply written from Discord showed no profile picture (the quoted line came first, so it was not recognised as a Discord line).
- Fixed: on a reply, the face is taken from the sender's own line; a `<...>` inside the quoted text is no longer mistaken for the sender.
- Clearing the media cache (`/wm media clear` and the settings button) also clears saved Discord profile pictures.

## 5.0.1

- **React from the game.** Right click a message in chat > **React...** opens the emoji picker; the reaction goes to Discord and everyone in game sees it under the message. Click it again to take it back.
- **Flags show up.** Flag emoji (🇨🇷, 🇮🇱...) used to show as two loose letters, in reactions and in messages from Discord. They are drawn now, from Noto Color Emoji (SIL Open Font License, included as `flags-OFL.txt`).
- **A face on every message.** With faces on, each message gets its head again, also when the same person writes several in a row (it used to show once per group, so a burst of lines looked like nobody had written them). The space between people stays.
- **Discord profile pictures.** Lines from Discord (`[dc]`) show the sender's Discord avatar where a player line has its face. The server sends the picture with the message; only pictures from Discord's own CDN are downloaded.

## 5.0.0

- **Chat look** (Settings > Chat > Chat look...):
  - **Space between people** (on by default): a thin 3 px gap only when someone else starts talking, like Discord. Messages in a row from the same person stay together.
  - **Space between every message**: a gap after each message, whoever wrote it.
  - **Compact background**: the dark box hugs each message, with a thin bar on the left, instead of covering the whole chat width.
  - **Time in the corner**: a small HH:mm at the top right of each message. If Tweakeroo adds `[HH:mm:ss]` in front, that prefix is hidden in chat (the log keeps it). With compact on, the time sits right after the message so the background still hugs the text.
  - **Faces**: the head of whoever wrote, once per group. Works with Chat Heads installed too (WaveChat draws the chat itself, so Chat Heads cannot). People writing from another server of the network (relayed chat) get their face too; lines relayed from Discord do not, since a Discord name is not a Minecraft account. On a reply the face sits next to the name, not next to the quoted line.
  - **Faces are remembered**: names and skins found once are kept on disk (`config/wavechat/faces.tsv`), so they show at once next time without asking Mojang again. Skins are checked again after 3 days, names after a week.
  - **Slide-in messages**: new lines slide in from the left and fade in.
- **New logo**: a pixel art wave. It is the mod icon and the emote button in the chat bar (it was ":)").
- **Replies show up at once.** A reply used to appear about two seconds after you sent it, once it came back from Discord and the server. It is drawn straight away now, with your team colour and emotes, and the real line takes its place; if sending fails it goes away and your text goes back to the box.
- **Jam notices**: when someone else in your jam puts on a song, moves it, pauses or resumes, a line under the music widget says who (on the action bar if the widget is hidden).
- **Music on every player's computer.** A server whose hub only runs jams no longer has to keep songs: each player fetches the song with yt-dlp and plays it locally, and the server only says what plays and from which second. MineWave keeps its song cache as a fallback. Without yt-dlp or ffmpeg you get a plain explanation instead of "HTTP 404".
- **ffmpeg from the music screen.** On a server that keeps no songs, the music screen offers to download ffmpeg (Windows ~93 MB, Linux ~65 MB, from yt-dlp's builds, checked against their published checksum). It works as soon as it lands, no restart. On a Mac: `brew install ffmpeg`.
- `:name:` in the free text of `/msg`, `/tell`, `/w`, `/me`... goes out readable for players without the mod, like plain chat.
- Fixed: on MineWave, animated emotes in chat stayed frozen and emotes newer than the jar showed as a box. Chat there uses its own font (so resource packs cannot cover emotes) and the live emotes were not answering for it.
- Fixed: a rare crash when another mod writes to the chat from its own thread while WaveChat rebuilds it.
- Everything from 4.9.6 to 4.9.15 is in here too (4.9.11-4.9.15: MMM chat on the SMP, the tunnel hint, resource packs no longer covering emotes, team colour on replies, and the chat no longer crashing when another mod adds lines from its own thread). From 4.9.6-4.9.10: emoji in their own font, emotes on signs from a button and in colour, animated emotes on signs, VK Music lists and the new music controls, and animated emotes that leave a resource pack's own pictures alone.

## 4.9.15

- **Fixed a chat crash** when another mod (chat translators, Essential...) adds lines from its own thread while the chat is drawn. The chat now draws from a copy and skips a frame instead of crashing.

## 4.9.14

- **Fixed resource packs covering MineWave emotes in chat.** Our emotes start at U+E000, the same private characters resource packs use for their icons, and a pack you install wins over the mod inside the default font. Redstone Tweaks draws its container guides on U+E001-U+E015, so 21 emotes (`:flyingstone:` among them) showed a huge timing table instead. On MineWave, chat now looks up the emotes bundled in WaveChat first; everywhere else in the game (container titles, tooltips) the pack still wins, and on other servers nothing changes.
- Replies keep the team colour of the name when the Discord bridge edits the line (`edited:true`); `ChatEdit.withBody` keeps the prefix with its style instead of rebuilding it as plain text. Ported from 5.0.0.
- The release notes screen only shows Update when a newer version exists; otherwise Done stands alone. Ported from 5.0.0.

## 4.9.13

- Added the two fixes below to the in-game release notes in English and Spanish. Update notices can now show the summary provided by the update server.

## 4.9.12

- Joining through the MineWave tunnel? If WaveChat is off on localhost, click “Turn it on here” or type /wc here to see photos and use chat features.

## 4.9.11

- With the official MMM mod installed, local SMP chat now shows the full message. MMM still shows its mining counter on plain player names.

## 4.9.10

- ⚠️ **Fixed animated emotes showing up on top of a resource pack's own pictures.** Our emotes use the first private characters of the font (U+E000 onwards), which is exactly where resource packs put their own icons. Since 4.9.8 WaveChat recognised an emote by that character alone, so a pack with a picture on the same character got one of our GIFs painted over it, stretched to its size: a redstone pack showed the MineWave logo and a grinning face next to containers and tooltips. WaveChat now only animates the pictures that are actually its emotes, and leaves every other font alone.
- The same in chat: an icon a server or pack draws in its own font is no longer swapped for an emote that happens to share its character.

## 4.9.9

- Music playback controls use consistent monochrome pixel symbols with tooltips and narration labels.
- Public VK Music playlists and albums can be opened and queued in order. Metadata comes from VK and audio is matched on YouTube, without a VK account. Private libraries and individual VK track links are not supported.
- The music-tool installation offer no longer overlaps an open album title.

## 4.9.8

- ⭐ **Animated emotes now move everywhere, not just in chat.** Signs, books, scoreboards, name tags and text displays used to show the first frame of a GIF emote, because the font only knows that one picture. WaveChat now writes the frame that is due straight into the font's own texture, so anything that draws the emote draws it moving. Only players with the mod see it move, and only on servers where WaveChat is active; everybody else sees the still emote as before.
- Turning animated emotes off in the settings, or leaving the server, puts the emotes back to a still frame.

## 4.9.7

- ⚠️ **Fixed ▶, ⬆, ❤, ✔, © and friends turning into coloured emoji all over the game.** The pictures for Discord emoji lived in Minecraft's default font, which is the font of everything: signs, scoreboards, server messages, other mods. Anybody with WaveChat saw emoji on signs that nobody put there. They now live in their own font (`wavechat:emoji`) and only WaveChat's own text asks for it: chat, private messages, reactions, the emote picker and the chat box. Everywhere else those characters look exactly like vanilla.
- **Emotes on signs now come from a button, not from typing.** A small button next to Done opens the emote picker (with search) and puts the emote where the cursor is. Typing `:name:` on a sign no longer converts anything on Done, so a sign says what you wrote. Only MineWave emotes are offered there, because a sign is read by people without the mod and the server resource pack is what draws them.
- **Emotes on signs keep their colours.** Minecraft tints every glyph with the sign's text colour, black by default, so an emote came out as a black silhouette. With the mod they are drawn in their own colours; without it, dyeing the sign white shows the colours to everybody.
- **Fixed a server's emotes showing as empty boxes after coming from another server.** If the emotes of the server you joined were already cached, nothing loaded them, because they were "up to date". They are loaded now whenever the ones on screen belong to a different server.

## 4.9.6

- **Shortcodes such as `:eyes:` now become the right emoji consistently.** The fix from the unpublished 4.9.5 is included, and replies and edits expand shortcodes on send just like ordinary chat.
- **Emotes work inside the message part of chat commands.** `/msg`, `/tell`, `/w`, `/r`, `/me`, `/teammsg`, `/tm` and `/say` expand shortcodes and offer emote suggestions while leaving player names and other commands alone.
- **A reply to a private message stays private.** Right-click a whisper to answer its sender or open the conversation, and use `/r` to answer the last person you exchanged private messages with.
- **Shift + Up and Shift + Down choose a message to answer.** The selected message is highlighted and brought into view while your draft stays in the input box.

## 4.9.0

- **Private messages are now dated the way a chat should date them.** A conversation is broken into days by a dated rule, so a message read at a glance no longer looks like it arrived today when it arrived on Thursday, and each one carries `Today at 14:32`, `Yesterday at 23:14` or its date next to the name. Times were already there; what was missing was the day they belonged to.
- **Messages sent one after another are read as one.** Several lines from the same player within five minutes keep a single header and share one bubble, so a burst of three looks like somebody talking rather than three separate arrivals.

## 4.8.0

- **Uploading a screenshot no longer asks Mojang who you are.** The client used to invent a session and have the hub check it with Mojang, which meant every upload depended on Mojang being reachable and on the hub keeping its own copy of the whitelist. The server you are already playing on knows both things for certain, so it signs a short note saying who you are: two minutes, single use, and useless to anybody who did not just join.
- **A server that installs nothing behaves exactly as it did.** With no note to be had, the client falls back to the old route, so nothing breaks for a server without the companion.
- The four copies of the old dance are now one (`Proof.obtain()`), and a hub with no shared secret refuses notes instead of believing them.

## 4.7.0

- ⭐ **The same jar now works on a server too.** Drop it in the server's `mods/` and it tells every player who has WaveChat where this server's WaveChat is, so nobody needs a DNS record or a command for it. One file to download, not two, and a server that installs it and changes nothing behaves exactly like a server without it.
- **Optionally, `:shortcode:` becomes the emote for everybody**, including players with no mod at all, because the message is rewritten as it passes through the server. Off by default: what travels is a glyph, and a glyph only becomes a picture if the font reached that player, so turning it on without a resource pack would trade a readable `:monke:` for an empty square. There is a cap on how many one message may carry, which is the kind of limit only a server can actually enforce.
- **Optionally, a quoted reply is checked against what was really said.** A reply travels as ordinary text so that people without the mod can read it, which has always meant anybody could type one by hand and make it look like somebody said something they never said. The server is the only thing that knows what was actually said. A quote nobody can find keeps its words and loses the arrow, so it reads as a claim rather than a quotation; nothing is ever deleted, and somebody whose quote merely scrolled out of memory is not called a liar.
- **Its config is one small file with the reasons written inside it** (`config/wavechat/wavechat-server.json`), written once and never rewritten, so anything you add to it stays.

## 4.6.0

- **WaveChat now asks the server it just joined where its WaveChat lives**, instead of carrying one address inside it. Until now the five addresses it uses (emotes, images, uploads, music, updates) were single fields pointing at MineWave, which is fine for exactly one server in the world: the moment a second one runs WaveChat, one of the two is wrong for everybody. A server publishes a DNS TXT record at `_wavechat.<its host>` saying where its WaveChat is, the mod finds it on the way in, and asks what it can do.
- **The mod hides what a server does not have** rather than showing a button that quietly does nothing: a server without music has no music, a server without a Discord bridge says so.
- **`/wc hub <address>`** for whoever cannot use DNS for it (a bare IP, or a name somebody else controls). It is asked straight away, so a wrong address is found out then and not the next time somebody tries to send a picture.
- **Nothing changes for anybody already using it.** The old addresses stay as the fallback, so an install that has been talking to MineWave for months keeps talking to MineWave.
- **Music now goes through the server you are on too**, so a server with its own WaveChat serves its own music instead of everybody's client reaching for the same place.
- **A server that says it does not take images says so in words**, in the chat, at the moment you try, instead of failing as a network error half a minute later.
- Everything in the mod that is about one particular community now lives in **one file** (`Preset.java`). It is all defaults now rather than anything required, and having the line be one file instead of fifty scattered lines is what makes it possible to hand this to somebody else.
- ⚠️ **Fixed emotes from one server showing up under another server's names.** Every manifest numbers its emotes from `U+E000` upwards, so two servers that never heard of each other hand out the same codepoints to different pictures. With one shared cache, joining one after the other left the names of the first sitting over the font of the second: you typed `:monke:` and somebody else's emote came out, with nothing to tell you. Each server now has its own cache, and the names of the one you left are dropped when you arrive somewhere else. It could not happen while the mod only ever talked to one place, and it became possible the same day this version did.
- **Nobody re-downloads anything for it.** The emotes already on your disk are moved into their folder the first time, not fetched again.
- Careful about what counts as a WaveChat: half the internet answers 200 to everything, so a hub has to say what software it is. A captive portal, a parked domain and an antivirus proxy are all refused, with a check for each.

## 4.5.1

- **Fixed the mod refusing to load on 1.21.1.** The jar built for 1.21 asked the game for exactly 1.21, so anyone on 1.21.1 was stopped at the launcher with "requires version 1.21 of Minecraft, but only 1.21.1 is present". Nothing about the mod ever needed the difference: the 1.21 jar now covers 1.21 and 1.21.1.

## 4.5.0

- **If YouTube will not serve your computer, somebody else's fetches the song for you.** It decides connection by connection who it talks to, and the person turned away could listen to whatever others had added but never add anything themselves. The request is left with the server, the next player who can fetch picks it up in passing, and the song turns up a few seconds later. Nothing plays on their side and nothing is asked of them.
- **yt-dlp updates itself once when it gets turned away.** That failure is usually not the connection at all, it is a copy from before YouTube last changed something. Only our own copy, only after a real failure, once an hour.
- **Fixed a song repeating for ever at the end.** The room went on announcing a track after it had finished, so a client rejoined it at a point past the last note, it ended instantly, and it was joined again.
- **Fixed the room being dragged backwards by whoever was catching up with it.** Following a song means downloading it, which takes seconds, and during those seconds that client is still playing the previous one while already counting as up to date. Its next beat therefore read as somebody deliberately choosing the old track, and the room went back. It now says what it is on its way to, so nobody can undo a change they are in the middle of accepting.
- **Fixed jams falling apart under the people in them.** A room that went briefly empty was gone, so somebody still in it asked for a room that no longer existed and was answered with a different one or with none. A room that anybody still names now comes back with the same key.

## 4.5.0

- **If YouTube will not serve your computer, somebody else's fetches the song for you.** It decides connection by connection who it talks to, and there is nothing the person turned away can do about it: they could listen to whatever others had added and never add anything themselves. The request is now left with the server, the next player who can fetch picks it up in passing, and the song turns up a few seconds later. Nothing plays on their side and nothing is asked of them.
- **yt-dlp updates itself once when it gets turned away.** That failure is usually not the connection at all, it is a copy from before YouTube last changed something, and it ships fixes constantly. Only our own copy, only after a real failure, once an hour. A yt-dlp you pointed the setting at yourself is left alone.

## 4.4.0

- **Pause is the room's pause.** In a jam everybody hears the same thing, so stopping stops the music rather than one person's copy of it, and carrying on picks up where it was held for everyone. It used to be yours alone, which was the wrong call.

## 4.3.1

- **A song somebody else puts on starts within a few seconds, not twenty.** Whoever chooses says so at once, but everybody else only found out when they next asked, and that was every fifteen seconds. While you are sharing a room with somebody, the mod now asks every two and a half.
- **The song reaches the server sooner too.** Sharing used to wait for the local conversion to finish just to work out how long the track was, and every second of that was a second the others could not start. The server measures it itself.

## 4.3.0

- **Errors that are actually bugs say so, and carry a code.** "You should not be seeing this. Tell virus what you were doing, and this: JOIN-BA9F" — click it and the code is copied, ready to paste in Discord. The same code goes into the log next to the full detail, so a screenshot and a log file line up without anybody reproducing anything. `/wc oops` brings back the last one when the chat has scrolled away.
- Things that are not bugs keep saying what they always said: nobody has added that song, YouTube will not talk to this computer, no results. Being asked to report normal use is how people learn to ignore reports.
- **Clicking a song you did not mean to no longer traps you.** Picking another one now takes over instead of waiting for the first to finish downloading.
- **Fixed the needle snapping back when you moved it twice.** A seek is not a change of track, so the room kept the old instant and pulled everyone, including whoever moved it, back where they were.
- **Pause works.** Holding the needle stops the clock, the room read that as a huge seek and pulled you back: it paused for a second and carried on by itself. Pausing is yours alone now, and you catch up when you let go.
- **You can change the song while you are in somebody's jam.** Telling apart "I am choosing this" from "I have not heard about the change yet" needs both signals, and only one was being used, so anybody who had just followed a change was pulled straight back.
- **The record stops flickering at the end of a song.** A jam went on announcing the track after everybody had stopped, so a client with nothing playing rejoined a song that had already finished, once a second, forever.
- **A song joined from an invitation shows its name** instead of a video id, even when the invitation did not carry one.

## 4.2.1

- **Fixed an album emptying its own queue one song at a time, and the record in the corner flickering at the end of a track.** Whether a finished track had already started the next one was kept in a flag, and a flag can be put down by anything: pressing play while a finished song was still on screen let that same dead track pull song after song. It is tied to the track itself now, which cannot be raced.
- The time no longer runs past the end of a song. The length comes from whoever described it and the audio is whatever the file turned out to be, so "9:52 / 9:44" was two honest numbers disagreeing.

- **Fixed songs you had already played never reaching the server.** Playing one from your own cache skipped sharing entirely, so anybody joining you got nothing, went to YouTube themselves, and whoever's connection YouTube did not like was told to "sign in to confirm you're not a bot" in the middle of the chat. A song is now offered to the server whether it was just fetched or not.
- **Joining waits for the person sharing** instead of racing them. They upload in the background, so joining a second later used to land in the gap.
- **Errors from the download tool are said in words.** Its own wording, wiki link and all, was being printed into the game's chat.
- A song already converted is stored as it arrives rather than encoded a second time.

## 4.2.0

Now on 1.21.10 as well, so every version the server supports is on the
same release again.

Everything here came out of two people actually sitting in a jam together.

- **You can be in a jam without anything playing.** Walking in from an invitation and not managing to play the song left you outside the room as far as the server was concerned, so saying anything answered "you are not in that jam" with the room's name at the top of the screen.
- **Pressing stop no longer throws you out of the room.** Stopping means you are not listening; leaving is now its own button, next to the others.
- **A song somebody else put on shows its name**, not its YouTube id.
- **Changing the song, and moving the needle, reach the others at once** instead of on the next heartbeat — up to fifteen seconds of two people hearing different halves of the same record.
- **Dragging the needle no longer breaks the jam.** Everyone follows the move without fetching anything, so a shared seek is instant.
- **When a song ends by itself, only one person moves the room on.** Everybody advancing their own queue split a jam into as many songs as there were people, because those queues are not the same list.
- **A pasted playlist opens instead of playing at you**, YouTube or Spotify, the same as a searched record: play it, queue it, or take the one song you wanted.

## 4.1.1

- **Fixed songs never reaching the server, so pressing somebody's invitation answered "HTTP 404" for a song they were plainly listening to.** A track taken off a record arrives with a name and no length, and every share was being turned away for it. Nothing had been shared for the last twenty minutes of 4.1.0.
- Joining a jam now fetches the song the same way as playing one: from the server if it is there, and from your own machine if it is not.

## 4.1.0

- **My groups.** The Jams screen now has two sides: **Now**, what is playing this second, and **My groups**, the named jams you belong to — still there when nobody is listening, with what was said in them and a count of what you have not read. Walking into one wakes it up.
- **Fixed songs from an album showing no progress bar and no time left.** They arrive from the record without a length of their own, and the two places meant to fill that in both had a hole: the length column on an album page is a different shape from the title column, and a track already on disk was being treated as one still arriving.
- **Records play without a gap between songs.** A track used to wait for the sound card to empty before saying it was over, so the next one started from silence. Albums are made with songs that run into each other, and that hole was ruining them. Measured: the next song starts writing 11 ms after the last one ends, with half a second still playing.

## 4.0.1

- Fixed the second song of a queue starting wherever the first one had got to, and the clock running past the end of the track.
- Album covers now show for records found through YouTube Music, which is most of them.
- Fixed searching while a record was open leaving that record's buttons floating over the new results.
- What you have typed no longer disappears when you switch tabs, so pressing **Albums** searches for the same words instead of nothing.

## 4.0.0

**WaveChat plays music.** Everything below arrived between 3.8.2 and here; if you are updating from there, this is the whole of it.

- **Put a song on from inside the game.** Type a name or paste a link in the Music screen (Escape → Music, or the ♪ on the title screen). It plays for you, and anyone else on the server can listen along from the same second.
- **Jams.** See what everyone is listening to and join any of it with one click. Give a jam a name and it becomes a group: it survives the song changing, it has its own chat, and it is still there tomorrow with what was said in it.
- **Albums and a queue**, with drag to reorder, and a queue that survives closing the game.
- **Spotify links work** — paste a track or a record and it plays.
- Adding a song needs `yt-dlp`; the mod offers to fetch it for you, once, with a progress bar. Without it you can still play anything somebody else has added.

### Also in this release

- **Searching now asks YouTube Music.** Typing a song name used to answer with music videos, lyric reuploads, live versions and covers; it now answers with the song, from the label's own upload. Searching "smells like teen spirit" gives Nirvana instead of a Rockin'1000 cover. If you want a cover or a live version, paste its YouTube link and it plays exactly that.
- **Albums are looked up in MusicBrainz.** Searching "in rainbows" used to list YouTube playlists, so the name under each one was whoever built the list. Now it says Radiohead, 2007, and opening it gives the ten songs in their order with their real lengths.
- **Album covers**, square, in the list and above the record when you open one.
- **Fixed a crash**: reaching Messages from the title screen killed the game, because the chat autocomplete reads a player that is not there yet. Tabs that need other people are now greyed out when there is no world.
- **Fixed a song picked out of an album never playing.** It was looked up by name only when its turn came up in the queue, so clicking one directly asked YouTube for a video with no id at all.
- **Adding a song is faster** when your computer can convert audio: it plays as soon as it is ready here, and the server gets its copy in the background, instead of sending it up and pulling it back down.
- The gap between two songs is gone: the sound card is kept open between tracks rather than reopened for each one (measured: 5 ms instead of 60-100).
- **The queue survives closing the game**, with the second the current song had reached. Nothing starts on its own.

## 3.23.0

- **Opening an album shows you the record instead of putting it on.** Pressing one used to do two things at once without asking: start the first song and queue the other twelve. Now it opens, and you choose: **Play album**, **Queue album**, or the + on any single song to take just that one.
- The + on an album in the results still queues the whole thing straight away, for when you already know that is what you want.

## 3.22.0

- **Pause.** There was only stop, so pausing a song lost it. Pause holds your place; stop puts the record away, and they are separate buttons because they are separate things.
- **Next and previous.** ⏭ drops this song and starts what is queued; ⏮ starts this one again, or goes back to the last one if it only just began.
- **Songs in the queue can be dragged** into a different order, instead of pressing ▲ over and over.
- **Spotify links work.** Paste a track or an album and it plays: Spotify gives the real title, the real artist and the running order of the record, and the audio comes from where audio can actually be had. That is exactly what the music bots on Discord do with a Spotify link — no account, nothing to register.
- **Better sound.** The conversion every track goes through was set below what YouTube hands over — 119 kbps out of a 134 kbps source, which is compressing something that was already compressed. It is now 171 kbps, so what you hear is limited by the source rather than by us. Songs added from here on; anything already on the server keeps the older conversion.
- A track queued from Spotify is looked up **when its turn comes**, not all at once, so a thirteen track record starts playing in seconds instead of after thirteen searches.

## 3.20.0

- **Jams can be named, and a named jam has its own chat.** Call one "metal" and it becomes a place: people join it on purpose, it survives the song changing, and there is somewhere to talk about the record that just came on. What is said there stays there — not the public chat, not Discord, not the other servers.
- A named jam **does not swallow whoever happens to play the same song**. You get into one because you chose to, not because your needle landed in the same second as somebody else's.
- It also **outlives being empty for a few minutes**, so changing a record or stepping away does not delete the place you made.
- **A ♪ button on the title and server-list screens.** Leaving a world does not stop the music, which is the right half of that choice; what was missing was a way to reach it from out there, since the record in the corner only shows in game.

## 3.19.0

- **Fixed an album emptying its own queue and playing itself out of order.** The flag saying "fetching the next song" was dropped in the same tick it was raised, and fetching is not instant: a twentieth of a second later the same finished track pulled another song, and another. A fourteen track record drained its queue in under a second and fourteen downloads raced, so whichever won played. That is why records came out shuffled and the queue looked deleted.
- **The gap between songs is gone.** With the queue fetched ahead of time the change is now 3 ms instead of ten seconds of silence.
- **The Music screen remembers which tab you were on**, and opens on the Queue when there is one. Coming back to check which track was playing used to land you on Songs, which looked like the album had been thrown away.
- **Songs in the queue can be moved up and down**, with ▲ ▼ next to the ✕. Reordering used to mean emptying the queue and building it again.
- **The friends list shows what people are listening to**, across servers, and the button next to them plays it from the same second. It says "Listen along" when they have something on and "Listen together" when you do.

## 3.18.0

- **A + on every result** puts a song at the end of the queue instead of on top of what is playing. Clicking a row still plays it now; before, that was the only thing a click could do, and it threw away whatever you were listening to.
- **What is queued is fetched before its turn.** A song nobody has added costs about ten seconds; paid between two songs of a record that is ten seconds of silence, so the next two are downloaded while the current one plays. A tick next to a queued song means it will start instantly.
- **It says where the music comes from**: "from YouTube" over the results, and on the card for what is playing ("from YouTube" or "on this computer"). Everything here is YouTube, and there was no way to know that from inside the game.
- Queueing a whole record no longer clears the queue if something is already playing.

## 3.17.0

- **Jams.** A tab that shows what everybody is listening to right now and puts you in it with one click. Two people listening together are one jam and two people listening to the same song on their own are two, so you pick which one to join rather than which song to play.
- **Tabs at the top.** Messages, Music and Jams are one row now, on every one of our screens. Music used to be reachable only from the pause menu, and jams did not exist.
- **"Listen together" in a private message.** Sends what you are playing to that person, and it arrives as a button that starts it from the same second, not as a line of gibberish.
- **Albums are something you search for**, not a trick you had to be told about. The Albums tab looks for records: pick one and the first song plays while the rest queue up. Pasting a playlist link still works.
- **A Queue tab** that shows what is waiting. Click a song to play it now, or the cross to drop it. Putting on an album takes you there, so you can see where those twelve songs went.
- **The record in the corner says it can be moved**, once, the first time music ever plays. The button that does it is called "Move record" now and sits with the other things you do to the screen, instead of among the playback controls where it looked like it moved the song.
- `/wc music stats`: what has been played on this server, who plays most, who brings the most in, and who listens together. Kept out of the way on purpose; the point is that it is now being **recorded** at all.

## 3.16.0

- Fixed a song failing with "HTTP 404" right after it had been added, and staying broken for hours. Asking whether the server had it left a "no" cached at the edge for four hours, so the answer to the same question ten seconds later, with the song sitting complete on the server, was still "no". Errors are no longer cacheable, and a track that has just been uploaded is asked for past every cache in the way.
- Music starts playing while it is still arriving. A nine minute song is eight megabytes and there was no reason to watch a status line while they landed: measured against the server, the needle now drops after 0,4 s instead of 2,5 s.
- Searching is nearly three times faster. It asks YouTube directly (0,5 s) instead of starting yt-dlp for every search (1,8 s, of which 0,7 s was the tool unpacking itself), and the connection is opened while the Music screen is, so even the first search does not pay for it.
- Searching now works without yt-dlp installed. You still need it to bring in a song nobody has added, and pasting a link of a song somebody else already added now plays it instead of searching for its address.
- A song nobody has added yet says so, instead of showing an HTTP error.

## 3.15.0

- Adding a song no longer needs anything but yt-dlp. The audio is downloaded as it comes and the server turns it into what Minecraft can play, because converting needs ffmpeg and on Windows that is another 73 to 162 MB on top: nobody should have to download a video toolkit to put a song on.
- The record can be moved. **Move** in the Music screen lets you drag it anywhere, set how solid it is, or turn it off entirely. Its position is kept as a share of the window, so changing your GUI scale does not leave it off screen.
- A quiet line under the record shows who else is listening to the same thing. No message, no sound, nothing to join or leave: stop listening and you are off the list within a minute.

## 3.14.0

- Albums. Paste the link of a record or a playlist and the first song plays while the rest wait their turn, up to fifty. No list to confirm: being asked "which of these twelve?" after pasting an album would be missing the point.
- A queue, which is what makes that possible. When a song ends the next one starts on its own; pressing stop still means stop, and a song that cannot be fetched is skipped rather than ending the album.
- The queue is shown in the Music screen when there is nothing else in the list.

## 3.13.0

- Adding songs no longer means installing anything by hand. If your computer cannot fetch music yet, the Music screen offers to download the tool it needs (about 30 MB) with one button and a progress bar. It never happens on its own, and what arrives is checked against the checksum published with it before it is allowed to run: a file that does not match is deleted.

## 3.12.2

- Fixed songs failing to convert with "ffprobe and ffmpeg not found" even though both are installed. yt-dlp was being handed the bare name instead of a real path, and it does not look things up the way we do.
- An **Invite** button next to what is playing, so asking others to listen along is not a command nobody would ever find.

## 3.12.1

- Searching now offers you five results to pick from instead of playing the first hit. The same words return a song, a cover, a live version and a couple of film clips, so choosing was worth the extra click.
- Enter searches. Typing and then reaching for the mouse was the kind of small friction that makes something feel unfinished.
- Fixed a song that was not on the server yet being cached as if it were: the download never checked whether the server actually sent audio, so a 404 page was saved as the track and that song could then never play. What comes back is now checked before anything is written, and anything already saved that is not audio is thrown away.
- Fixed the six emotes that share a name with a Discord emoji showing up twice again in autocomplete. The fix for the name clash and the check for duplicates were using the same list, and they are not the same question.

## 3.12.0

- Songs are now fetched by the computer of whoever puts them on, and shared with the server from there. YouTube turns away anything coming from a datacentre address, so the server could not fetch a thing; from a home connection the same request simply works, with no account and nothing to renew. Once a song has been added it lives on the server, so everyone else hears it even after that person leaves.
- Adding a song needs `yt-dlp` installed on your computer. Without it you can still play anything somebody else has already added: typing a name searches what is on the server.
- Where `yt-dlp` lives can be set by hand if it is somewhere unusual; otherwise the usual places are checked.

## 3.11.1

- You can now type the name of a song instead of hunting for its link, which is how a music bot is meant to be used. A link still works if you paste one.
- The Music screen got a proper card for what is playing: cover, title, artist and a progress bar you can click, with the search box below it like a chat line.
- Errors from the server now arrive in plain words instead of the raw output of a download tool.

## 3.11.0

- Any song, from a link. Paste one into the Music screen and it plays: the server gets it ready once and everybody downloads the same file, so the second person to ask for it starts instantly. Only people on the whitelist can ask, and the identity is proved through Mojang, the same way sending an image already worked.
- Listening together, invited from the chat. `/wc music invite` drops a line in the chat bar; anybody with the mod sees a **Listen along** button and starts on the same second, even if they join a minute late. There is no room to create and nothing kept on any server: the invitation carries the track and the instant it started, and that is the whole session. Without the mod the line still reads as who is listening to what, and it crosses to Discord like any other message.
- Fixed a seek being handed around half a second early. The reference instant was worked out before the sound card had opened, so everybody who followed a seek ended up ahead of whoever made it.

## 3.10.3

- Fixed the first second of every track being lost. Playing chased a session clock, and opening the sound card takes about a second, so the needle landed wherever the card happened to finish. Chasing is right only when joining something already playing, and that is now a separate thing.
- The Discord tab no longer shows rows of empty squares. Of the 1913 emojis in the catalogue the mod ships art for 1410; Minecraft's own font has no emoji at all, so the other 503 were drawn as the missing-glyph box. Only the ones with a picture are offered now.

## 3.10.2

- Fixed `/wc music play` never finding a file whose path starts with `~`. The `~` is a shell thing, expanded before a program ever sees it, so pasting a path that works in a terminal handed the game a folder literally named "~". Paths relative to your home and bare file names now work too, looked up in your music folder.
- New Music button in the pause menu, next to Messages: what is playing, a progress bar you can click to move the needle, volume, and the tracks found on your machine. Typing a file path into a command was fine for testing and no way to put a song on.
- Fixed our emotes stealing the name of a Discord one. `:EyEs:` is the MineWave emote and `:eyes:` is the 👀, and six pairs collide like that today, `:monkey:` among them, so an exact spelling now always wins and both are reachable. The startup log lists the pairs, so adding an emote that collides is something you find out on purpose rather than when somebody types the wrong one.
- The Discord tab no longer offers emojis this client cannot draw. They travel as plain Unicode and Minecraft's font covers only part of it, so the rest showed up as rows of little boxes with a hex number inside. Which ones work depends on the resource packs each person has, so it is now asked, on the spot, to the font actually in use.

## 3.10.1

- Fixed names losing the bracket that closes them: `<lucasdr88> hi` was being drawn as `<lucasdr88hi`. Discord quotes were painted by removing their `> ` marker, and since the name in a chat line carries its own colour, the text right after it starts with exactly that. Quotes and headings are no longer painted at all: telling them apart from a name is not possible from the text alone, and in eleven days of the real channel nobody had used one.

## 3.10.0

- New: music can play in the game, in step with everybody else. The player streams OGG Vorbis outside Minecraft's mixer, joins a session already in progress in about a quarter of a second, and keeps two listeners within a few milliseconds of each other. **Scrubbing is the part Discord cannot really give you**: seeking is local, so moving the needle costs between 78 and 355 ms depending on how far you jump, and one person's seek moves the whole session because the reference is a single instant everyone recalculates from.
- A record in the top left corner says what is playing: a vanilla music disc with the album cover cut into a circle spinning where the label goes, plus title, artist and a progress bar. The disc is picked from the track, so a song always gets the same one.
- The music volume follows the game's master slider. It has to: the audio does not go through Minecraft's mixer, so without that, muting the game would leave it playing.
- Settings labels no longer get cut off. The panel follows the window instead of being 240 pixels wide come what may, and on this mod's screens a label that still does not fit is shrunk rather than clipped, which matters most in Spanish, about a third longer than English.

## 3.9.0

- Discord messages that carry no text no longer arrive as a blank line. A sticker, a forwarded message, a poll, a voice note, a file or a server notice now says what it is, and the ones that can be drawn (stickers, the images inside a forward, short videos) are drawn like any other picture.
- Stickers look like stickers: the image is shown and a small `[sticker]` label next to it says it was one, because in Discord a sticker is not the same thing as an image someone attached.
- Discord formatting is finally formatting: `**bold**`, `*italic*`, `__underline__`, `~~strike~~`, `` `code` ``, quotes and headings arrive painted instead of arriving with their asterisks showing.
- Spoilers stay spoilers. `||like this||` used to cross the bridge in the open, which defeats the point; now it arrives scrambled and one click on the line reveals it. An image attached as a spoiler is no longer published, it is announced.
- Discord timestamps (`<t:...>`) are turned into something readable instead of that raw code, and a very long message is trimmed instead of taking over the whole chat.
- Nobody can write in colour from Discord any more: the formatting codes in an incoming message are stripped before it reaches the game.
- Fixed the faces never showing up next to a name in DMs. The DM code keeps UUIDs without dashes and the face asked for them with dashes, so it threw, the error was swallowed and every face quietly fell back to a grey square.

## 3.8.5

- Fixed the same emote showing up twice in the `:` autocomplete. The publisher keeps whatever capitalisation Discord had when an emote was added, so six of them were embedded in the mod under one spelling and published by the server under another (`LieMeter` and `liemeter`), and the catalogue treated them as two different emotes. Names are now compared ignoring case, and writing either spelling still works.
- Discord messages that carry a file which is not an image no longer arrive as a blank line in Minecraft. A `.jar`, a `.zip` or a `.txt` now shows as `[file] name.jar (2.3 MB)`: nothing is downloaded and nothing is rendered, you just get to know something was sent. This one needs the server side, so it only applies on MineWave.

## 3.8.4

- Images now load on networks that block the address they come from. When the connection to the image server dies during the handshake no matter the HTTP version, WaveChat asks for the same thing through a mirror on `workers.dev` and carries on, and says so in the log. Reported by kades, whose provider answers every connection to this mod's server with a filtering block page while his browser opens the same URL without a problem.
- Once the mirror saves one download, the rest of the session goes through it, so images stop being slow while the blocked address is retried for each one.
- The network report no longer blames the DNS of people whose DNS is fine: it now knows which of our hosts sit behind Cloudflare and which do not, and says nothing about hosts that are not ours.
- The network report names the filter when there is one: if whatever answers on port 443 redirects somewhere else, that block page's address is printed as the culprit, which is exactly how the case above was solved.

## 3.8.2

- A message whose image can't be downloaded is no longer a blank hole in the chat. The frame now says `Image failed. Click to open it`, and clicking it opens the picture in your browser after the usual confirmation. Reported by kades, whose machine can't reach the image server from the game but opens the same URL fine in a browser.
- Downloads that die during the TLS handshake are retried once over HTTP/1.1. Java negotiates HTTP/2 while the encrypted connection is being set up, and antivirus HTTPS scanners, firewalls and VPNs are a common thing to choke on that; when the retry succeeds, the log says so.
- The network report now names the culprit instead of stopping at the DNS answer: it completes a TLS handshake by hand and prints who signed the certificate (an antivirus or firewall that inspects HTTPS signs with its own name), and if that fails too it prints what the server port actually answers.
- Fixed the network report never running for a failed chat image: it was being handed `null` instead of the address it had just failed to reach.
- All five copies of the HTTP client are now one (`WaveHttp`), which is what made the retry a three-line change instead of five.

## 3.8.1

- Fixed `/wc update` answering "No update pending" to people who were several versions behind. The command only installed what the check on joining had already found, so whenever that one check failed, and it only ever ran once per game session, the command reported being up to date instead of admitting it never looked. Reported by kades, who was on 3.5.0 while 3.8.0 was out.
- `/wc update` now asks the server again every time it is typed, and says which of the three things happened: `WaveChat X is the latest one for your Minecraft`, `Downloading WaveChat X…`, or `Couldn't check for updates:` followed by the actual reason (no build for that Minecraft version, HTTP status, DNS or TLS failure).
- A failed update check no longer counts as done: the next server you join tries again, instead of staying quiet for the rest of the session.
- Update failures are logged at warning level with the network diagnostic added in 3.8.0, instead of a debug line nobody sees.

## 3.8.0

- WaveChat now only turns itself on inside MineWave. Everywhere else, including single-player worlds, the chat, the chat bar, the screenshot interface, DMs, autocomplete and sign/book emotes behave exactly like vanilla, and the mod makes no network requests at all. Asked for by kades, who runs the same client for MineWave and for a dev server where all of it was in the way.
- New `Servers…` screen under `/wc` > Chat to add any other server you want it on, either by typing the address or with one button while you're connected to it. A listed server covers its subdomains. The MineWave servers are always in the list and are shown greyed out, since removing them would switch the mod off where it is meant to run with no way back except editing the config by hand.
- The companion `Active on` setting switches between `Listed servers` (the default) and `Everywhere`, which is how every version up to 3.7.1 behaved.
- When a download fails on TLS or DNS, the log now records which addresses the host resolves to on that machine, plus any system proxy. That is the information needed to tell a broken client from a broken server, and it no longer has to be collected by asking someone to run commands.

## 3.7.1

- Fixed the screenshot editor showing only the top-left corner of the picture at 1:1 instead of the whole thing. The draw call was given a single size for both the source region and the destination, so as soon as a screenshot was larger than the editor's frame, which is every real screenshot, it cropped instead of scaling. Reported by kades.

## 3.7.0

- The screenshot shelf can be dismissed. Each card now has an `x` in its top corner that drops it from the shelf; the screenshot itself stays on disk and in the Pictures gallery.
- New `Screenshot shelf` setting under `/wc` > Send: `Chat and pause` (default, unchanged), `Pause only` or `Off`. Three 160x90 cards took over half the screen at larger GUI scales, and until now the only way out was switching off the whole screenshot interface.

## 3.6.1

- Fixed friend and conversation faces all showing the same default Minecraft skin. The skin was requested with a profile that carries no texture property, and Mojang answers that with the default skin instead of an error, so every face came out the same brownish grey.
- Fixed the scroll direction inside a DM conversation: the wheel now goes up towards older messages.

## 3.6.0

- Links in chat are clickable. Vanilla only renders what the server marks as a link, so anything bridged from Discord arrived as dead text; WaveChat now detects URLs in incoming messages and styles them, without changing a single character of the message itself.
- Because WaveChat is the one turning plain text into a link, every one of those links asks for confirmation and shows the full URL first, even when the vanilla prompt is switched off. URLs carrying `user@` in the authority or a non-ASCII host (the lookalike-domain trick) are never made clickable, and only `http` and `https` are ever opened.
- New `Links` setting under `/wc` > Chat: `Everywhere` (default), `MineWave only` or `Off`. Links the server already made clickable are left untouched.

## 3.4.0

- Added private friend requests and presence to the DM inbox: accepted friends appear online/offline with their current server, can be messaged across servers and trigger the configured notification sound for incoming requests.
- Added persistent per-image right-click controls to shrink, enlarge or hide an inline chat image; `/wc media reset` restores every default.
- Renamed every user-facing command and resource to WaveChat: `/wc`, `/wc dm`, `/wc sync` and `/wcsend`; existing settings and caches migrate to `config/wavechat` automatically.
- Live emotes now refresh once when joining a world/server, with `/wc sync` kept for an immediate manual refresh; there is no background poll.
- Fixed animated emotes becoming transparent in the compose bar when Minecraft supplied a 24-bit text color.
- Saving an edited screenshot now closes the editor and shows a confirmation toast; failures leave the editor open and show an error.
- Added private WaveChat DMs backed by authenticated Minecraft UUIDs: persistent cross-server/offline history, a dedicated inbox, unread toasts, `/wc dm`, a mail button beside chat and a right-click action for online players. No Minecraft server mod is required; the WaveChat relay is.
- Added instant shortcode rendering when the closing `:` is typed in chat or DMs, without requiring Tab or waiting to send.
- Added an optional, off-by-default setting to open chat with `T` or `/` while the inventory is open.
- Made the vanilla chat history scrollbar clickable and draggable.
- On April 1, mention/reply/DM alerts use the creeper priming sound; always-audible mode uses an independent hiss.
- Fitted wide emotes inside the `:)` picker cells without changing their intentionally unusual in-chat aspect ratio.
- Added MineWave Discord member autocomplete with username + nickname labels and lookup by username, nickname or linked IGN; selected aliases become real Discord pings.
- Added message context actions to save external Discord emotes and edit your own recent bridged messages. Shift + right-click replies immediately; ordinary right-click still opens the menu.
- Discord-bound replies use the player's webhook identity plus a short clickable citation to the original message. Nested in-game replies quote only the newest response instead of repeating the full reply chain.
- Replies addressed to the local player now play the same ping as an `@mention`. Alerts use the UI/Master category instead of Blocks/Players, with an optional always-audible mode that bypasses Minecraft's internal volume.
- Added a searchable alert-sound picker for every loaded vanilla, mod and resource-pack sound, with independent volume, musical semitone control and live preview. Always-audible mode now plays the selected sound too.
- Edited messages retain the original player/rank colors and reply citation instead of rebuilding an unstyled name prefix.
- Saved external Discord emotes now render as animated thumbnails in autocomplete, the compose bar and the `:)` picker instead of exposing their internal `[dmo:...]` transport token.
- Added the emote picker and `:name` + Tab autocomplete to private DMs; built-in, animated and saved external emotes render inside DM conversations too.
- Reworked screenshot cropping with a dedicated crop mode, draggable selection, larger handles, keyboard nudging and rule-of-thirds guides.
- Fixed completed `:shortcodes:` leaking unrelated mod suggestions back into the Tab popup.
- Suppressed unrelated server suggestions in ordinary prose; `/` commands and active `@`/`:` tokens keep their respective completion.
- Fixed source links remaining visible when Discord styled the URL separately from its rendered image token.

## 3.2.0

- Added a MineWave Discord destination picker for screenshots, grouped into General Channels and Members Cave. Destinations follow the linked Discord member's live permissions, Member Info is excluded, and `#chat-in-game` remains available with its Minecraft broadcast behavior.
- Made the screenshot shelf interactive while the chat screen is open, with send, copy, favorite and edit actions.
- Fixed empty-chat Tab completion so server-provided `:shortcodes:` no longer flood the vanilla suggestion list.

## 3.1.0

- Added an in-game screenshot workflow with a post-capture overlay, gallery, favorites, search, clipboard copy and uploads.
- Added a screenshot editor with always-available cropping, drawing tools, brush sizes, colors, undo, redo and save/share actions.
- Added automatic Essential compatibility. WaveChat steps aside when the official Essential screenshot UI is installed, with explicit WaveChat and Off overrides in config.
- Improved external server emotes so they align like MineWave emotes and receive the same soft text shadow.
- Fixed screenshot brush colors by using Minecraft's expected color channel order.

## 3.0.0

- Added images, animated GIFs and animated emotes directly in chat.
- Added in-game image uploads from files, drag and drop, the clipboard and screenshots, with an optional caption screen.
- Added message replies, line copying, image opening, rich item tags and emotes in signs and books.

## 2.0.1

- Fix a crash on startup introduced in 2.0.0 (the resource-pack injection mixin had the wrong method form). No functional changes otherwise.

## 2.0.0

- Live emote sync: new emotes added on the MineWave server now show up on their own, no need to update the mod. The mod fetches a manifest published by the server, caches the new textures locally and registers them through a small resource pack it manages, then reloads resources. Works alongside the built-in set, which still renders offline. Toggle under the config screen ("Live emote sync").
- Refreshed the built-in MineWave emote set to match the server: 87 emotes (up from 71). Added 23 new ones (Bedge, Chatting, Flushed, George, HOORAY, JAJAJAJA, LOCKIN, LieMeter, LosingIt, NoNo, Prayge, Realization, Sadge, colddog, happ, nowoy, ouhh, sideeye, surprisedMonke, tet, tuff2, uhh, who) and removed 7 that were taken down.

## 1.0.3

- Slightly smaller default emote size (height 16 → 14) for a tighter fit next to chat text. You can still set any size yourself: see the README or run `tools/set_emote_size.py`.

## 1.0.2

- Typing `:` again opens the full picker right away (1.0.1 wrongly required a letter first). 
- The bare `:` list now shows only your own emotes; the 1900 optional Discord emojis appear only once you start typing a name (e.g. `:sku`), so the picker stays clean even with Discord turned on.

## 1.0.1

- Fix: pressing Tab on an empty chat box no longer pops up the full emote list, so vanilla player-name completion works again. Emote suggestions now need at least one character after the `:` (e.g. `:sku`).
- Emote size is now a one-line change: see the README, or run `tools/set_emote_size.py`.

## 1.0.0

First public release.

- `:` popup autocomplete in chat, mirroring the vanilla command suggestion UI.
- Built-in emote pack rendered client-side (textures embedded in the jar, no server resource pack needed).
- Emotes scaled up to render larger than chat text.
- Optional Discord native emojis (1900+ shortcodes) with bundled Twemoji textures, rendered in color in-game; off by default; enable all or whitelist individual ones.
- In-game config screen (vanilla widgets, no extra dependencies), openable via `/wc` or a bindable key.
- Minecraft 1.21+ on Fabric. Requires Fabric API. Client-side only.
