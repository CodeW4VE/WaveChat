package xyz.w4ve.wavemotes.client.chat;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.MutableComponent;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;
import xyz.w4ve.wavemotes.client.media.ChatMedia;
import xyz.w4ve.wavemotes.client.reply.ChatRich;
import xyz.w4ve.wavemotes.client.reply.ChatLinks;
import xyz.w4ve.wavemotes.client.reply.RichTags;
import xyz.w4ve.wavemotes.client.music.JamInvite;
import xyz.w4ve.wavemotes.client.hub.NativeConnection;
import xyz.w4ve.wavemotes.client.mixin.ChatComponentAccessor;
import xyz.w4ve.wavemotes.server.NativeMessage;

/** Native system lines owned by exact ID and GuiMessage object identity. Never
 * bind vanilla/player/legacy lines by their author, text, index or numeric ID. */
public final class NativeChatProjection {
    public record Hit(String id, String action, String value) {}
    private record Rendered(Component text, Map<Style,Hit> hits) {}
    /** `seat`: the ordinary chat line this one was drawn over, or null for a line only the hub sent. */
    private record Line(NativeMessage message, GuiMessage gui, long viewVersion, int layout, Map<Style,Hit> hits,
                        GuiMessage seat) {}
    private static final Map<String,Line> lines = new LinkedHashMap<>();
    private static final Map<Style,Hit> hits = new java.util.IdentityHashMap<>();
    // Ordinary chat lines the server said are these hub messages, until the
    // message itself arrives from the hub and can be drawn in their place.
    private static final Map<String,GuiMessage> adoptions = new LinkedHashMap<>();
    private static NativeConnection owner;
    private NativeChatProjection() {}
    private static ChatComponentAccessor chat() { return (ChatComponentAccessor)Minecraft.getInstance().gui.getChat(); }
    private static int indexOf(GuiMessage target) {
        var all = chat().wavemotes$allMessages();
        for (int i = 0; i < all.size(); i++) if (all.get(i) == target) return i;
        return -1;
    }

    public static void clear() {
        clearLines(false);
        adoptions.clear(); owner = null;
        NativeLineTracker.clear();
    }
    /**
     * Take the hub's drawing off the chat. A line only the hub sent goes; a
     * line of this server's own chat goes back to how Minecraft drew it, since
     * it is the player's own history. With `keep`, those are adopted again as
     * soon as the view is back (a refresh must not cost the reactions).
     */
    private static void clearLines(boolean keep) {
        if (!lines.isEmpty()) {
            var all = chat().wavemotes$allMessages();
            for (var entry : lines.entrySet()) {
                Line line = entry.getValue();
                int index = indexOf(line.gui());
                if (index < 0) continue;
                if (line.seat() != null) {
                    all.set(index, line.seat());
                    if (keep) adoptions.put(entry.getKey(), line.seat());
                } else {
                    all.remove(index);
                }
            }
            chat().wavemotes$refreshTrimmedMessages();
        }
        lines.clear(); hits.clear();
    }
    /** Called on the client thread after every lifecycle/view update. */
    public static void synchronize(NativeConnection connection) {
        if (connection == null || (owner != null && owner != connection)) clear();
        if (connection == null) return;
        if (!connection.viewReady()) { clearLines(true); return; }
        owner = connection;
        var access = chat();
        boolean removed = false;
        var iterator = lines.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var visible = connection.message(entry.getKey());
            // HTTP history is permission-filtered and bounded. Missing rows
            // cannot keep an old private body in the main chat projection.
            if ((visible == null && connection.viewVersion() > entry.getValue().viewVersion()) || indexOf(entry.getValue().gui()) < 0) {
                GuiMessage old = entry.getValue().gui();
                int index = indexOf(old);
                // This server's own line simply aged out of the hub's view:
                // it stays, as Minecraft drew it. Only hub-only lines go.
                if (entry.getValue().seat() != null && index >= 0) access.wavemotes$allMessages().set(index, entry.getValue().seat());
                else access.wavemotes$allMessages().removeIf(message -> message == old);
                iterator.remove(); removed = true;
            }
        }
        if (removed) access.wavemotes$refreshTrimmedMessages();
        rebuildHits();
        // Copy first: replacement updates the ownership map.
        for (String id : java.util.List.copyOf(lines.keySet())) {
            var visible = connection.message(id);
            if (visible != null) accept(connection, visible.canonical());
        }
        for (String id : java.util.List.copyOf(adoptions.keySet())) tryAdopt(connection, id);
    }
    /** The server said this ordinary chat line is that hub message. */
    public static void adopt(NativeConnection connection, String id, GuiMessage line) {
        if (owner != null && owner != connection) return;
        adoptions.put(id, line);
        while (adoptions.size() > 200) adoptions.remove(adoptions.keySet().iterator().next());
        tryAdopt(connection, id);
    }
    private static void tryAdopt(NativeConnection connection, String id) {
        GuiMessage line = adoptions.get(id);
        if (line == null) return;
        if (indexOf(line) < 0) { adoptions.remove(id); return; }
        Line projected = lines.get(id);
        if (projected != null) {
            // The hub can win the race. Its line stays where it is drawn, but
            // takes over the late vanilla line's identity: its time (replies and
            // image controls group wrapped rows by it), signature, tag, and what
            // other mods hung on it (Chat Heads' head). Then the vanilla line goes,
            // and is kept as the seat a view refresh restores, exactly once.
            if (line != projected.gui() && line != projected.seat()) {
                var all = chat().wavemotes$allMessages();
                int index = indexOf(projected.gui());
                GuiMessage seated = index < 0 ? projected.gui() : seated(line, projected.gui().content());
                if (index >= 0) all.set(index, seated);
                all.removeIf(item -> item == line);
                lines.put(id, new Line(projected.message(), seated, projected.viewVersion(),
                    projected.layout(), projected.hits(), line));
                chat().wavemotes$refreshTrimmedMessages();
            }
            adoptions.remove(id);
            return;
        }
        var visible = connection.viewReady() ? connection.message(id) : null;
        if (visible == null) return; // the hub's copy has not arrived yet
        adoptions.remove(id);
        accept(connection, visible.canonical(), line);
    }
    public static void accept(NativeConnection connection, NativeMessage message) { accept(connection, message, null); }
    /** `seat`: an ordinary line to draw this message in place of, or null. */
    private static void accept(NativeConnection connection, NativeMessage message, GuiMessage seat) {
        if (!connection.viewReady() || !connection.community().equals(message.community())
                || connection.visibleChannels().stream().noneMatch(channel -> channel.id().equals(message.channel()))) return;
        if (owner != connection) { clear(); owner = connection; }
        Line old = lines.get(message.id());
        var parent = message.replyTo().isEmpty() ? null : connection.message(message.replyTo());
        int layout = java.util.Objects.hash(layout(), parent == null ? -1 : parent.revision(),
            connection.serverTags().get(message.origin()));
        if (old != null && old.message().revision() >= message.revision() && old.layout() == layout) return;
        var rendered = display(connection, message);
        Component display = rendered.text();
        var access = chat();
        GuiMessage replacement;
        if (old == null && WaveMotesConfig.get().autoTranslate && !message.deleted()
                && !message.subject().equals(connection.subject()) && !message.subject().startsWith("server:"))
            NativeChatInput.translateUnder(connection, message);
        GuiMessage place = old != null ? old.gui() : seat;
        int index = place == null ? -1 : indexOf(place);
        if (index >= 0) {
            replacement = seated(place, display);
            access.wavemotes$allMessages().set(index, replacement);
            access.wavemotes$refreshTrimmedMessages();
        } else {
            // Insert the exact canonical line without entering legacy mixins,
            // matching queues or their music/media authentication callbacks.
            var client = Minecraft.getInstance();
            replacement = new GuiMessage(client.gui.getGuiTicks(), display, null, null);
            access.wavemotes$allMessages().addFirst(replacement);
            while (access.wavemotes$allMessages().size() > 100) access.wavemotes$allMessages().removeLast();
            access.wavemotes$refreshTrimmedMessages();
            if (access.wavemotes$scrollbarPos() > 0) access.wavemotes$setNewMessageSinceScroll(true);
            client.getNarrator().sayChat(display);
        }
        lines.put(message.id(), new Line(message, replacement, connection.viewVersion(), layout, rendered.hits(),
            old != null ? old.seat() : seat));
        // Minecraft's own history is bounded; discard references it evicted.
        lines.entrySet().removeIf(entry -> indexOf(entry.getValue().gui()) < 0);
        rebuildHits();
    }
    /**
     * `display` drawn in place of `place`: same time, signature and tag, and
     * the fields other mods add to every GuiMessage (Chat Heads keeps the head
     * there). Without them a new GuiMessage loses the head even though the
     * line is the same message.
     */
    static GuiMessage seated(GuiMessage place, Component display) {
        var replacement = new GuiMessage(place.addedTime(), display, place.signature(), place.tag());
        copyModFields(place, replacement);
        return replacement;
    }
    private static java.util.List<java.lang.reflect.Field> modFields;
    /** A record's own fields are final; anything else on it was put there by a mixin. */
    static void copyModFields(GuiMessage from, GuiMessage to) {
        if (modFields == null) {
            var found = new java.util.ArrayList<java.lang.reflect.Field>();
            for (var field : GuiMessage.class.getDeclaredFields()) {
                int mod = field.getModifiers();
                if (java.lang.reflect.Modifier.isStatic(mod) || java.lang.reflect.Modifier.isFinal(mod)) continue;
                try { field.setAccessible(true); found.add(field); }
                catch (RuntimeException ignored) { } // not ours to touch: leave it as constructed
            }
            modFields = java.util.List.copyOf(found);
        }
        for (var field : modFields) {
            try { field.set(to, field.get(from)); }
            catch (IllegalAccessException ignored) { }
        }
    }
    private static int layout() {
        var cfg = WaveMotesConfig.get();
        return java.util.Objects.hash(Minecraft.getInstance().gui.getChat().getWidth(), chat().wavemotes$getLineHeight(),
            cfg.chatMediaEnabled, cfg.mediaScalePercent, cfg.mediaMaxLines, cfg.richTagsEnabled, cfg.mediaImageOverrides.hashCode());
    }
    private static void rebuildHits() {
        hits.clear();
        for (var line : lines.values()) hits.putAll(line.hits());
    }
    /** Exact style objects survive vanilla wrapping. No text/time/author matching,
     * and no marker is overwritten: links, spoilers and media keep their styles. */
    private static void append(MutableComponent out, Component text, Hit hit, Map<Style,Hit> owned) {
        text.visit((style, value) -> {
            // Force a distinct immutable style, preserving its effective appearance.
            Style exact = style.withBold(!style.isBold()).withBold(style.isBold());
            owned.put(exact, hit);
            out.append(Component.literal(value).withStyle(exact));
            return java.util.Optional.empty();
        }, Style.EMPTY);
    }
    private static Rendered display(NativeConnection connection, NativeMessage message) {
        var owned = new java.util.IdentityHashMap<Style,Hit>();
        var out = Component.empty();
        Hit messageHit = new Hit(message.id(), "message", "");
        if (!message.replyTo().isEmpty() && !message.deleted()) {
            var parent = connection.message(message.replyTo());
            String quote = parent == null || !parent.channel().equals(message.channel())
                ? Component.translatable("wavechat.native.reply_hidden").getString() : parent.name() + ": "
                    + (parent.deleted() ? Component.translatable("wavechat.native.deleted").getString()
                        : parent.body().replace('\n', ' '));
            append(out, xyz.w4ve.wavemotes.client.reply.ChatReply.quote(Minecraft.getInstance().font.plainSubstrByWidth(quote,
                Math.max(1, Minecraft.getInstance().gui.getChat().getWidth() - 20))).append("\n"),
                new Hit(message.id(), "jump", message.replyTo()), owned);
        }
        var teamColor = message.origin().equals(connection.instance()) ? teamColor(message.name()) : null;
        var name = Component.literal(message.name()).withStyle(style -> style.withColor(teamColor).withHoverEvent(
            new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                Component.literal(message.subject() + " · " + message.channel()))));
        Component body = message.deleted() ? Component.translatable("wavechat.native.deleted").withStyle(net.minecraft.ChatFormatting.GRAY)
            : Component.literal(message.body());
        if (!message.deleted()) {
            // The hub carries emotes as readable ":name:" (vanilla players read that). Drawn
            // as the community's glyphs here, the same rule CommunityEmoteChatMixin applies to
            // ordinary lines: this line is inserted without going through addMessage.
            if (!xyz.w4ve.wavemotes.client.LiveEmoteGlyphs.community().isEmpty() && WaveMotesConfig.get().builtinEmotesEnabled)
                body = Component.literal(xyz.w4ve.wavemotes.client.EmoteCatalog.expandShortcodes(
                    message.body(), true, false, java.util.Set.of()));
            body = ChatRich.decorate(body);
            body = JamInvite.decorate(body);
            if (WaveMotesConfig.get().richTagsEnabled) body = RichTags.decorate(body);
            body = ChatLinks.decorate(body);
        }
        // A server's own line ("Alice joined cmp") has nobody speaking it.
        Component normal = message.subject().startsWith("server:") ? body
            : Component.translatable("chat.type.text", name, body);
        var cfg = WaveMotesConfig.get();
        if (cfg.chatMediaEnabled && !message.deleted()) {
            var nativeChat = Minecraft.getInstance().gui.getChat();
            normal = ChatMedia.expand(normal, Math.max(1, (int)(nativeChat.getWidth()/nativeChat.getScale())),
                chat().wavemotes$getLineHeight(), cfg.mediaScalePercent, cfg.mediaMaxLines);
        }
        // From another server of the community: say which, the way the
        // players without the mod read it ([cmp] ...). Own server: nothing.
        var tag = connection.serverTags().get(message.origin());
        if (tag != null && !message.origin().equals(connection.instance())) {
            var color = net.minecraft.ChatFormatting.getByName(tag.color());
            if (color == null || !color.isColor()) color = net.minecraft.ChatFormatting.GRAY;
            append(out, Component.literal("[" + tag.label() + "] ").withStyle(color), messageHit, owned);
        }
        // From Discord: the hub tags its origin "[dc]" (above), which is what makes the
        // renderer draw the author's Discord picture instead of a skin. Ask for it.
        if (message.subject().startsWith("discord:"))
            askAvatar(connection, message.subject().substring("discord:".length()), message.name());
        append(out, normal, messageHit, owned);
        if (!message.reactions().isEmpty() && !message.deleted()) {
            append(out, Component.literal("\n"), messageHit, owned);
            new java.util.TreeMap<>(message.reactions()).forEach((emoji, count) -> {
                append(out, Component.literal(emoji + " " + count + "  ").withStyle(net.minecraft.ChatFormatting.GRAY),
                    new Hit(message.id(), "react", emoji), owned);
            });
        }
        return new Rendered(out, owned);
    }
    private static final Map<String,Long> askedAvatars = new java.util.concurrent.ConcurrentHashMap<>();
    /** Once per Discord author and name (again after a minute if the hub did not know it yet):
     *  the hub knows their picture from the bridge. */
    private static void askAvatar(NativeConnection connection, String discordId, String name) {
        String key = discordId + "\n" + name;
        long now = System.currentTimeMillis();
        Long before = askedAvatars.get(key);
        if (before != null && (before == Long.MAX_VALUE || now - before < 60_000)) return;
        if (askedAvatars.size() > 500) askedAvatars.clear();
        askedAvatars.put(key, now);
        java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try { return connection.discordAvatar(discordId); } catch (Exception ignored) { return null; }
        }).thenAccept(url -> {
            if (url == null) return;
            askedAvatars.put(key, Long.MAX_VALUE);
            Minecraft.getInstance().execute(() -> {
                DiscordAvatars.remember(name, url);
                MinecraftChatRenderer.invalidate();
            });
        });
    }
    /** The colour of a player's scoreboard team on this server, as vanilla chat paints the name; null if none. */
    private static net.minecraft.ChatFormatting teamColor(String player) {
        var level = Minecraft.getInstance().level;
        if (level == null) return null;
        var team = level.getScoreboard().getPlayersTeam(player);
        var color = team == null ? null : team.getColor();
        return color != null && color.isColor() && color != net.minecraft.ChatFormatting.WHITE
            && color != net.minecraft.ChatFormatting.RESET ? color : null;
    }
    public static Hit hitAt(double x, double y) {
        if (owner == null || !owner.viewReady()) return null;
        return hits.get(Minecraft.getInstance().gui.getChat().getClickedComponentStyleAt(x, y));
    }
    /** The hub's time for a projected line, or -1 (see ChatTimeline.mirror). */
    public static long createdAt(GuiMessage gui) {
        for (var line : lines.values()) if (line.gui() == gui) return line.message().createdMillis();
        return -1;
    }
    private static NativeTimeline.Message ownerOf(GuiMessage gui) {
        if (gui == null) return null;
        for (var entry : lines.entrySet()) if (entry.getValue().gui() == gui) return owner.message(entry.getKey());
        return null;
    }
    public static NativeTimeline.Message messageAt(double x, double y) {
        if (owner == null || !owner.viewReady()) return null;
        if (MinecraftChatRenderer.active()) {
            // WaveChat draws the chat: its rows are not Minecraft's wrapped lines.
            var entry = MinecraftChatRenderer.entryAt(x, y);
            return ownerOf(entry == null ? null : entry.message);
        }
        var access = chat();
        int row = access.wavemotes$getMessageLineIndexAt(access.wavemotes$screenToChatX(x), access.wavemotes$screenToChatY(y));
        if (row < 0 || row >= access.wavemotes$trimmedMessages().size()) return null;
        String[] id = {null};
        access.wavemotes$trimmedMessages().get(row).content().accept((index, style, codepoint) -> {
            Hit hit = hits.get(style);
            if (hit != null) { id[0] = hit.id(); return false; }
            return true;
        });
        return id[0] == null ? null : owner.message(id[0]);
    }
    public static boolean jump(String id) {
        if (owner == null || !owner.viewReady() || owner.message(id) == null) return false;
        if (MinecraftChatRenderer.active()) {
            Line line = lines.get(id);
            return line != null && MinecraftChatRenderer.jumpTo(line.gui());
        }
        var access = chat();
        for (int row = 0; row < access.wavemotes$trimmedMessages().size(); row++) {
            boolean[] found = {false};
            access.wavemotes$trimmedMessages().get(row).content().accept((index, style, cp) -> {
                Hit hit = hits.get(style); found[0] = hit != null && hit.id().equals(id); return !found[0];
            });
            if (found[0]) { access.wavemotes$setScrollbarPos(row); return true; }
        }
        return false;
    }
    /** Explicit history navigation, still using Minecraft's normal bounded viewport. */
    public static void showHistory(NativeConnection connection, String channel, String focus) {
        if (!connection.viewReady()) return;
        for (var message : connection.viewMessages(channel)) accept(connection, message.canonical());
        jump(focus);
    }
}
