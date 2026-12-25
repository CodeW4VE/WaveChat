# Run WaveChat on your server

This page is for server owners. If you only play, you can skip it.

> **Status, December 2026:** the hub is packaged as a W4VE piece
> (`wavechat-server`) and runs MineWave every day, but the package is not
> published in the catalog yet. Until it is, `w4ve install wavechat-server`
> answers "nothing to download yet". This page describes the setup as it will
> work, so you know what to expect. Ask on the
> [MineWave Discord](https://discord.gg/keyy8As) if you want to try it early.

## Do you even need a hub?

| You want | You need |
| --- | --- |
| your players to have the emote picker and the nicer chat | nothing. Players install the mod and add your server with `/wc here` |
| pictures, private messages, the server album | the hub |
| music jams | the hub, with music turned on |
| chat copied to and from Discord | the hub, plus a Discord bot token |

## What you need before starting

- **A machine you control**: a VPS or a dedicated server, Linux. Shared
  Minecraft hosts (Aternos, Shockbyte and the like) cannot run a second
  program next to the game, so they cannot run the hub.
- **[W4VE](https://github.com/CodeW4VE/w4ve)** installed on it. W4VE is what
  installs and watches the hub, the same way it watches the Minecraft server.
- **An https address** for the hub, like `https://chat.example.com`, pointing
  at that machine, and a web server in front (Caddy is the easy one: it gets
  the certificate by itself). It has to be https: community chat and server
  pairing refuse to talk to a hub in the clear.
  **No domain?** On a VPS with a public IP, W4VE offers a free name like
  `https://203-0-113-7.sslip.io` (your IP with dashes, it already points at
  your machine). Press Enter to take it.

You do not need to set up Python yourself: W4VE builds the hub its own Python
environment when you install it.

## Install it, step by step

**1. Install the piece.**

```sh
w4ve install wavechat-server
```

It asks its questions right there:

| It asks | Why |
| --- | --- |
| Public address | where players' games fetch pictures and messages from; must be https (it suggests a sslip.io name if you have no domain) |
| Only whitelisted players | on by default: a real Minecraft account **and** your whitelist |
| Music | off by default |
| Discord bot token | optional; without it there is no bridge |

It never asks you to paste an ID. Give it the Discord token and it lists your
Discord servers, channels and roles by name; you pick a number.

**2. Let it prepare its Python.** Right after the questions it says the hub
needs its own Python environment and asks `Prepare it now?`. Press Enter: it
makes a separate environment and installs the packages there, without touching
anything else on the machine. About a minute.

If your system is missing `python3-venv` (common on a fresh Ubuntu), it says so
and gives you the one line that installs it and tries again. Skipped it? Run
`w4ve prepare wavechat-hub` later.

**3. Put it behind your web server.** W4VE writes the configuration for you.
With Caddy (`sudo apt install caddy` on Ubuntu or Debian), W4VE knows your
address and writes the whole site, ready to use:

```sh
w4ve http caddy | sudo tee /etc/caddy/Caddyfile
sudo systemctl reload caddy
```

That replaces the Caddyfile. If you already serve other sites with Caddy, run
`w4ve http caddy` alone and paste its block into yours instead.

With nginx:

```sh
w4ve http nginx | sudo tee /etc/nginx/snippets/wavechat.conf >/dev/null
# in the server { } of your https address, add:  include snippets/wavechat.conf;
sudo nginx -t && sudo systemctl reload nginx
```

**4. Start everything.**

```sh
w4ve run
```

`w4ve run` starts the Minecraft server *and* the hub, and restarts the hub if
it ever dies. Changed the public address later? Run `w4ve restart`: the server
mod reads it only when Minecraft starts.

**5. Check it from outside.**

```sh
w4ve doctor
```

Besides the Python packages, the settings and the disk, `doctor` now asks every
public route from outside, the way a player's game does: the address, the
certificate, the web server config and whether the web server can read what it
serves. Anything it recognizes comes with a code and the exact fix, for example:

- `[HTTPS-NEEDED]`: the address is http, so community chat stays off.
- `[HTTP-ROUTE]`: a route is missing, or the web server was not reloaded.
- `[HTTP-PERM]`: the web server cannot read a folder. Ubuntu makes home
  folders private (750), which used to break pictures and emotes.

Each code is explained, with its fix, in
[the W4VE fixes page](https://docs.w4ve.xyz/guide/w4ve/fixes.html).
`w4ve http check` runs only the outside part, route by route.

## Tell your players' games where it is

Pick **one**:

- **A DNS record** (installs nothing on the Minecraft server):

  ```
  _wavechat.play.example.com.   TXT   "hub=https://chat.example.com"
  ```

- **The WaveChat jar in the server's `mods/`**, with one line in the
  `config/wavechat/wavechat-server.json` it writes on first start:

  ```json
  "hub": "https://chat.example.com"
  ```

  Use this one when the address is not yours to change (a bare IP, or a host
  that owns the domain). The jar also lets the server vouch for its players,
  so uploads do not depend on Mojang being reachable.

- **Neither**: players type `/wc hub https://chat.example.com` once.

## Optional extras the server jar can do

In `config/wavechat/wavechat-server.json` (the file explains each line
inside it):

- **Emotes for everybody**: `:shortcode:` becomes the emote even for players
  without the mod, because the server rewrites the message. It reads your list from
  `config/wavechat/server-emotes.json`: copy the hub's emotes `manifest.json`
  there. Only turn it on if
  you also push a resource pack with the emote pictures, or vanilla players
  get empty squares.
- **Checked quotes**: a reply quotes text, and anybody could fake one by
  typing it. The server knows what was really said; a quote it cannot find
  keeps its words but loses the arrow, so it reads as a claim, not a quote.

## Disk space

The hub keeps three folders and keeps them inside a ceiling by itself:

| Folder | Ceiling | Rule |
| --- | --- | --- |
| pictures (`media`) | 1 GB | deleted after 7 days |
| songs (`music`) | 2 GB | oldest *unplayed* first, so popular songs survive |
| emotes | 256 MB | kept |

`w4ve storage` shows how full each one is. Removing the piece never deletes
this data.

## Several servers, one community

If you run more than one server (survival, creative, a test server), they can
all share one hub, so private messages and the album follow players around:

```sh
w4ve community invite creative                       # on the hub's server
w4ve join https://chat.example.com W4-7K2P-9QXM      # on the creative server
```

The invite code works once, for 30 minutes. See the
[W4VE guide](https://docs.w4ve.xyz/) for more.

## Change a setting later

Everything lives in your `w4ve.toml`, with the help text above each line:

```sh
w4ve configure wavechat-server --show       # what is set (never prints secrets)
w4ve configure wavechat-server --set music=yes
```

The Discord token is not in that file. It lives in `w4ve/secrets.json`,
readable only by you.
