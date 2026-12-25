package xyz.w4ve.wavemotes.client.chat;

import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import xyz.w4ve.wavemotes.client.hub.NativeConnection;
import xyz.w4ve.wavemotes.client.hub.NativeIdentity;

/** Native channel view. Every action uses opaque IDs and this connection's W4VE identity. */
public final class NativeChatScreen extends Screen {
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(4), task -> { var thread = new Thread(task, "wavechat-native-actions"); thread.setDaemon(true); return thread; });
    private NativeConnection connection;
    private List<NativeConnection.Channel> channels = List.of();
    private String channel = "", selected = "", reply = "", editing = "", status = "";
    private int page;
    private boolean busy;
    private int editingRevision;
    private EditBox input;
    private Button send, previous, next, respond, edit, delete, react, cancel, older, recent, profile;
    private List<NativeTimeline.Message> shown = List.of();
    private final NativeChatViewport viewport = new NativeChatViewport();
    private final Map<String,String> drafts = new HashMap<>();
    private final Map<String,Rendered> rendered = new HashMap<>();
    private String composeDraft = "";
    private String pendingFocus = "";
    private int layoutWidth;
    private record Rendered(NativeTimeline.Message message, List<FormattedCharSequence> lines, int quoteLines) {}

    public NativeChatScreen() { super(Component.literal("WaveChat")); }
    @Override protected void init() {
        String draft = input == null ? "" : input.getValue();
        input = new EditBox(font, 12, height - 32, Math.max(40, width - 100), 20, Component.literal(net.minecraft.client.resources.language.I18n.get("wavechat.native.message")));
        input.setMaxLength(8000); input.setValue(draft); addRenderableWidget(input);
        send = addRenderableWidget(Button.builder(Component.literal(net.minecraft.client.resources.language.I18n.get("wavechat.native.send")), b -> send()).bounds(width - 82, height - 32, 70, 20).build());
        profile = addRenderableWidget(Button.builder(Component.literal(net.minecraft.client.resources.language.I18n.get("wavechat.native.profile")), b -> {
            if (!busy) Minecraft.getInstance().setScreen(new NativeProfileScreen(this));
        }).bounds(width-74,6,60,20).build());
        previous = addRenderableWidget(Button.builder(Component.literal(net.minecraft.client.resources.language.I18n.get("wavechat.native.prev_channel")), b -> change(-1)).bounds(12, 30, 78, 20).build());
        next = addRenderableWidget(Button.builder(Component.literal(net.minecraft.client.resources.language.I18n.get("wavechat.native.next_channel")), b -> change(1)).bounds(94, 30, 78, 20).build());
        older = addRenderableWidget(Button.builder(Component.literal(net.minecraft.client.resources.language.I18n.get("wavechat.native.older")), b -> {
            if (busy || !editing.isEmpty()) return;
            String destination = channel;
            action(c -> { c.loadEarlier(destination); return null; }, false,
                () -> { selected = ""; reply = ""; viewport.reset(); layoutWidth = 0; });
        }).bounds(width - 158, 30, 70, 20).build());
        recent = addRenderableWidget(Button.builder(Component.literal(net.minecraft.client.resources.language.I18n.get("wavechat.native.recent")), b -> {
            if (busy || connection == null || !editing.isEmpty()) return;
            connection.leaveHistory(); selected = ""; reply = ""; viewport.reset(); layoutWidth = 0;
        }).bounds(width - 84, 30, 70, 20).build());
        respond = button(net.minecraft.client.resources.language.I18n.get("wavechat.native.reply"), 12, () -> { cancelEdit(); reply = selected; input.setFocused(true); });
        edit = button(net.minecraft.client.resources.language.I18n.get("wavechat.native.edit"), 96, () -> {
            var message = selected(); if (message == null) return;
            if (editing.isEmpty()) composeDraft = input.getValue();
            editing = selected; editingRevision = message.revision(); reply = ""; input.setValue(message.body()); input.setFocused(true);
        });
        delete = button(net.minecraft.client.resources.language.I18n.get("wavechat.native.delete"), 180, () -> {
            var message = selected(); if (message != null) action(c -> c.delete(message.id(), message.revision(), nonce()), false);
        });
        react = button("♥", 264, () -> {
            var message = selected(); if (message != null) action(c -> c.react(message.id(), "♥", !message.ownReactions().contains("♥"), nonce()), false);
        });
        cancel = button(net.minecraft.client.resources.language.I18n.get("wavechat.native.cancel"), 348, () -> { cancelEdit(); reply = ""; });
        layoutWidth = 0;
        setInitialFocus(input);
    }
    private Button button(String label, int x, Runnable action) {
        int slot = (x - 12) / 84, size = Math.max(40, (width - 40) / 5);
        return addRenderableWidget(Button.builder(Component.literal(label), b -> { if (!busy) action.run(); }).bounds(12 + slot * (size + 4), height - 58, size, 20).build());
    }
    private void change(int direction) {
        if (channels.isEmpty() || busy) return;
        cancelEdit(); drafts.put(channel, input.getValue());
        if (connection != null) connection.leaveHistory();
        page = Math.floorMod(page + direction, channels.size()); channel = channels.get(page).id();
        selected = ""; reply = ""; editing = ""; pendingFocus = ""; input.setValue(drafts.getOrDefault(channel, ""));
        viewport.reset(); layoutWidth = 0;
    }
    private void cancelEdit() {
        if (!editing.isEmpty()) { input.setValue(composeDraft); composeDraft = ""; editing = ""; }
    }
    private NativeTimeline.Message selected() { return connection == null ? null : connection.message(selected); }
    @Override public void tick() {
        var current = NativeIdentity.connection();
        if (connection != current) {
            connection = current; channels = List.of(); channel = ""; selected = ""; reply = ""; editing = "";
            status = ""; busy = false; pendingFocus = ""; input.setValue("");
            composeDraft = ""; drafts.clear(); viewport.reset(); rendered.clear(); shown = List.of(); layoutWidth = 0;
        }
        var available = connection == null ? List.<NativeConnection.Channel>of() : connection.visibleChannels();
        if (!available.equals(channels)) {
            channels = available;
            drafts.keySet().retainAll(channels.stream().map(NativeConnection.Channel::id).toList());
            page = 0;
            for (int i = 0; i < channels.size(); i++) if (channels.get(i).id().equals(channel)) page = i;
            String updated = channels.isEmpty() ? "" : channels.get(page).id();
            if (!updated.equals(channel)) {
                selected = ""; reply = ""; editing = ""; composeDraft = ""; pendingFocus = "";
                input.setValue(drafts.getOrDefault(updated, "")); viewport.reset(); layoutWidth = 0;
            }
            channel = updated;
        }
        boolean ready = connection != null && connection.viewReady() && NativeIdentity.rendererReady() && !channels.isEmpty();
        var message = ready ? selected() : null;
        boolean own = message != null && (connection.subject().equals(message.subject()) || channels.get(page).moderate());
        send.active = ready && channels.get(page).publish() && !busy && !input.getValue().isBlank();
        previous.active = next.active = ready && !busy && channels.size() > 1;
        older.active = ready && !busy && editing.isEmpty() && connection.canLoadEarlier(channel);
        recent.active = ready && !busy && editing.isEmpty() && connection.historyActive(channel);
        respond.active = react.active = !busy && message != null && !message.deleted();
        edit.active = delete.active = !busy && own && !message.deleted();
        cancel.active = !busy;
        input.setEditable(!busy);
        if (!ready) shown = List.of();
    }
    private static String nonce() { return UUID.randomUUID().toString().replace("-", ""); }
    private void send() {
        if (!send.active) return;
        String text = input.getValue(), target = editing, parent = reply, destination = channel, requestNonce = nonce();
        int expectedRevision = editingRevision;
        var message = target.isEmpty() ? null : selected();
        if (!target.isEmpty() && (message == null || !target.equals(message.id()))) return;
        action(c -> target.isEmpty() ? c.publish(destination, text, requestNonce, parent.isEmpty() ? null : parent)
                                    : c.edit(target, text, expectedRevision, requestNonce), true);
    }
    @FunctionalInterface private interface Action { Object run(NativeConnection connection) throws Exception; }
    private void action(Action action, boolean clearInput) {
        action(action, clearInput, () -> {});
    }
    private void action(Action action, boolean clearInput, Runnable acceptedAction) {
        var expected = connection;
        boolean editingAction = clearInput && !editing.isEmpty();
        if (busy || expected == null || expected != NativeIdentity.connection() || !expected.viewReady()) return;
        busy = true; input.setEditable(false); status = net.minecraft.client.resources.language.I18n.get("wavechat.native.sending");
        try {
            WORKER.execute(() -> {
                boolean accepted = false;
                try {
                    if (expected == NativeIdentity.connection()) { action.run(expected); accepted = true; expected.refreshView(); }
                } catch (Exception unavailable) { /* No raw parser/network exception may expose credentials. */ }
                boolean success = accepted;
                Minecraft client = Minecraft.getInstance();
                client.execute(() -> {
                    if (client.screen != this || connection != expected || expected != NativeIdentity.connection()) return;
                    busy = false; status = success ? "" : net.minecraft.client.resources.language.I18n.get("wavechat.native.failed");
                    if (success && clearInput) {
                        input.setValue(editingAction ? composeDraft : "");
                        reply = ""; editing = ""; composeDraft = "";
                        if (input.getValue().isEmpty()) drafts.remove(channel); else drafts.put(channel, input.getValue());
                        if (!editingAction) { expected.leaveHistory(); viewport.reset(); layoutWidth = 0; }
                    }
                    if (success) acceptedAction.run();
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException full) { busy = false; status = net.minecraft.client.resources.language.I18n.get("wavechat.native.wait"); }
    }
    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        String caption = title.getString() + (channels.isEmpty() ? "" : " · " + channels.get(page).name());
        graphics.drawCenteredString(font, font.plainSubstrByWidth(caption, Math.max(1, width - 180)), (width-74) / 2, 12, 0xFFFFFFFF);
        String heading = channels.isEmpty() ? (NativeIdentity.announced() ? net.minecraft.client.resources.language.I18n.get("wavechat.native.connecting") : net.minecraft.client.resources.language.I18n.get("wavechat.native.not_announced"))
                                           : channels.get(page).name();
        if (connection != null && connection.historyActive(channel)) heading = net.minecraft.client.resources.language.I18n.get("wavechat.native.history_prefix") + heading;
        // With no channel there is nothing between the arrows to name: the reason goes in the
        // empty middle, where it fits ("This server d" is what the slot left of it).
        if (channels.isEmpty()) graphics.drawCenteredString(font, font.plainSubstrByWidth(heading, width - 24), width / 2, 74, 0xFFCCCCCC);
        else if (width > 380) graphics.drawString(font, font.plainSubstrByWidth(heading, width - 356), 180, 36, 0xFFFFFFFF);
        layout();
        int bottom = Math.max(62, height - 82);
        graphics.enableScissor(10, 62, width - 10, bottom);
        for (var row : viewport.visible()) {
            var entry = rendered.get(row.item().id());
            if (entry == null) continue;
            var message = entry.message(); int y = 62 + row.top();
            if (message.id().equals(selected)) graphics.fill(10, y - 1, width - 10, y + row.item().height() - 2, 0x603F6080);
            for (int i = 0; i < entry.lines().size(); i++) {
                graphics.drawString(font, entry.lines().get(i), 14, y, i < entry.quoteLines() || message.deleted() ? 0x999999 : 0xFFFFFF);
                y += font.lineHeight;
            }
        }
        graphics.disableScissor();
        if (viewport.maximum() > 0 && bottom > 62) {
            int span = bottom - 62, thumb = Math.max(8, span * span / (span + viewport.maximum()));
            int top = 62 + (span - thumb) * (viewport.maximum() - viewport.offset()) / viewport.maximum();
            graphics.fill(width - 8, 62, width - 6, bottom, 0x60333333);
            graphics.fill(width - 8, top, width - 6, top + thumb, 0xFFBBBBBB);
        }
        String notice = connection != null && connection.viewReady() && !NativeIdentity.rendererReady() ? net.minecraft.client.resources.language.I18n.get("wavechat.native.waiting_chat")
            : !status.isEmpty() ? status : !editing.isEmpty() ? net.minecraft.client.resources.language.I18n.get("wavechat.native.editing") : !reply.isEmpty() ? net.minecraft.client.resources.language.I18n.get("wavechat.native.replying") : "";
        graphics.drawString(font, font.plainSubstrByWidth(notice, width - 24), 12, height - 76, 0xFFCCCCCC);
    }
    @Override public boolean mouseClicked(double x, double y, int button) {
        if (!busy && x >= 10 && x < width - 10 && y >= 62 && y < height - 82) {
            layout();
            for (var row : viewport.visible()) if (y >= 62 + row.top() && y < 62 + row.top() + row.item().height()) {
                if (button == 0) {
                    cancelEdit(); selected = row.item().id(); reply = ""; input.setFocused(false); return true;
                }
                if (button == 1) {
                    var target = rendered.get(row.item().id()).message().replyTo();
                    if (!target.isEmpty() && viewport.jumpTo(target)) { cancelEdit(); selected = target; reply = ""; }
                    else if (!target.isEmpty()) {
                        String destination = channel;
                        action(c -> { c.focusMessage(destination, target); return null; }, false,
                            () -> { cancelEdit(); selected = target; reply = ""; pendingFocus = target; layoutWidth = 0; });
                    } else status = net.minecraft.client.resources.language.I18n.get("wavechat.native.not_a_reply");
                    return true;
                }
            }
        }
        return super.mouseClicked(x, y, button);
    }
    private void layout() {
        var messages = connection != null && connection.viewReady() ? connection.viewMessages(channel) : List.<NativeTimeline.Message>of();
        if (layoutWidth != width || !messages.equals(shown)) {
            shown = messages; layoutWidth = width; rendered.clear();
            for (var message : shown) {
                var lines = new ArrayList<FormattedCharSequence>(); int quote = 0;
                if (!message.replyTo().isEmpty()) {
                    var parent = connection.message(message.replyTo());
                    String text = parent == null || !parent.channel().equals(channel) ? net.minecraft.client.resources.language.I18n.get("wavechat.native.reply_hidden")
                        : parent.name() + ": " + (parent.deleted() ? net.minecraft.client.resources.language.I18n.get("wavechat.native.deleted") : parent.body().replace('\n', ' '));
                    lines.add(xyz.w4ve.wavemotes.client.reply.ChatReply.quote(font.plainSubstrByWidth(text, Math.max(1, width - 44))).getVisualOrderText()); quote = 1;
                }
                lines.addAll(font.split(xyz.w4ve.wavemotes.client.EmojiFont.literal(message.name() + ": " + (message.deleted() ? net.minecraft.client.resources.language.I18n.get("wavechat.native.deleted") : message.body())), Math.max(1, width - 36)));
                if (!message.reactions().isEmpty()) {
                    var labels = new ArrayList<String>();
                    new TreeMap<>(message.reactions()).forEach((emoji, count) -> labels.add(emoji + " " + count));
                    lines.addAll(font.split(xyz.w4ve.wavemotes.client.EmojiFont.literal(String.join(" · ", labels)), Math.max(1, width - 36)));
                }
                rendered.put(message.id(), new Rendered(message, List.copyOf(lines), quote));
            }
        }
        viewport.update(shown.stream().map(message -> new NativeChatViewport.Item(message.id(),
            Math.max(font.lineHeight, rendered.get(message.id()).lines().size() * font.lineHeight) + 6)).toList(), Math.max(0, height - 144));
        if (!pendingFocus.isEmpty()) { viewport.jumpTo(pendingFocus); pendingFocus = ""; }
    }
    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (x >= 10 && x < width - 10 && y >= 62 && y < height - 82) {
            layout(); viewport.scroll(vertical * font.lineHeight * 3); return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }
    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == 257 || key == 335) { send(); return true; }
        if (key == 266 || key == 267) { layout(); viewport.scroll((key == 266 ? 1 : -1) * Math.max(font.lineHeight, height - 154)); return true; }
        if (!busy && key == 256 && (!editing.isEmpty() || !reply.isEmpty())) { cancelEdit(); reply = ""; return true; }
        return super.keyPressed(key, scan, modifiers);
    }
    @Override public boolean isPauseScreen() { return false; }
}
