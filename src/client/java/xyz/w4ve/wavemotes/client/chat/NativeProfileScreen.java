package xyz.w4ve.wavemotes.client.chat;

import com.google.gson.JsonObject;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import xyz.w4ve.wavemotes.client.hub.NativeConnection;
import xyz.w4ve.wavemotes.client.hub.NativeIdentity;

/** Self-only community presentation. Verified account claims stay read-only. */
public final class NativeProfileScreen extends Screen {
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(4), task -> { var t = new Thread(task,"wavechat-profile"); t.setDaemon(true); return t; });
    private final Screen parent;
    private final NativeConnection connection = NativeIdentity.connection();
    private final String context = connection == null ? "" : connection.connectionContext();
    private JsonObject profile;
    private EditBox name;
    private MultiLineEditBox bio;
    private Button save, reload;
    private boolean busy, attempted;
    private String status = "";
    public NativeProfileScreen(Screen parent) { super(Component.translatable("wavechat.native.my_profile")); this.parent = parent; }
    @Override protected void init() {
        String oldName = name == null ? "" : name.getValue(), oldBio = bio == null ? "" : bio.getValue();
        int x = Math.max(12,(width-360)/2), size = Math.min(360,width-24);
        name = addRenderableWidget(new EditBox(font,x,76,size,20,Component.literal(net.minecraft.client.resources.language.I18n.get("wavechat.native.display_name"))));
        name.setMaxLength(96); name.setValue(oldName);
        bio = addRenderableWidget(new MultiLineEditBox(font,x,118,size,Math.max(30,height-210),Component.literal(net.minecraft.client.resources.language.I18n.get("wavechat.native.bio_hint")),Component.literal(net.minecraft.client.resources.language.I18n.get("wavechat.native.bio"))));
        bio.setCharacterLimit(500); bio.setValue(oldBio);
        save = addRenderableWidget(Button.builder(Component.literal(net.minecraft.client.resources.language.I18n.get("wavechat.native.save")), b -> submit(true)).bounds(x,height-70,100,20).build());
        reload = addRenderableWidget(Button.builder(Component.literal(net.minecraft.client.resources.language.I18n.get("wavechat.native.reload")), b -> submit(false)).bounds(x+104,height-70,100,20).build());
        addRenderableWidget(Button.builder(Component.literal(net.minecraft.client.resources.language.I18n.get("wavechat.native.back")), b -> onClose()).bounds(x+208,height-70,Math.max(70,size-208),20).build());
        if (!attempted) { attempted = true; submit(false); }
        tick();
    }
    private boolean current() { return connection != null && connection == NativeIdentity.connection()
        && connection.ready() && context.equals(connection.connectionContext()); }
    @Override public void tick() {
        if (!current()) {
            profile = null; name.setValue(""); bio.setValue(""); status = net.minecraft.client.resources.language.I18n.get("wavechat.native.offline");
        }
        boolean editable = current() && profile != null && !busy;
        name.setEditable(editable); name.active = bio.active = editable;
        save.active = editable; reload.active = current() && !busy;
    }
    private void submit(boolean write) {
        if (busy || !current() || (write && profile == null)) return;
        String display = name.getValue(), about = bio.getValue();
        int revision = profile == null ? 0 : profile.get("revision").getAsInt();
        busy = true; status = write ? net.minecraft.client.resources.language.I18n.get("wavechat.native.saving") : net.minecraft.client.resources.language.I18n.get("wavechat.native.loading"); tick();
        try {
            WORKER.execute(() -> {
                JsonObject result = null; String problem = net.minecraft.client.resources.language.I18n.get("wavechat.native.profile_failed");
                try { result = write ? connection.updateProfile(display,about,revision) : connection.ownProfile(); }
                catch (NativeConnection.Refused denied) { if (denied.status == 409) problem = net.minecraft.client.resources.language.I18n.get("wavechat.native.profile_changed"); }
                catch (Exception unavailable) { /* Never display raw credential-bearing exceptions. */ }
                JsonObject accepted = result; String notice = problem;
                Minecraft.getInstance().execute(() -> {
                    if (Minecraft.getInstance().screen != this) return;
                    busy = false;
                    if (!current()) { tick(); return; }
                    if (accepted != null) {
                        profile = accepted; name.setValue(profile.get("display_name").getAsString()); bio.setValue(profile.get("bio").getAsString());
                        status = write ? net.minecraft.client.resources.language.I18n.get("wavechat.native.profile_saved") : "";
                    } else status = notice;
                    tick();
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException full) { busy = false; status = net.minecraft.client.resources.language.I18n.get("wavechat.native.wait"); tick(); }
    }
    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == 256) { onClose(); return true; }
        return !busy && profile != null && current() && super.keyPressed(key, scan, modifiers);
    }
    @Override public boolean charTyped(char character, int modifiers) {
        return !busy && profile != null && current() && super.charTyped(character, modifiers);
    }
    @Override public void render(GuiGraphics graphics,int mouseX,int mouseY,float delta) {
        super.render(graphics,mouseX,mouseY,delta);
        int x = Math.max(12,(width-360)/2);
        graphics.drawCenteredString(font,title,width/2,12,0xFFFFFFFF);
        String account = profile == null ? "" : "Minecraft: " + profile.get("account_name").getAsString();
        graphics.drawString(font,account,x,34,0xFFDDDDDD);
        graphics.drawString(font,net.minecraft.client.resources.language.I18n.get("wavechat.native.display_name"),x,62,0xFFFFFFFF);
        graphics.drawString(font,net.minecraft.client.resources.language.I18n.get("wavechat.native.bio"),x,104,0xFFFFFFFF);
        graphics.drawString(font,font.plainSubstrByWidth(status,width-24),12,height-88,0xFFFFFFFF);
        graphics.drawCenteredString(font,net.minecraft.client.resources.language.I18n.get("wavechat.native.profile_private"),width/2,height-38,0xFFBBBBBB);
    }
    @Override public void onClose() { Minecraft.getInstance().setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
