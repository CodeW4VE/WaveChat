package qa.w4ve;

import com.google.gson.JsonObject;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ChatScreen;
import xyz.w4ve.wavemotes.client.WaveChatScope;
import xyz.w4ve.wavemotes.client.chat.*;
import xyz.w4ve.wavemotes.client.hub.*;
import xyz.w4ve.wavemotes.client.mixin.ChatComponentAccessor;
import xyz.w4ve.wavemotes.client.reply.ChatContextMenu;

/** Actual ChatScreen keyboard and mouse actions in the network-none GL container. */
public final class NormalChatCheck implements ClientModInitializer {
    private static final Path ROOT = Path.of("/qa/gl-client");
    private int stage, stable;
    private String id = "", reply = "";
    private Object firstPlayer;
    private long started;
    private boolean respawn;
    @Override public void onInitializeClient() {
        if (!"true".equals(System.getenv("W4VE_GL_QA")) || !ROOT.equals(Minecraft.getInstance().gameDirectory.toPath()))
            throw new IllegalStateException("refuses a non-QA game directory");
        started = System.currentTimeMillis(); ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }
    private void tick(Minecraft client) {
        if (stage == 99) return;
        try {
            if (System.currentTimeMillis() - started > 180000) throw new AssertionError("QA deadline");
            if (stage == 8 && client.player != null && client.player.isDeadOrDying() && !respawn) {
                respawn = true; client.player.respawn(); client.setScreen(null);
            }
            var c = NativeIdentity.connection();
            if (c == null || !c.viewReady() || !NativeIdentity.rendererReady()) return;
            if (stage == 0) {
                require(WaveChatScope.active(), "native chat disabled global scope");
                require(!MinecraftChatRenderer.active(), "legacy renderer replaced vanilla native history");
                for (String endpoint : List.of(Hubs.music(), Hubs.musicFiles(), Hubs.upload(), Hubs.media(), Hubs.emotes(), Hubs.updates()))
                    require(endpoint.startsWith("https://localhost:8792/"), "service routed outside this QA community");
                firstPlayer = client.player;
                client.gui.getChat().clearMessages(false);
                open(client, "QA_NORMAL_INITIAL"); enter(client); stage = 1; return;
            }
            if (stage == 1) {
                var found = c.messages("general").stream().filter(m -> m.body().equals("QA_NORMAL_INITIAL")).toList();
                if (found.size() != 1) return;
                id = found.getFirst().id();
                if (!visible(client,id)) return;
                if (stable == 0) open(client, "QA_COMPOSE_DRAFT");
                if (++stable < 5) return;
                var line = projected(id);
                require(line.getString().equals("<" + found.getFirst().name() + "> QA_NORMAL_INITIAL"), "ordinary line differs from vanilla format");
                screenshot(client,"01-normal-vanilla.png");
                menu(client,id,"wavechat.menu.edit"); input(client).setValue("QA_NORMAL_EDITED"); enter(client);
                stage = 2; stable = 0;
            } else if (stage == 2) {
                var message = c.message(id);
                if (message == null || message.revision() != 2 || !message.body().equals("QA_NORMAL_EDITED") || !visible(client,id)) return;
                if (!(client.screen instanceof ChatScreen) || !input(client).getValue().equals("QA_COMPOSE_DRAFT")) return;
                if (++stable < 5) return;
                screenshot(client,"02-normal-edited.png"); menu(client,id,"wavechat.native.react"); stage = 3; stable = 0;
            } else if (stage == 3) {
                var message = c.message(id);
                if (message == null || message.revision() != 3 || message.reactions().getOrDefault("♥",0) != 1) return;
                if (++stable < 5) return;
                screenshot(client,"03-normal-reaction.png");
                double[] hit = locate(client,id,"react");
                require(((ChatScreen)client.screen).mouseClicked(hit[0],hit[1],0), "reaction count click not handled");
                stage = 4; stable = 0;
            } else if (stage == 4) {
                var message = c.message(id);
                if (message == null || message.revision() != 4 || !message.reactions().isEmpty()) return;
                if (++stable < 5) return;
                menu(client,id,"wavechat.native.reply"); input(client).setValue("QA_NORMAL_REPLY"); enter(client); stage = 5; stable = 0;
            } else if (stage == 5) {
                var found = c.messages("general").stream().filter(m -> m.body().equals("QA_NORMAL_REPLY") && m.replyTo().equals(id)).toList();
                if (found.size() != 1) return;
                reply = found.getFirst().id(); if (!visible(client,reply)) return;
                if (stable == 0) open(client, "");
                if (++stable < 5) return;
                screenshot(client,"04-normal-reply.png");
                double[] hit = locate(client,reply,"jump");
                require(((ChatScreen)client.screen).mouseClicked(hit[0],hit[1],0), "reply jump click not handled");
                require(NativeChatProjection.jump(id), "reply target missing from vanilla viewport");
                menu(client,id,"wavechat.native.delete"); stage = 6; stable = 0;
            } else if (stage == 6) {
                var message = c.message(id);
                if (message == null || !message.deleted() || message.revision() != 5) return;
                if (projected(id).getString().contains("QA_NORMAL_EDITED")) throw new AssertionError("deleted body retained in GUI");
                if (++stable < 5) return;
                screenshot(client,"05-normal-deleted.png"); client.player.connection.sendCommand("kill"); stage = 8; stable = 0;
            } else if (stage == 8 && client.player != firstPlayer) {
                require(Hubs.music().startsWith("https://localhost:8792/"), "respawn lost community services");
                require(!visible(client,id), "respawn retained old native projection");
                if (++stable < 5) return;
                open(client, ""); screenshot(client,"06-normal-respawn.png");
                JsonObject result = new JsonObject(); result.addProperty("ok",true); result.addProperty("canonical_id",id);
                result.addProperty("canonical_revision",5); result.addProperty("normal_chat_keyboard_mouse", "passed");
                result.addProperty("vanilla_format_and_renderer", "passed"); result.addProperty("reply_edit_reaction_click_delete", "passed");
                result.addProperty("draft_after_edit", "passed"); result.addProperty("community_endpoints", "passed");
                result.addProperty("respawn_projection_reset", "passed"); result.addProperty("online_auth", "not tested; isolated offline account");
                Files.writeString(ROOT.resolve("gl-result.json"),result.toString()); stage=99; client.stop();
            }
        } catch (Throwable error) {
            var result = new JsonObject(); result.addProperty("ok",false); result.addProperty("stage",stage);
            result.addProperty("error_type",error.getClass().getSimpleName()); result.addProperty("reason",error instanceof AssertionError ? error.getMessage() : "QA operation failed");
            result.addProperty("at",java.util.Arrays.toString(java.util.Arrays.copyOf(error.getStackTrace(),Math.min(6,error.getStackTrace().length))));
            try { Files.writeString(ROOT.resolve("gl-result.json"),result.toString()); } catch(Exception ignored) {}
            stage=99; client.stop();
        }
    }
    private static void open(Minecraft client, String value) { client.setScreen(new ChatScreen(value)); }
    private static net.minecraft.client.gui.components.EditBox input(Minecraft client) { return ((NativeChatHost)client.screen).wavechat$nativeInput(); }
    private static void enter(Minecraft client) { require(((ChatScreen)client.screen).keyPressed(257,0,0),"Enter not handled"); }
    private static Object field(Object target, String name) throws Exception {
        var field=target.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(target);
    }
    private static net.minecraft.network.chat.Component projected(String id) throws Exception {
        var field=NativeChatProjection.class.getDeclaredField("lines"); field.setAccessible(true);
        Object line=((Map<?,?>)field.get(null)).get(id); if(line==null)throw new AssertionError("canonical line missing");
        var gui=line.getClass().getDeclaredMethod("gui");gui.setAccessible(true);
        return ((net.minecraft.client.GuiMessage)gui.invoke(line)).content();
    }
    private static boolean visible(Minecraft client,String id) throws Exception {
        try { projected(id); return true; } catch (AssertionError absent) { return false; }
    }
    private static double[] locate(Minecraft client,String id,String action) {
        var screen=(ChatScreen)client.screen;
        for(int y=screen.height-42;y>=20;y-=2)for(int x=4;x<Math.min(screen.width-4,client.gui.getChat().getWidth());x+=2){
            var hit=NativeChatProjection.hitAt(x,y);
            if(hit!=null&&hit.id().equals(id)&&hit.action().equals(action))return new double[]{x,y};
        }
        throw new AssertionError("native exact-ID hit not found: "+action);
    }
    @SuppressWarnings("unchecked") private static void menu(Minecraft client,String id,String label) throws Exception {
        if(!(client.screen instanceof ChatScreen))open(client,"");
        double[] at=locate(client,id,"message"); var screen=(ChatScreen)client.screen;
        require(screen.mouseClicked(at[0],at[1],1),"native context menu did not open");
        var actions=((NativeChatHost)screen).wavechat$nativeActions(); Object menu=field(actions,"menu");
        require(menu != null,"click was consumed before the native exact-ID context menu");
        var items=(List<ChatContextMenu.Item>)field(menu,"items");
        for(int i=0;i<items.size();i++)if(items.get(i).label().getString().equals(net.minecraft.network.chat.Component.translatable(label).getString())){
            require(screen.mouseClicked((Integer)field(menu,"x")+8,(Integer)field(menu,"y")+7+i*12,0),"menu click not handled");return;
        }
        throw new AssertionError("menu action absent: "+label);
    }
    private static void screenshot(Minecraft client,String filename)throws Exception{
        Path directory=ROOT.resolve("screenshots");Files.createDirectories(directory);
        try(var image=Screenshot.takeScreenshot(client.getMainRenderTarget())){image.writeToFile(directory.resolve(filename));}
    }
    private static void require(boolean ok,String why){if(!ok)throw new AssertionError(why);}
}
