# Connect your Discord

This page is for server owners who already have the hub running
([Run WaveChat on your server](run-your-own.md)). It takes about ten minutes
and gives you:

- the same chat in Minecraft and in one Discord channel, both ways;
- **your Discord's emotes in the game**, on their own;
- players choosing which Discord channel a screenshot goes to, with the
  permissions your Discord already has.

## 1. Create the bot

1. Open the [Discord developer portal](https://discord.com/developers/applications)
   and press **New Application**. The name you give it is the bot's name.
2. Go to **Bot**. Turn on **Message Content Intent** and save. Without it
   Discord refuses the bot.
3. On the same page press **Reset Token** and copy the token. It is a
   password: do not post it anywhere.

## 2. Invite it to your Discord

Go to **OAuth2 > URL Generator**, tick `bot` and `applications.commands`, and
then these permissions:

| Permission | What it is for |
| --- | --- |
| View Channels, Send Messages, Read Message History | the chat itself |
| Embed Links, Attach Files | pictures and screenshots |
| Add Reactions, Use External Emojis | reactions and emotes |
| Manage Webhooks | each player speaks with their own name and face |

Open the link it gives you and choose your server. It does not need to be an
administrator. In a private channel, also add the bot to that channel.

## 3. Give the token to WaveChat

```sh
w4ve configure wavechat-server --all
```

Paste the token when it asks. It then lists your channels and roles by name:
pick the channel that will mirror the Minecraft chat. Then:

```sh
w4ve restart
w4ve doctor
```

Write something in the channel: it appears in the game with `[dc]`.

## Your emotes

There is nothing to import by hand. The hub takes every emote of your Discord
when the bot connects, and again when you add or remove one (within five
minutes at most). Players type `:` and see them.

An emote you delete from Discord leaves the list, and signs and books that
already use it keep the picture.

## Who can send pictures

There are two directions, and each has its own rule.

**From Discord into the game.** By default, whoever may attach files in the
chat channel. To limit it to some roles, choose them in *Who can send images
into the game*:

```sh
w4ve configure wavechat-server --all
```

**From the game into Discord.** When a player shares a screenshot, WaveChat
shows the Discord channels *that player* can use. You decide with the normal
permissions of each channel in Discord:

| You want | Set this in Discord |
| --- | --- |
| only builders post in `#builds` | in `#builds`, take **Attach Files** from `@everyone` and give it to the Builder role |
| nobody sends screenshots to `#announcements` | take **Send Messages** or **Attach Files** from `@everyone` there |
| a channel only staff can see | nothing: whoever cannot see it does not get it in the list |

For WaveChat to know a player's roles, they have to link their account once:
they type `/link` in Minecraft, get a code, and run `/link` with that code in
Discord. Until then they only get the channels open to everybody.

To make linking compulsory, turn on *Require Discord linking before
playing* in the same settings. Players without a link are then disconnected with a code and the
instructions.

## If something does not work

| What you see | What to check |
| --- | --- |
| nothing crosses in either direction | **Message Content Intent** is off, or the token changed. `w4ve logs wavechat-hub` says which |
| messages come from the bot and not from each player | the bot is missing **Manage Webhooks** in that channel |
| a channel is missing from the screenshot list | the player or the bot cannot view, write or attach files there; or the player has not used `/link` |
| emotes do not appear | the bot must be in the Discord that has them; wait five minutes and look at `w4ve logs wavechat-hub` |
