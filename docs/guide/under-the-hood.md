# Under the hood: every mechanic, and the trap it hid

[How it works](how-it-works.md) gives the big idea. This page goes one floor
down: how WaveChat does each thing, and above all **why it is built that
way**. Almost every odd detail is the scar of a real problem. Some look silly
("why don't emotes get typed on signs?") and were among the hardest.

Each section has three parts: **what you see**, **how it does it**, and **the
trap**: what went wrong, and why the fix ended up the way it did.

---

## 1. Where WaveChat turns on

**What you see:** on MineWave everything works. In single player or on
another server, chat looks like plain Minecraft.

**How it does it:** every chat line goes through one question, "is WaveChat
active here?". The answer is yes if the server announced a hub, if it is on
your list (`/wc` > Servers, which comes with MineWave), or if you chose
"everywhere". One door, not one per feature: if every piece decided on its
own, there would always be one that forgets and the mod would look "half off".

**The trap:** up to 3.7 it was on everywhere, and kades, who uses the same
client for a test server, had it in the way where it offered nothing. Limiting
it raised another problem: people who saved MineWave **by IP**, or with their
own domain pointing at the same place, lost the mod and would have thought it
broke. So when the name is not on the list, WaveChat resolves the address **in
the background** (a DNS query on the render thread freezes the game) and turns
on if it leads to the same machine.

---

## 2. Finding the server's hub

**What you see:** nothing. You join and pictures, messages and music work.

**How it does it:** on joining, the mod looks for the hub in this order: what
the server jar says, a DNS record `_wavechat.<your server>`, or what you saved
with `/wc hub`. Then it asks `/hello`: "what can you do?", and **hides what that
hub does not have** instead of showing a button that does nothing.

**Trap 1:** at first the five addresses (emotes, pictures, uploads, music,
updates) were written inside the mod, pointing at MineWave. That works for
exactly one server in the world. Everything "about one community" now lives in
one file (`Preset.java`), and it is only the default.

**Trap 2:** half the internet answers "200 OK" to everything: hotel captive
portals, parked domains, antivirus proxies. A mod that believed any 200 would
"connect" to a wifi login page. So a hub has to say **what software it is**,
and each of those impostors has a check that refuses it.

**Trap 3:** every server numbers its emotes from the same character
(`U+E000`). With one shared cache, joining one server after another left the
first one's names on top of the second one's pictures: you typed `:monke:` and
another community's emote came out. Each server now has its own cache, and
arriving somewhere else drops the previous names.

---

## 3. Emotes

**What you see:** you type `:mon`, a list appears, you pick, and the picture
shows in chat.

**How it does it:** an emote is **a single character** from Unicode's *private
use area* (from `U+E000`), which fonts leave empty on purpose. WaveChat adds a
picture for each of those characters to Minecraft's font, larger than the text
so it reads as an emote. The list is vanilla's own `/` command popup, reused:
that is why it feels native.

New emotes arrive by themselves: on joining, the mod asks the hub for its list
(a *manifest* with each picture's name, character and fingerprint), downloads
only what it lacks, and keeps it on disk.

**Trap 1: the resource reload.** The first version of live emotes (2.0) built a
resource pack and **reloaded the game's resources**, that freeze of several
seconds. Now each new emote goes straight into the font as one more character,
live: **there is never a reload**. An automated test counts reloads and fails
on a single one.

**Trap 2: resource packs covered emotes.** Packs also use `U+E000` onwards for
their icons, and a pack you install wins over a mod. Redstone Tweaks draws its
container guides on `U+E001`-`U+E015`, so 21 emotes (`:flyingstone:` among
them) showed as a huge timing table. Now, in MineWave's chat, WaveChat looks
at its own emotes first; everywhere else (container titles, tooltips) the pack
still wins, and on other servers nothing changes.

**Trap 3: capital letters.** Discord keeps the capitalisation an emote had
when it was added, so six emotes were in the jar under one spelling and
published under another (`LieMeter` and `liemeter`), and showed up **twice** in
the list. Names are compared ignoring case, and both spellings work.

**Trap 4: clashes with emoji.** `:EyEs:` is the MineWave emote and `:eyes:` is
👀. There are six pairs like that (`:monkey:` among them). Rule: the exact
spelling always wins, and startup logs the clashing pairs, so adding a
clashing emote is something you know rather than something you discover when
somebody types it wrong.

---

## 4. Animated emotes

**What you see:** GIFs move in chat, but also on signs, books, name tags and
scoreboards.

**How it does it:** a font knows only **one** picture per character. Instead of
drawing the GIF on top, WaveChat **writes the frame that is due straight into
the font's texture**, several times a second. So anything that draws that
character (a sign, a book, another mod) draws it moving without knowing. Only
players with the mod see it move, and only where WaveChat is active; everyone
else sees the still emote.

**The trap:** in 4.9.8 an emote was recognised by its character alone. A pack
with its own picture on the same character got one of our GIFs painted over
it, stretched to its size: a redstone pack showed the MineWave logo and a
grinning face next to chests. Now only what really is one of our emotes is
animated, and every other font is left alone.

---

## 5. Discord emoji

**What you see:** `:fire:` becomes 🔥, in colour, like on Discord.

**How it does it:** it carries 1900+ Twemoji pictures (Discord's) in **their own
font**, `wavechat:emoji`, used only by WaveChat's own text: chat, DMs,
reactions, the picker and the chat box. Flags (🇨🇷 is two special letters
together) come from Noto Color Emoji.

**The trap:** at first those pictures lived in Minecraft's default font, which
is the font of **everything**. Result: ▶, ⬆, ❤, ✔ and © turned into colour emoji
on signs, scoreboards and other mods' messages, for anyone with WaveChat.
Moving them to their own font made the rest of the game look exactly like
vanilla.

A similar one: of 1913 emoji in the catalogue, the mod has pictures for about
1410. The rest showed as rows of boxes with a number inside. Now the list
**asks the font you are actually using** whether it can draw each one, and only
offers those.

---

## 6. Emotes on signs

**What you see:** a small button next to Done opens the picker. Typing
`:monke:` on a sign stays text.

**How it does it:** the button inserts the emote's character at the cursor.
It only offers MineWave emotes, because a sign is read by people without the
mod, and what draws the emote for them is the server's resource pack.

**The trap (looks silly):** typing `:name:` on a sign used to convert on Done.
So a sign did not say what you wrote, and there was no way to write a literal
`:something:`. Also, Minecraft **tints every character with the sign's text
colour**, black by default, so the emote came out as a black silhouette. With
the mod it is drawn in its own colours; without it, dyeing the sign white shows
the colours to everyone.

---

## 7. Pictures in chat

**What you see:** Ctrl+V, Enter, and everyone sees the picture.

**How it does it:** the picture is shrunk, uploaded to the hub over HTTPS, and
the hub answers with a tag `[img:id:widthxheight]`. Only that tag travels
through chat; every client with WaveChat sees it, fetches the image and draws
it. Carrying the size in the tag lets the chat reserve the exact space
**before** the image arrives, so chat does not jump when it loads. GIFs are
packed as a strip of frames in one texture, with a megapixel budget so ten huge
GIFs cannot eat the graphics card's memory.

**How does the hub know it is you?** At first the client made up a session and
the hub had Mojang confirm it, so every upload depended on Mojang answering.
Now the server you play on (which already knows who you are) **signs a short
note**: "this is Steve, valid two minutes, once". Without the jar on the
server, it falls back to the old way and nothing breaks.

**Trap 1: the double picture.** PyraLeft sent a picture and it came out twice.
Pressing Ctrl+V twice stacked two "send image" windows; sending the top one
brought back the one below without text, and Enter sent it again. Now the same
image never opens twice, and the hub also ignores the same image from the same
player to the same channel for 30 seconds.

**Trap 2: kades's network.** His provider answered every connection to the
image server with a block page, while his browser opened the same address fine.
Three layers came out of it:

- Java negotiates HTTP/2 during the encrypted handshake, and antivirus,
  firewalls and VPNs choke on that. If it dies there, it retries once on
  HTTP/1.1.
- If still dead, the same download is asked through a **mirror** on
  `workers.dev`, and the rest of the session goes through it.
- The network report completes a TLS handshake by hand and says **who signed
  the certificate** (an antivirus inspecting HTTPS signs with its own name), and
  if there is a filter, names its block page as the culprit.

**Trap 3:** an image that could not download left a blank hole. Now the frame
says "Image failed. Click to open it" and opens it in the browser.

---

## 8. Videos

**What you see:** a Discord video shows its first seconds moving, with
"▶ 0:25", and one click opens the whole thing in the browser.

**The trap:** PyraLeft's 17.6 MB .mov arrived as a bare link. The bridge
downloaded the **whole** video with a 12 MB cap. Now it reads only the first
seconds, whatever the size, and the "▶ 0:25" is there so it is not mistaken for
a GIF.

---

## 9. Screenshots, gallery and album

**What you see:** after F2 a shelf shows the screenshot; in Pictures you can
search, favourite, crop, draw, send, delete and add to the album.

**How it does it:** it reads the game's `screenshots/` folder. Nothing is moved:
what you delete in the gallery is deleted from disk (with a double click,
because there is no bin), and what you add to the album stays on the hub under
a name made from its contents, so the same picture added twice is stored once.

**Trap 1:** the editor showed only the top-left corner of the picture. The draw
call got a single size for source and destination, so any screenshot larger
than the frame (that is, all of them) was cropped instead of scaled.

**Trap 2:** Essential has its own screenshot interface. With both, they fight.
WaveChat steps aside by itself when it sees Essential's, with a setting to
choose by hand.

**Trap 3:** three 160x90 cards covered half the screen at large GUI scales, and
the only way out was turning everything off. Now each card has its ✕ and the
shelf has its setting (chat and pause, pause only, off).

---

## 10. The chat WaveChat draws

**What you see:** faces, time in the corner, space between people, a compact
background, messages that slide in.

**How it does it:** WaveChat draws the chat itself, with its own history,
instead of letting Minecraft draw it. That is how it knows which rows belong
to the same message (and adds space only when the person changes), puts the
face once per message, or makes the background hug the text.

**Trap 1: the thread crash.** Other mods (translators, Essential) add lines to
chat **from their own thread**, right while it is being drawn. That crashed the
game. Now the chat is drawn **from a copy**, and if the copy clashes, it skips a
frame instead of crashing.

**Trap 2: the vanishing `>`.** `<lucasdr88> hi` showed as `<lucasdr88hi`.
Discord quotes were painted by removing their `> ` marker, and since the name
in a chat line carries its own colour, the text right after it starts with
exactly that. You cannot tell a quote from a name by the text alone, and in
eleven days of the real channel nobody had used a quote: they stopped being
painted.

**Trap 3: Chat Heads and Tweakeroo.** Since WaveChat draws the chat, Chat Heads
cannot; so WaveChat draws the faces itself and respects Chat Heads' if present.
Tweakeroo puts `[13:43:06]` in front of every line; with "Time in the corner"
on, that prefix is hidden in chat (the log keeps it) so the time does not show
twice.

**Trap 4: links.** Vanilla only makes clickable what the server marks as a
link, so whatever came from Discord was dead text. WaveChat detects links,
**but** since it is the one making them clickable, each one asks for
confirmation showing the full URL, and it never makes clickable a link with
`user@` in it or a host in lookalike letters (the fake-domain trick).

**The Discord bits:** bold, italic, strike, code and spoilers arrive painted.
`||spoilers||` arrive scrambled and one click reveals them (before, they crossed
the bridge in the open, the opposite of a spoiler). And nobody can write in
colour from Discord: formatting codes are stripped before reaching the game.

---

## 11. Replies, reactions and edits

**What you see:** Shift + right click replies; the reply shows at once.

**How it does it:** a reply travels as ordinary text with a quote, so even
people without the mod can read it. Your reply is **drawn straight away**, with
your team colour and emotes, and when the real line comes back (from the server
and Discord, about two seconds later) it takes its place. If it fails, it goes
away and your text goes back to the box.

**Trap 1: made-up quotes.** Since a quote is text, anyone could type one by
hand and make it look like somebody said something they never said. Only the
server knows what was really said, so the server jar can check: a quote it
cannot find **keeps its words but loses the arrow**, so it reads as a claim,
not a quotation. Nothing is ever deleted, and someone whose quote merely
scrolled out of memory is not called a liar.

**Trap 2:** when a reply was edited, the bridge rebuilt the line and the name
lost its team colour. Now the prefix keeps its style.

**Trap 3:** a reply to a whisper had to stay a whisper. Answering in public
something said to you in private is the worst mistake a chat can make.

---

## 12. Changing server with /server

**What you see (5.1):** you move between servers of a network and the chat
stays.

**How it does it:** when Velocity moves you, the game goes through "clear the
level", and from there Minecraft calls "clear messages". WaveChat marks the
start and the end of that clearing and cancels the chat wipe **only while it
lasts**.

**The trap:** it was tested with vanilla's debug command, which walks exactly
the same path as Velocity. 5.0.5 left the chat empty; the culprit turned out to
be WaveChat's own history, wiped separately, even though vanilla already kept
its own.

---

## 13. Private messages

**What you see:** messages that wait for whoever is offline and follow you
between servers; friends with their status and server.

**How it does it:** each message is addressed to the account's **UUID**, not
the name (names change). The hub keeps them; when the other person joins, their
mod asks "anything for me?".

**The traps (both look silly):**

- Every face showed the same default skin. The skin was requested with a
  profile carrying no textures property, and Mojang answers that **with the
  default skin instead of an error**. Every face, the same brownish grey.
- DM faces never showed at all. That part kept UUIDs without dashes and the
  face code asked with dashes: it threw, the error was swallowed, and every face
  quietly fell back to a grey square.

---

## 14. Music

**What you see:** you search a song, press play, it plays.

**How it does it:**

1. Search asks YouTube Music (not regular YouTube), so "smells like teen
   spirit" gives Nirvana, not a cover. Albums come from MusicBrainz, so "in
   rainbows" says Radiohead, 2007, with its ten songs in order.
2. **Your computer** downloads the song, with yt-dlp. Not the server: YouTube
   turns away datacentre addresses, and from a home connection the same request
   just works, with no account.
3. The audio plays in WaveChat's own player, **outside** Minecraft's mixer,
   which is why its volume follows the game's Master slider (otherwise muting
   the game would leave the music playing).
4. Spotify links give the title, artist and track order; the audio comes from
   where audio can actually be had. Exactly what Discord music bots do.

**The traps (a long list, because music is hard):**

- **The first second was lost.** Opening the sound card takes a second, and
  the player chased a clock, so the needle landed wherever the card finished
  opening. Chasing the clock only makes sense when joining something already
  playing.
- **The gap between songs.** A track waited for the sound card to empty before
  saying "done", and the next one started from silence. Albums are made of songs
  that run into each other. Now the card stays open between tracks: the next one
  starts writing 11 ms after the last one ends.
- **The album that played itself out of order.** The "fetching the next song"
  flag was dropped in the same tick it was raised, and fetching is not instant:
  a twentieth of a second later the same finished track pulled another, and
  another. A fourteen-track record drained its queue in under a second, fourteen
  downloads raced, and whichever won played. That is why records came out
  shuffled. It came back later another way (a flag can be dropped by anything),
  and the final fix tied it to the track itself, which cannot be raced.
- **The 404 that lasted hours.** Asking "does the server have this song?" left a
  "no" cached at the network edge for four hours. Ten seconds later, with the
  song complete on the server, the answer was still "no". Errors are no longer
  cacheable.
- **The error page saved as a song.** The download never checked that audio
  arrived, so a 404 page was saved as the track and that song could never play.
  Now it is checked before anything is written.
- **Quality.** The conversion was below what YouTube hands over (119 kbps from a
  134 kbps source): compressing something already compressed. Now it is 171
  kbps; the limit is the source, not us.

---

## 15. Jams: listening together

**What you see:** you join what someone is listening to and hear the same thing
from the same second. Pause, skips and the needle belong to everyone.

**How it does it:** the room streams no audio. It only keeps **which song** and
**the instant it started**. Each client works out where it should be ("started
at 19:02:10, it is 19:05:40, I am at second 210") and seeks there in its own
copy. Moving the needle is local and costs 78 to 355 ms; one person's seek moves
everyone because everyone recalculates from the same instant.

**The traps:**

- **The room dragged backwards.** Following a song means downloading it, and
  during those seconds that client still plays the previous one while already
  counting as up to date. Its next heartbeat read as "I choose the old song",
  and the room went back. Now each client says **where it is heading**, so
  nobody undoes a change they are in the middle of accepting.
- **Everyone advancing their own queue.** When a song ended, everyone advanced
  their own queue, which is not the same list: the jam split into as many songs
  as people. Now only one moves the room on.
- **The song that repeated forever.** The room kept announcing a finished song;
  a client rejoined it at a point past the last note, it ended instantly, and it
  joined again. The record flickered in the corner once a second, forever.
- **One person's pause.** At first pausing was yours alone. But in a jam
  everyone hears the same thing, so stopping has to stop the music, not your
  copy of it.
- **Rooms that vanished.** A room that went briefly empty was deleted, and
  whoever still named it got a different one or none. Now a room somebody still
  names comes back with the same key.
- **YouTube will not serve your computer.** YouTube decides connection by
  connection. The one turned away could hear what others added but never add
  anything. Now the request is left with the server, the next player who can
  fetch picks it up in passing, and the song turns up a few seconds later.
  Before that, yt-dlp updates itself once (it is usually just an old copy). In
  5.1 "403 Forbidden" also counts as being turned away: before, it stopped the
  song.

And the helper? Only players who said yes help: the music screen asks once, and
until then the hub is not even told that computer could. It only runs yt-dlp on a `youtube.com/watch?v=<id>` address,
with an id of letters and digits checked on the server and on the client. The
free text of the request is never used. The worst anyone can do is upload a
different audio under that id (a prank, not malware).

---

## 16. Updates

**What you see:** "a new version is out", one click, and next time you start
the game it is there.

**How it does it:** WaveChat's own site (never the server you play on: an
update is a program, and a server should not choose what runs on your
computer) publishes a manifest with the version, link and
SHA-256 fingerprint of the jar for **each Minecraft version**. The mod downloads
the jar, checks the fingerprint, writes it as `.part`, renames it once complete,
and only then deletes the old one. If the fingerprint does not match, nothing is
installed.

**Trap 1: "No update pending", lying.** kades was on 3.5 with 3.8 out, and
`/wc update` said he was up to date. The command only installed what the check
on joining had found, and if that check failed (it ran once per session), the
command said "up to date" instead of admitting it never looked. Now it asks
every time and says which of three things happened, with the real reason if it
failed.

**Trap 2: the pile of jars.** Up to 5.0.5, updating renamed the old jar to
`.disabled`: one more file per update (PyraLeft counted four WaveChats in his
folder). Now it is deleted; on Windows, where the game keeps it locked, its
name is noted and the next start deletes it. And on start, old
`.disabled` copies are swept, but only ones that really are WaveChat (it opens
each and checks its id) at your version or older: nothing else in `mods/` is
ever opened.

---

## 17. Errors with a code

**What you see:** "You should not be seeing this. Tell virus what you were
doing, and this: JOIN-BA9F".

**How it does it:** only errors that are **bugs** carry a code. The same code
goes into the log next to the full detail, so a screenshot and a log line up
without anybody reproducing anything. A click copies the code; `/wc oops` shows
it again.

**The trap:** if normal situations ("nobody added that song", "YouTube said
no") also asked to be reported, people would learn to ignore reports. So those
keep saying what they say, with no code.

---

## 18. Alert sounds

**What you see:** a sound when you are mentioned, replied to, or get a DM, even
with the game muted.

**How it does it:** you pick any loaded sound (vanilla, mods, resource packs),
with its own volume and pitch in semitones. "Always audible" plays it even with
Minecraft's Master volume at zero, without turning the other game sounds back
on.

**The silly detail that is real:** on April 1st, alerts sound like a creeper
about to explode.

---

## 19. The same jar on the server

**What you see:** nothing. Players find the hub by themselves.

**How it does it:** on a server, the jar draws nothing. It tells every player
with WaveChat where the hub is, signs the identity notes, and if you turn it on,
turns `:shortcode:` into the emote for everyone and checks quotes.

**The trap:** it being **the same jar** is on purpose: one file to download, not
two. And a server that installs it and changes nothing behaves exactly like a
server without it. Emotes-for-everyone ships off because what travels is a
character, and that character only becomes a picture if the font reached that
player: turning it on without a resource pack would trade a readable `:monke:`
for an empty square.
