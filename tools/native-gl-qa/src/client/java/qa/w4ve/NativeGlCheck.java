package qa.w4ve;

import com.google.gson.JsonObject;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Button;
import xyz.w4ve.wavemotes.client.chat.NativeChatScreen;
import xyz.w4ve.wavemotes.client.chat.NativeProfileScreen;
import net.minecraft.client.gui.components.MultiLineEditBox;
import xyz.w4ve.wavemotes.client.chat.NativeChatViewport;
import xyz.w4ve.wavemotes.client.chat.NativeChatProjection;
import xyz.w4ve.wavemotes.client.hub.NativeConnection;
import xyz.w4ve.wavemotes.client.hub.NativeIdentity;
import xyz.w4ve.wavemotes.client.mixin.ChatComponentAccessor;
import xyz.w4ve.wavemotes.server.NativeMessage;

/** Only for the network-none GL fixture. Never ship with the companion/client. */
public final class NativeGlCheck implements ClientModInitializer {
    private static final Path ROOT = Path.of("/qa/gl-client");
    private final java.util.concurrent.ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        var thread = new Thread(task, "wavechat-qa-gl-actions"); thread.setDaemon(true); return thread;
    });
    private volatile String id = "", failure = "";
    private volatile String privateId = "";
    private final boolean privateCheck = "true".equals(System.getenv("W4VE_GL_PRIVATE_QA"));
    private volatile boolean busy;
    private int stage, stable;
    private long started;
    private Object previousPlayer;
    private GuiMessage previousLine;
    private boolean respawnSent;
    private final boolean screenCheck = "true".equals(System.getenv("W4VE_GL_SCREEN_QA"));
    private NativeChatScreen nativeScreen;
    private int uiStep;
    private String uiId = "", uiReply = "";
    private volatile String historyReply = "";
    private java.util.Set<String> beforeUi = java.util.Set.of();
    private final String longText = "QA_UI_INITIAL " + "texto de varias líneas para scroll y ajuste de anchura ".repeat(40);

    @Override public void onInitializeClient() {
        if (!"true".equals(System.getenv("W4VE_GL_QA")) || !ROOT.equals(Minecraft.getInstance().gameDirectory.toPath()))
            throw new IllegalStateException("graphics check refuses non-QA game directory");
        started = System.currentTimeMillis();
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }
    private void tick(Minecraft client) {
        if (stage >= 99) return;
        try {
            if (!failure.isEmpty()) throw new IllegalStateException("asynchronous QA request failed");
            if (System.currentTimeMillis() - started > 180000) throw new IllegalStateException("QA graphics deadline");
            if (stage == 8 && !respawnSent && client.player != null && client.player.isDeadOrDying()) {
                respawnSent = true; client.player.respawn(); client.setScreen(null);
            }
            NativeConnection connection = NativeIdentity.connection();
            if (connection == null || !connection.viewReady() || !NativeIdentity.rendererReady() || busy) return;
            if (stage == 9) {
                if (screenActions(client, connection)) finish(client);
                return;
            }
            if (stage == 0) {
                previousPlayer = client.player;
                client.setScreen(new ChatScreen(""));
                stage = 1;
                action(() -> id = connection.publish("general", "QA_GL_INITIAL", nonce(), null).get("id").getAsString());
                return;
            }
            Object line = projectionLine(stage == 5 || stage == 6 ? privateId : id);
            if ((stage <= 4 || stage == 5) && line == null) return;
            NativeMessage message = line == null ? null : message(line);
            GuiMessage gui = line == null ? null : gui(line);
            var all = ((ChatComponentAccessor)client.gui.getChat()).wavemotes$allMessages();
            if (gui != null && all.stream().noneMatch(candidate -> candidate == gui)) throw new AssertionError("projected line detached from real GUI history");
            if (stage == 1 && message.revision() == 1 && message.body().equals("QA_GL_INITIAL")) {
                if (++stable < 5) return;
                screenshot(client, "01-native-created.png"); previousLine = gui; stable = 0; stage = 2;
                action(() -> connection.edit(id, "QA_GL_EDITED", 1, nonce()));
            } else if (stage == 2 && message.revision() == 2 && message.body().equals("QA_GL_EDITED")) {
                if (gui == previousLine || all.stream().anyMatch(candidate -> candidate == previousLine)) throw new AssertionError("edit did not replace the exact GUI object");
                if (++stable < 5) return;
                screenshot(client, "02-native-edited.png"); previousLine = gui; stable = 0; stage = 3;
                action(() -> connection.react(id, "♥", true, nonce()));
            } else if (stage == 3 && message.revision() == 3 && message.reactions().getOrDefault("♥", 0) == 1) {
                if (!message.body().equals("QA_GL_EDITED")) throw new AssertionError("reaction changed the text");
                if (++stable < 5) return;
                screenshot(client, "03-native-reaction.png"); previousLine = gui; stable = 0; stage = 4;
                action(() -> connection.delete(id, 3, nonce()));
            } else if (stage == 4 && message.revision() == 4 && message.deleted()) {
                if (!message.body().isEmpty() || gui.content().getString().contains("QA_GL_EDITED")
                        || all.stream().anyMatch(candidate -> candidate == previousLine)) throw new AssertionError("deleted body remained in real GUI history");
                if (++stable < 5) return;
                screenshot(client, "04-native-deleted.png"); stable = 0;
                if (privateCheck) {
                    stage = 5;
                    action(() -> privateId = connection.publish("qa-private", "QA_GL_PRIVATE_BODY", nonce(), null).get("id").getAsString());
                } else { stage = 8; client.player.connection.sendCommand("kill"); }
            } else if (stage == 5 && message.channel().equals("qa-private") && message.body().equals("QA_GL_PRIVATE_BODY")) {
                if (++stable < 5) return;
                screenshot(client, "05-private-authorized.png"); previousLine = gui; stable = 0; stage = 6;
                Files.writeString(ROOT.resolve("revoke.signal"), "revoke only the explicit QA private-channel grant\n");
            } else if (stage == 6 && line == null && connection.visibleChannels().stream().noneMatch(channel -> channel.id().equals("qa-private"))) {
                if (all.stream().anyMatch(candidate -> candidate == previousLine)) throw new AssertionError("revoked private line remained in GUI");
                if (++stable < 5) return;
                screenshot(client, "06-private-revoked.png"); stable = 0; stage = 8;
                client.player.connection.sendCommand("kill");
            } else if (stage == 8 && client.player != previousPlayer && connection.viewReady()) {
                if (projectionLine(id) != null) throw new AssertionError("respawn retained old player projection");
                if (++stable < 5) return;
                screenshot(client, privateCheck ? "07-native-respawn.png" : "05-native-respawn.png");
                if (screenCheck) { stage = 9; stable = 0; nativeScreen = new NativeChatScreen(); client.setScreen(nativeScreen); }
                else finish(client);
            }
        } catch (Throwable error) {
            var result = new JsonObject(); result.addProperty("ok", false); result.addProperty("stage", stage);
            result.addProperty("error_type", error.getClass().getSimpleName());
            try { Files.writeString(ROOT.resolve("gl-result.json"), result.toString()); } catch (Exception ignored) {}
            stage = 99; worker.shutdownNow(); client.stop();
        }
    }
    private void finish(Minecraft client) throws Exception {
        var result = new JsonObject(); result.addProperty("ok", true); result.addProperty("canonical_id", id);
        result.addProperty("create_edit_react_delete_real_gui", "passed"); result.addProperty("respawn_projection_reset", "passed");
        result.addProperty("online_auth", "not tested; isolated offline account");
        result.addProperty("private_view_revocation", privateCheck ? "passed" : "not tested");
        result.addProperty("native_screen_actions", screenCheck ? "passed" : "not tested");
        result.addProperty("native_history_pages", screenCheck ? "passed" : "not tested");
        result.addProperty("native_self_profile", screenCheck ? "passed" : "not tested");
        Files.writeString(ROOT.resolve("gl-result.json"), result.toString());
        stage = 99; worker.shutdownNow(); client.stop();
    }
    private Object screenField(String name) throws Exception {
        var field = NativeChatScreen.class.getDeclaredField(name); field.setAccessible(true); return field.get(nativeScreen);
    }
    private EditBox input() throws Exception { return (EditBox)screenField("input"); }
    private void click(String field) throws Exception {
        nativeScreen.tick();
        Button button = (Button)screenField(field);
        if (!button.active || !nativeScreen.mouseClicked(button.getX() + button.getWidth()/2., button.getY() + button.getHeight()/2., 0))
            throw new AssertionError("native action button did not accept click");
    }
    private void select(String target, int button) throws Exception {
        var viewport = (NativeChatViewport)screenField("viewport");
        viewport.jumpTo(target);
        var row = viewport.visible().stream().filter(value -> value.item().id().equals(target)).findFirst().orElseThrow();
        int y = Math.max(63, Math.min(nativeScreen.height - 84, 62 + row.top() + 3));
        if (!nativeScreen.mouseClicked(20, y, button)) throw new AssertionError("message click was not handled");
    }
    private java.util.Set<String> ids(NativeConnection connection) {
        return connection.messages("general").stream().map(message -> message.id()).collect(java.util.stream.Collectors.toSet());
    }
    private boolean screenActions(Minecraft client, NativeConnection connection) throws Exception {
        if (uiStep <= 10 && client.screen != nativeScreen) throw new AssertionError("native screen unexpectedly closed");
        var messages = connection.messages("general");
        if (uiStep == 0) {
            beforeUi = ids(connection); input().setValue(longText); click("send"); uiStep = 1; stable = 0;
        } else if (uiStep == 1) {
            var created = messages.stream().filter(message -> !beforeUi.contains(message.id())).toList();
            if (created.size() != 1 || !created.getFirst().body().equals(longText)) return false;
            uiId = created.getFirst().id();
            if (++stable < 5) return false;
            screenshot(client, "08-screen-wrapped.png");
            input().setValue("QA_UI_DRAFT"); client.options.guiScale().set(3); client.resizeDisplay();
            uiStep = 2; stable = 0;
        } else if (uiStep == 2) {
            if (++stable < 5) return false;
            if (!input().getValue().equals("QA_UI_DRAFT")) throw new AssertionError("resize lost draft");
            var viewport = (NativeChatViewport)screenField("viewport");
            nativeScreen.mouseScrolled(20, 80, 0, 3);
            if (viewport.offset() <= 0) throw new AssertionError("wrapped history did not scroll");
            screenshot(client, "09-screen-scale3-scroll.png");
            nativeScreen.mouseScrolled(20, 80, 0, -1000); select(uiId, 0); click("edit");
            input().setValue("QA_UI_EDITED"); nativeScreen.tick(); nativeScreen.keyPressed(257, 0, 0);
            uiStep = 3; stable = 0;
        } else if (uiStep == 3) {
            var edited = connection.message(uiId);
            if (edited == null || edited.revision() != 2 || !edited.body().equals("QA_UI_EDITED")) return false;
            if (++stable < 5) return false;
            if (!input().getValue().equals("QA_UI_DRAFT")) throw new AssertionError("editing discarded compose draft");
            screenshot(client, "10-screen-edited.png"); select(uiId, 0); click("respond");
            beforeUi = ids(connection); input().setValue("QA_UI_REPLY"); click("send"); uiStep = 4; stable = 0;
        } else if (uiStep == 4) {
            var created = messages.stream().filter(message -> !beforeUi.contains(message.id())).toList();
            if (created.size() != 1 || !created.getFirst().replyTo().equals(uiId)) return false;
            uiReply = created.getFirst().id();
            if (++stable < 5) return false;
            screenshot(client, "11-screen-reply.png"); select(uiReply, 0); click("react"); uiStep = 5; stable = 0;
        } else if (uiStep == 5) {
            if (connection.message(uiReply).reactions().getOrDefault("♥", 0) != 1) return false;
            if (++stable < 5) return false;
            screenshot(client, "12-screen-reaction.png"); select(uiReply, 1);
            if (!uiId.equals(screenField("selected"))) throw new AssertionError("reply navigation selected wrong message");
            select(uiReply, 0); click("delete"); uiStep = 6; stable = 0;
        } else if (uiStep == 6) {
            var deleted = connection.message(uiReply);
            if (deleted == null || !deleted.deleted() || !deleted.body().isEmpty()) return false;
            if (++stable < 5) return false;
            screenshot(client, "13-screen-deleted.png");
            uiStep = 7; stable = 0;
            action(() -> {
                for (int i=0;i<125;i++) connection.publish("general", "QA_HISTORY_" + i, nonce(), null);
                historyReply = connection.publish("general", "QA_HISTORY_REPLY", nonce(), uiId).get("id").getAsString();
                connection.refreshView();
            });
        } else if (uiStep == 7) {
            if (historyReply.isEmpty() || connection.messages("general").stream().noneMatch(m -> m.id().equals(historyReply))) return false;
            if (connection.messages("general").size() != 100 || connection.message(uiId) != null)
                throw new AssertionError("live history was not bounded independently");
            input().setValue("QA_HISTORY_DRAFT"); click("older"); uiStep = 8; stable = 0;
        } else if (uiStep == 8) {
            if (!connection.historyActive("general") || (boolean)screenField("busy")) return false;
            if (++stable < 5) return false;
            if (connection.message(uiId) == null || connection.viewMessages("general").size() > 50
                    || !connection.message(uiReply).deleted() || connection.messages("general").size() != 100)
                throw new AssertionError("older page lost canonical/deleted records or polluted live view");
            screenshot(client, "14-history-page.png"); click("recent"); uiStep = 9; stable = 0;
        } else if (uiStep == 9) {
            if (++stable < 5) return false;
            if (connection.historyActive("general") || connection.message(uiId) != null || !input().getValue().equals("QA_HISTORY_DRAFT"))
                throw new AssertionError("recent view failed to restore draft/live messages");
            select(historyReply, 1); uiStep = 10; stable = 0;
        } else if (uiStep == 10) {
            if (!connection.historyActive("general") || (boolean)screenField("busy")) return false;
            if (++stable < 5) return false;
            if (!uiId.equals(screenField("selected")) || connection.message(uiId) == null || !input().getValue().equals("QA_HISTORY_DRAFT"))
                throw new AssertionError("reply failed to navigate outside recent history");
            screenshot(client, "15-history-reply-focus.png"); click("profile"); uiStep = 11; stable = 0;
        } else if (uiStep == 11) {
            if (!(client.screen instanceof NativeProfileScreen) || (boolean)profileField(client,"busy") || profileField(client,"profile") == null) return false;
            ((EditBox)profileField(client,"name")).setValue("QA_ALIAS");
            ((MultiLineEditBox)profileField(client,"bio")).setValue("QA_PROFILE\nsecond line");
            client.options.guiScale().set(2); client.resizeDisplay(); uiStep = 12; stable = 0;
        } else if (uiStep == 12) {
            if (++stable < 5) return false;
            if (!((EditBox)profileField(client,"name")).getValue().equals("QA_ALIAS")
                    || !((MultiLineEditBox)profileField(client,"bio")).getValue().equals("QA_PROFILE\nsecond line"))
                throw new AssertionError("profile resize lost unsaved fields");
            profileClick(client,"save"); uiStep = 13; stable = 0;
        } else if (uiStep == 13) {
            if ((boolean)profileField(client,"busy") || ((JsonObject)profileField(client,"profile")).get("revision").getAsInt() != 1) return false;
            if (++stable < 5) return false;
            screenshot(client,"16-profile-saved.png"); uiStep = 14;
            action(() -> {
                var saved = connection.ownProfile();
                if (!saved.get("account_name").getAsString().equals("BridgeQA_GL") || !saved.get("display_name").getAsString().equals("QA_ALIAS"))
                    throw new AssertionError("profile changed verified account or did not persist");
                connection.updateProfile("QA_OTHER", "concurrent update", 1);
            });
        } else if (uiStep == 14) {
            profileClick(client,"save"); uiStep = 15; stable = 0;
        } else if (uiStep == 15) {
            if ((boolean)profileField(client,"busy")) return false;
            if (!profileField(client,"status").toString().contains("Recarga") || !((EditBox)profileField(client,"name")).getValue().equals("QA_ALIAS"))
                throw new AssertionError("profile conflict overwrote a concurrent edit or discarded draft");
            if (++stable < 5) return false;
            screenshot(client,"17-profile-conflict.png"); profileClick(client,"reload"); uiStep = 16;
        } else if (uiStep == 16) {
            if ((boolean)profileField(client,"busy") || ((JsonObject)profileField(client,"profile")).get("revision").getAsInt() != 2) return false;
            if (!((EditBox)profileField(client,"name")).getValue().equals("QA_OTHER")) throw new AssertionError("profile reload did not recover concurrent edit");
            client.screen.onClose(); uiStep = 17; stable = 0;
        } else if (uiStep == 17) {
            if (++stable < 5) return false;
            if (client.screen != nativeScreen || !input().getValue().equals("QA_HISTORY_DRAFT")) throw new AssertionError("profile return lost chat draft");
            return true;
        }
        return false;
    }
    private Object profileField(Minecraft client,String name) throws Exception {
        var field = NativeProfileScreen.class.getDeclaredField(name); field.setAccessible(true); return field.get(client.screen);
    }
    private void profileClick(Minecraft client,String name) throws Exception {
        client.screen.tick(); var button = (Button)profileField(client,name);
        if (!button.active || !client.screen.mouseClicked(button.getX()+button.getWidth()/2.,button.getY()+10,0))
            throw new AssertionError("profile button did not accept click");
    }
    private Object projectionLine(String target) throws Exception {
        var field = NativeChatProjection.class.getDeclaredField("lines"); field.setAccessible(true);
        return ((Map<?,?>)field.get(null)).get(target);
    }
    private static NativeMessage message(Object line) throws Exception {
        var method = line.getClass().getDeclaredMethod("message"); method.setAccessible(true); return (NativeMessage)method.invoke(line);
    }
    private static GuiMessage gui(Object line) throws Exception {
        var method = line.getClass().getDeclaredMethod("gui"); method.setAccessible(true); return (GuiMessage)method.invoke(line);
    }
    private void action(Checked action) {
        busy = true;
        worker.execute(() -> { try { action.run(); } catch (Exception error) { failure = error.getClass().getSimpleName(); } finally { busy = false; } });
    }
    @FunctionalInterface private interface Checked { void run() throws Exception; }
    private static String nonce() { return UUID.randomUUID().toString().replace("-", ""); }
    private static void screenshot(Minecraft client, String name) {
        Screenshot.grab(ROOT.toFile(), name, client.getMainRenderTarget(), ignored -> {});
    }
}
