package xyz.w4ve.wavemotes.client.chat;

import net.minecraft.Util;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;
import xyz.w4ve.wavemotes.client.hub.NativeConnection;
import xyz.w4ve.wavemotes.client.hub.NativeIdentity;
import xyz.w4ve.wavemotes.client.media.ChatMedia;
import xyz.w4ve.wavemotes.client.media.ChatImageControls;
import xyz.w4ve.wavemotes.client.media.MediaViewerScreen;
import xyz.w4ve.wavemotes.client.mixin.ChatComponentAccessor;
import xyz.w4ve.wavemotes.client.reply.ChatContextMenu;
import xyz.w4ve.wavemotes.server.NativeMessage;

/** Native operations attached to vanilla ChatScreen. All state is connection-owned. */
public final class NativeChatInput {
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(8), task -> { var thread = new Thread(task, "wavechat-native-input"); thread.setDaemon(true); return thread; });
    private ChatScreen screen;
    private EditBox input;
    private NativeConnection connection;
    private String context = "", reply = "", editing = "", composeDraft = "", status = "";
    private int revision;
    private boolean busy;
    private ChatContextMenu menu;
    private Request retry;
    private record Request(String channel, String body, String reply, String editing, int revision, String nonce) {
        boolean same(String channel, String body, String reply, String editing, int revision) {
            return this.channel.equals(channel) && this.body.equals(body) && this.reply.equals(reply)
                && this.editing.equals(editing) && this.revision == revision;
        }
    }
    public NativeChatInput(ChatScreen screen, EditBox input) { bind(screen, input); tick(); }
    public void bind(ChatScreen screen, EditBox input) { this.screen = screen; this.input = input; }
    private boolean current() {
        return connection != null && connection == NativeIdentity.connection()
            && context.equals(connection.connectionContext()) && connection.viewReady();
    }
    public void tick() {
        var observed = NativeIdentity.connection();
        String nextContext = observed == null ? "" : observed.connectionContext();
        if (observed != connection || !nextContext.equals(context)) {
            if (!editing.isEmpty()) input.setValue("");
            connection = observed; context = nextContext; reply = editing = composeDraft = status = "";
            menu = null; retry = null; busy = false;
        }
        if (connection != null && (!editing.isEmpty() || !reply.isEmpty())) {
            var target = connection.message(editing.isEmpty() ? reply : editing);
            if (!current() || target == null || target.deleted()) cancel();
        }
    }
    /** General is W4VE's existing public game channel. Never choose a private
     * alternative when a directory is ambiguous. Commands still go to Minecraft. */
    private String destination() {
        if (!current()) return "";
        if (!editing.isEmpty() || !reply.isEmpty()) {
            var target = connection.message(editing.isEmpty() ? reply : editing);
            return target == null ? "" : target.channel();
        }
        return connection.visibleChannels().stream().filter(channel -> channel.id().equals("general") && channel.publish())
            .map(NativeConnection.Channel::id).findFirst().orElse("");
    }
    public boolean send(String raw, boolean addToRecent) {
        tick();
        if (!NativeIdentity.announced() || raw.isBlank() || raw.stripLeading().startsWith("/")) return false;
        // A plain message goes through the game's own chat, like always: the
        // server sees it (MCDR's !!commands, its log, its plugins), captures
        // it for the community and gives it an id there. Only what plain chat
        // cannot carry (a reply that points at a message, an edit) goes to
        // the hub directly. Native chat must not switch anything off.
        if (editing.isEmpty() && reply.isEmpty()) return sendTranslated(raw, addToRecent);
        String channel = destination();
        if (channel.isEmpty() || !NativeIdentity.rendererReady()) {
            // Ordinary game chat remains usable while discovery/session is down.
            return !editing.isEmpty() || !reply.isEmpty();
        }
        if (busy) return true;
        // Straight to the hub, so nothing on the way turns emote glyphs back into ":name:"
        // (plain chat gets that from ReadableEmotePacketMixin). Discord and vanilla read this.
        String body = xyz.w4ve.wavemotes.client.CommunityEmoteCodec.readable(
            ((NativeChatHost)screen).wavechat$normalizeNative(raw));
        if (retry == null || !retry.same(channel, body, reply, editing, revision))
            retry = new Request(channel, body, reply, editing, revision, nonce());
        Request request = retry;
        if (addToRecent) Minecraft.getInstance().gui.getChat().addRecentChat(raw);
        String draft = input.getValue();
        String preserved = composeDraft;
        run(c -> request.editing.isEmpty()
            ? c.publish(request.channel, request.body, request.nonce, request.reply.isEmpty() ? null : request.reply)
            : c.edit(request.editing, request.body, request.revision, request.nonce), () -> {
                reply = editing = composeDraft = ""; retry = null;
                if (Minecraft.getInstance().screen == screen) input.setValue(request.editing.isEmpty() ? "" : preserved);
                else if (!request.editing.isEmpty() && !preserved.isEmpty()) reopen(preserved);
            }, () -> reopen(draft));
        return true;
    }
    // ------------------------------------------------ translating what I write
    //
    // Two chips above the chat box say, in plain words, what happens to chat:
    // "Send in: EN" (what I write goes out in English) and "Read in ES: on"
    // (what others write gets a line in my language under it). A click
    // changes each. Translated text still goes through the game's own chat,
    // so the server sees an ordinary message.

    private static final List<String> LANGUAGES = List.of("en", "es", "pt");
    private boolean passThrough, sendAsTyped;
    private int outX, outW, inX, inW, chipY;

    private static boolean translation() {
        return NativeIdentity.announced() && xyz.w4ve.wavemotes.client.hub.Hubs.current() != null
            && xyz.w4ve.wavemotes.client.hub.Hubs.can("translate");
    }

    /** The player's own language, as the hub knows languages. */
    static String ownLanguage() {
        String code = Minecraft.getInstance().options.languageCode;
        String own = code == null || code.length() < 2 ? "en" : code.substring(0, 2);
        return LANGUAGES.contains(own) ? own : "en";
    }

    private static String outgoing() {
        String target = WaveMotesConfig.get().outgoingTranslate;
        return target != null && LANGUAGES.contains(target) && !target.equals(ownLanguage()) ? target : "";
    }

    private boolean sendTranslated(String raw, boolean addToRecent) {
        String target = outgoing();
        if (passThrough || target.isEmpty() || !current() || raw.stripLeading().startsWith("!!")) return false;
        if (sendAsTyped) { sendAsTyped = false; return false; }
        var expected = connection;
        String source = ownLanguage();
        if (addToRecent) Minecraft.getInstance().gui.getChat().addRecentChat(raw);
        java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try { return expected.translate(raw, source, target); }
            catch (Exception unavailable) { return null; }
        }).thenAccept(text -> Minecraft.getInstance().execute(() -> {
            if (expected != NativeIdentity.connection()) return;
            if (text == null || text.isBlank()) {
                // Never lost and never sent untranslated without asking: the
                // words come back, and Enter again sends them as typed.
                sendAsTyped = true;
                reopen(raw);
                status = Component.translatable("wavechat.translate.out_failed").getString();
                return;
            }
            passThrough = true;
            try { screen.handleChatInput(text, false); } finally { passThrough = false; }
            if (!text.strip().equals(raw.strip()))
                Minecraft.getInstance().gui.getChat().addMessage(Component.translatable("wavechat.translate.you_wrote", raw)
                    .withStyle(net.minecraft.ChatFormatting.GRAY, net.minecraft.ChatFormatting.ITALIC));
        }));
        return true;
    }

    private Component outLabel() {
        String target = outgoing();
        return target.isEmpty() ? Component.translatable("wavechat.translate.out_off")
            : Component.translatable("wavechat.translate.out", target.toUpperCase(java.util.Locale.ROOT));
    }

    private Component inLabel() {
        return Component.translatable(WaveMotesConfig.get().autoTranslate ? "wavechat.translate.in_on" : "wavechat.translate.in_off",
            ownLanguage().toUpperCase(java.util.Locale.ROOT));
    }

    private void renderChips(GuiGraphics graphics, int mouseX, int mouseY) {
        if (!translation()) { outW = inW = 0; return; }
        var font = Minecraft.getInstance().font;
        chipY = screen.height - 27;
        Component out = outLabel(), in = inLabel();
        outW = font.width(out) + 8; inW = font.width(in) + 8;
        inX = screen.width - 2 - inW; outX = inX - 3 - outW;
        chip(graphics, font, out, outX, outW, !outgoing().isEmpty(), inside(mouseX, mouseY, outX, outW));
        chip(graphics, font, in, inX, inW, WaveMotesConfig.get().autoTranslate, inside(mouseX, mouseY, inX, inW));
    }

    private void chip(GuiGraphics graphics, net.minecraft.client.gui.Font font, Component text, int x, int w,
                      boolean on, boolean hover) {
        graphics.fill(x, chipY, x + w, chipY + 11, hover ? 0xCC333333 : 0x99000000);
        graphics.drawString(font, text, x + 4, chipY + 2, on ? 0xFF55FFFF : 0xFFAAAAAA, false);
    }

    private boolean inside(double x, double y, int left, int width) {
        return width > 0 && x >= left && x < left + width && y >= chipY && y < chipY + 11;
    }

    private boolean clickChips(double x, double y) {
        if (!translation()) return false;
        var cfg = WaveMotesConfig.get();
        if (inside(x, y, outX, outW)) {
            // Off, then each language that is not mine, then off again.
            var choices = new ArrayList<String>(); choices.add("");
            for (String language : LANGUAGES) if (!language.equals(ownLanguage())) choices.add(language);
            cfg.outgoingTranslate = choices.get((choices.indexOf(outgoing()) + 1) % choices.size());
            sendAsTyped = false; status = "";
            cfg.save(); return true;
        }
        if (inside(x, y, inX, inW)) { cfg.autoTranslate = !cfg.autoTranslate; cfg.save(); return true; }
        return false;
    }

    private void reopen(String draft) {
        var client = Minecraft.getInstance();
        if (!current() || (client.screen != null && client.screen != screen)) return;
        if (client.screen == screen) { input.setValue(draft); return; }
        var restored = new ChatScreen(draft);
        client.setScreen(restored);
        var host = (NativeChatHost)restored;
        bind(restored, host.wavechat$nativeInput());
        host.wavechat$nativeActions(this);
    }
    @FunctionalInterface private interface Action { Object run(NativeConnection connection) throws Exception; }
    private void run(Action action, Runnable accepted, Runnable failed) {
        if (!current() || busy) return;
        var expected = connection; String expectedContext = context;
        busy = true; status = "";
        try {
            WORKER.execute(() -> {
                boolean success = false; NativeMessage message = null;
                try {
                    if (expected != NativeIdentity.connection() || !expectedContext.equals(expected.connectionContext())) return;
                    Object result = action.run(expected); success = true;
                    if (result instanceof com.google.gson.JsonObject object && object.has("id")) message = NativeMessage.parse(object);
                    try { expected.refreshView(); } catch (Exception unavailable) { /* The write was accepted; do not duplicate it. */ }
                } catch (Exception unavailable) { /* No credential-bearing exceptions or message bodies in diagnostics. */ }
                boolean ok = success; NativeMessage canonical = message;
                Minecraft.getInstance().execute(() -> {
                    if (connection != expected || expected != NativeIdentity.connection()
                            || !expectedContext.equals(expected.connectionContext())) return;
                    busy = false;
                    if (ok) {
                        if (canonical != null) NativeChatProjection.accept(expected, canonical);
                        accepted.run();
                    } else { status = Component.translatable("wavechat.native.failed").getString(); failed.run(); }
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException full) {
            busy = false; status = Component.translatable("wavechat.native.busy").getString(); failed.run();
        }
    }
    public void respond(String id) {
        tick(); var target = current() ? connection.message(id) : null;
        if (busy || target == null || target.deleted()) return;
        cancel(); reply = id; input.setFocused(true); input.setMaxLength(256);
    }
    public void edit(String id) {
        tick(); var target = current() ? connection.message(id) : null;
        if (busy || target == null || target.deleted() || !mayChange(target)) return;
        cancel(); composeDraft = input.getValue(); editing = id; revision = target.revision();
        input.setMaxLength(8192); input.setValue(target.body()); input.moveCursorToEnd(false); input.setFocused(true);
    }
    private boolean mayChange(NativeTimeline.Message target) {
        return connection.subject().equals(target.subject()) || connection.visibleChannels().stream()
            .anyMatch(channel -> channel.id().equals(target.channel()) && channel.moderate());
    }
    public void react(String id, String emoji) {
        tick(); var target = current() ? connection.message(id) : null;
        if (target == null || target.deleted()) return;
        String requestNonce = nonce(); boolean active = !target.ownReactions().contains(emoji);
        run(c -> c.react(id, emoji, active, requestNonce), () -> {}, () -> {});
    }
    public void jump(String channel, String id) {
        if (!current() || NativeChatProjection.jump(id)) return;
        run(c -> { c.focusMessage(channel, id); return null; },
            () -> NativeChatProjection.showHistory(connection, channel, id), () -> {});
    }
    public boolean click(double x, double y, int button) {
        tick();
        if (!NativeIdentity.announced()) return false;
        if (menu != null) { menu.click(x, y); menu = null; return true; }
        if (((NativeChatHost)screen).wavechat$legacyPopupOpen()) return false;
        if (button == 0 && clickChips(x, y)) return true;
        var message = NativeChatProjection.messageAt(x, y);
        if (message == null) return false;
        if (button == 0) {
            var hit = NativeChatProjection.hitAt(x, y);
            if (hit != null && hit.action().equals("react")) { react(hit.id(), hit.value()); return true; }
            if (hit != null && hit.action().equals("jump")) { jump(message.channel(), hit.value()); return true; }
            return false; // URLs, spoilers, images and emotes keep their existing handlers.
        }
        if (button != 1) return false;
        var items = new ArrayList<ChatContextMenu.Item>();
        String id = message.id();
        if (!message.deleted()) {
            items.add(item("wavechat.native.reply", () -> respond(id)));
            items.add(item("wavechat.native.react", () -> react(id, "♥")));
            if (mayChange(message)) {
                items.add(item("wavechat.menu.edit", () -> edit(id)));
                items.add(item("wavechat.native.delete", () -> run(c -> c.delete(id, message.revision(), nonce()), () -> {}, () -> {})));
            }
        }
        if (!message.replyTo().isEmpty()) items.add(item("wavechat.native.jump", () -> jump(message.channel(), message.replyTo())));
        items.add(item("wavechat.menu.copy", () -> Minecraft.getInstance().keyboardHandler.setClipboard(message.body())));
        if (!message.deleted() && xyz.w4ve.wavemotes.client.hub.Hubs.current() != null
                && xyz.w4ve.wavemotes.client.hub.Hubs.can("translate"))
            items.add(item("wavechat.native.translate", () -> translate(message)));
        items.add(item("wavechat.native.earlier", () -> run(c -> { c.loadEarlier(message.channel()); return null; },
            () -> NativeChatProjection.showHistory(connection, message.channel(), id), () -> {})));
        addMedia(items, x, y);
        menu = new ChatContextMenu(Math.min((int)x, Math.max(0, screen.width - 180)),
            Math.max((int)y, items.size() * 12 + 8), Minecraft.getInstance().font, items);
        return true;
    }
    private void addMedia(List<ChatContextMenu.Item> items, double x, double y) {
        var chat = (ChatComponentAccessor)Minecraft.getInstance().gui.getChat();
        int row = chat.wavemotes$getMessageLineIndexAt(chat.wavemotes$screenToChatX(x), chat.wavemotes$screenToChatY(y));
        var marker = row < 0 ? null : ChatMedia.markerOf(chat.wavemotes$trimmedMessages().get(row).content());
        if (marker != null) {
            items.add(item("wavechat.menu.open_image", () -> Minecraft.getInstance().setScreen(new MediaViewerScreen(marker.id(), screen))));
            String video = ChatMedia.videoSource(marker.id());
            if (video != null) items.add(item("wavechat.menu.open_video", () -> {
                var mc = Minecraft.getInstance();
                mc.setScreen(new net.minecraft.client.gui.screens.ConfirmLinkScreen(ok -> {
                    if (ok) Util.getPlatform().openUri(video);
                    mc.setScreen(screen);
                }, video, false));
            }));
            items.add(item("wavechat.menu.image_smaller", () -> ChatImageControls.resize(chat.wavemotes$trimmedMessages(), row, .75, chat.wavemotes$getLineHeight())));
            items.add(item("wavechat.menu.image_larger", () -> ChatImageControls.resize(chat.wavemotes$trimmedMessages(), row, 1.25, chat.wavemotes$getLineHeight())));
            items.add(item("wavechat.menu.image_hide", () -> ChatImageControls.hide(chat.wavemotes$trimmedMessages(), row, chat.wavemotes$getLineHeight())));
        }
        var external = ChatMedia.externalEmoteOf(Minecraft.getInstance().gui.getChat().getClickedComponentStyleAt(x, y));
        if (external != null) items.add(item("wavechat.native.save_emote", () -> {
            var cfg = WaveMotesConfig.get(); cfg.savedExternalEmotes.put(external.name(), external.id() + (external.animated() ? ".gif" : ".png")); cfg.save();
        }));
    }
    /** The translation goes under the chat as a line of its own, for this player only. */
    private void translate(NativeTimeline.Message message) {
        show(connection, message.name(), message.body(), true);
    }

    // Lines already translated: a line drawn again (a view refresh adopts it
    // once more) must not get a second translation under it.
    private static final java.util.Set<String> TRANSLATED = java.util.Collections.newSetFromMap(
        new java.util.LinkedHashMap<String, Boolean>(64, .75f, false) {
            @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, Boolean> eldest) { return size() > 500; }
        });

    /** Asked by the projection for a line somebody else wrote (auto-translate). */
    static void translateUnder(xyz.w4ve.wavemotes.client.hub.NativeConnection connection, NativeMessage message) {
        if (xyz.w4ve.wavemotes.client.hub.Hubs.current() == null
                || !xyz.w4ve.wavemotes.client.hub.Hubs.can("translate") || !TRANSLATED.add(message.id())) return;
        show(connection, message.name(), message.body(), false);
    }

    /**
     * One line in the player's own language under the chat. Asked for by the
     * player: a failure says so. Automatic: a failure or a line already in the
     * player's language shows nothing at all.
     */
    private static void show(xyz.w4ve.wavemotes.client.hub.NativeConnection expected, String name, String body,
                             boolean asked) {
        String language = ownLanguage();
        java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try { return expected.translate(body, language); }
            catch (Exception unavailable) { return null; }
        }).thenAccept(text -> Minecraft.getInstance().execute(() -> {
            if (expected != NativeIdentity.connection()) return;
            if (text == null && !asked) return;
            if (text != null && !asked && text.strip().equals(body.strip())) return;
            Component line = text == null
                ? Component.translatable("wavechat.native.translate_failed")
                : Component.literal("\u21b3 " + name + ": " + text);
            Minecraft.getInstance().gui.getChat().addMessage(line.copy().withStyle(
                net.minecraft.ChatFormatting.GRAY, net.minecraft.ChatFormatting.ITALIC));
        }));
    }
    private static ChatContextMenu.Item item(String key, Runnable action) { return new ChatContextMenu.Item(Component.translatable(key), action); }
    public boolean escape() {
        if (menu != null) { menu = null; return true; }
        if (editing.isEmpty() && reply.isEmpty()) return false;
        if (!busy) cancel(); return true;
    }
    public boolean blockEnter() {
        tick();
        if (!NativeIdentity.announced()) return false;
        if (busy) return true;
        if ((!editing.isEmpty() || !reply.isEmpty()) && (destination().isEmpty() || !NativeIdentity.rendererReady())) {
            status = Component.translatable("wavechat.native.waiting").getString(); return true;
        }
        return false;
    }
    private void cancel() {
        if (!editing.isEmpty()) input.setValue(composeDraft);
        editing = reply = composeDraft = ""; retry = null; status = "";
        input.setMaxLength(256);
    }
    public void render(GuiGraphics graphics, int x, int y) {
        tick();
        String label = status;
        if (label.isEmpty() && !editing.isEmpty()) label = Component.translatable("wavechat.native.editing").getString();
        if (label.isEmpty() && !reply.isEmpty()) label = Component.translatable("wavechat.native.replying").getString();
        if (!label.isEmpty()) graphics.drawString(Minecraft.getInstance().font, label, 4, screen.height - 28, 0xFFAAAAAA, false);
        renderChips(graphics, x, y);
        if (menu != null) menu.render(graphics, Minecraft.getInstance().font, x, y);
    }
    private static String nonce() { return UUID.randomUUID().toString().replace("-", ""); }
}
