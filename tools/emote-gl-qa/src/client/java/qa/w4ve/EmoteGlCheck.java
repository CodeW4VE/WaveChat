package qa.w4ve;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import xyz.w4ve.wavemotes.client.EmoteCatalog;
import xyz.w4ve.wavemotes.client.EmoteSync;
import xyz.w4ve.wavemotes.client.mixin.ChatComponentAccessor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.reflect.Method;

/** Synthetic communities only. No account, game server or production endpoint. */
public final class EmoteGlCheck implements ClientModInitializer {
    public static volatile boolean armed;
    public static volatile int reloads, pendingReloads;
    public static volatile double reloadMs;
    private static final Path ROOT = Path.of("/qa/client");
    private final boolean after = "after".equals(System.getenv("W4VE_EMOTE_QA_MODE"));
    private final String[] phases = {"a", "b", "a", "empty"};
    private final JsonArray results = new JsonArray();
    private int phase = -1, stable, animationShots;
    private boolean checkedText;
    private long begin, lastTick, maxGap, visible, startup = System.currentTimeMillis();
    private volatile boolean busy;
    private volatile String error;

    @Override public void onInitializeClient() {
        if (!ROOT.equals(Minecraft.getInstance().gameDirectory.toPath())) throw new IllegalStateException("QA directory only");
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }
    private void tick(Minecraft mc) {
        try {
            long now = System.nanoTime();
            if (lastTick != 0 && armed) maxGap = Math.max(maxGap, now - lastTick);
            lastTick = now;
            if (System.currentTimeMillis() - startup > 150000) throw new IllegalStateException("QA timeout");
            if (error != null) throw new IllegalStateException(error);
            if (phase == -1) {
                if (mc.getOverlay() != null || mc.screen == null || ++stable < 15) return;
                armed = true; phase = 0; next(mc); return;
            }
            if (phase >= phases.length || busy || pendingReloads != 0 || mc.getOverlay() != null) return;
            String name = phases[phase].equals("b") ? "qa_blue" : "qa_red";
            if (!phases[phase].equals("empty") && EmoteCatalog.builtinInsert(name) == null) return;
            if (visible == 0) visible = System.nanoTime();
            if (after && phase == 0 && !checkedText) {
                checkedText = true;
                String wire = (String)Class.forName("xyz.w4ve.wavemotes.client.CommunityEmoteCodec")
                        .getMethod("readable",String.class).invoke(null,"hello \uE800");
                if (!wire.equals("hello :qa_red:")) throw new IllegalStateException("wire not readable");
                mc.gui.getChat().addMessage(Component.literal("incoming :qa_red:").withStyle(net.minecraft.ChatFormatting.AQUA));
                String shown = ((ChatComponentAccessor)mc.gui.getChat()).wavemotes$allMessages().get(0).content().getString();
                if (!shown.contains("\uE800")) throw new IllegalStateException("readable incoming chat not expanded locally");
                if (mc.font.width("\uE000") != mc.font.width(new String(Character.toChars(0x10FFFF))))
                    throw new IllegalStateException("bundled MineWave glyph leaked into another community");
                if (mc.getResourcePackRepository().getSelectedIds().contains("wavechat_dynamic"))
                    throw new IllegalStateException("legacy dynamic pack still selected");
            }
            if (phase == 0 && animationShots < 6 && System.nanoTime() - visible > (animationShots + 1) * 250_000_000L) {
                Screenshot.grab(ROOT.toFile(), "animation-" + animationShots + ".png", mc.getMainRenderTarget(), ignored -> {});
                animationShots++;
            }
            if (System.nanoTime() - begin < 2_000_000_000L) return;
            if (++stable < 5) return;
            JsonObject row = new JsonObject();
            row.addProperty("phase", phase); row.addProperty("community", phases[phase]);
            row.addProperty("width", mc.font.width("\uE800"));
            row.addProperty("reloads_total", reloads); row.addProperty("reload_ms_total", reloadMs);
            row.addProperty("max_tick_gap_ms", maxGap / 1_000_000.0);
            row.addProperty("settled_ms", (System.nanoTime() - begin) / 1_000_000.0);
            row.addProperty("first_visible_ms", (visible - begin) / 1_000_000.0);
            row.addProperty("red_available", EmoteCatalog.builtinInsert("qa_red") != null);
            row.addProperty("blue_available", EmoteCatalog.builtinInsert("qa_blue") != null);
            results.add(row);
            if (after && phase < 3 && mc.font.width("\uE800") != (phase == 1 ? 29 : 15))
                throw new IllegalStateException("current community glyph metrics were not installed");
            Screenshot.grab(ROOT.toFile(), String.format("%02d-%s.png", phase, phases[phase]), mc.getMainRenderTarget(), ignored -> {});
            phase++;
            if (phase == phases.length) {
                if (after && (reloads != 0 || EmoteCatalog.builtinInsert("qa_red") != null
                        || EmoteCatalog.builtinInsert("qa_blue") != null)) throw new IllegalStateException("reload/empty-community isolation failed");
                finish(mc, true, "");
            } else next(mc);
        } catch (Throwable failed) { finish(mc, false, failed.toString()); }
    }
    private void next(Minecraft mc) throws Exception {
        stable = 0; maxGap = 0; visible = 0; begin = System.nanoTime();
        mc.setScreen(new Preview(phases[phase]));
        String address = "http://127.0.0.1:8147/" + phases[phase] + "/manifest.json";
        Method method = EmoteSync.class.getDeclaredMethod(after ? "request" : "refresh", String.class);
        method.setAccessible(true);
        if (after) method.invoke(null, address);
        else {
            busy = true;
            Thread worker = new Thread(() -> {
                try { method.invoke(null, address); }
                catch (Throwable failed) { error = failed.toString(); }
                finally { busy = false; }
            }); worker.setDaemon(true); worker.start();
        }
    }
    private void finish(Minecraft mc, boolean ok, String error) {
        if (phase == 99) return;
        phase = 99;
        try {
            JsonObject result = new JsonObject(); result.addProperty("ok", ok);
            result.addProperty("mode", after ? "after" : "before"); result.addProperty("error", error);
            result.add("phases", results);
            Files.writeString(ROOT.resolve("result.json"), result.toString());
        } catch (Exception ignored) { }
        mc.stop();
    }
    private static final class Preview extends Screen {
        Preview(String community) { super(Component.literal("Synthetic community " + community)); }
        @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
            g.fill(0, 0, width, height, 0xFF151820);
            g.drawString(font, title, 20, 20, 0xFFFFFFFF);
            g.drawString(font, "Normal text  \uE800  remains on one line", 20, 50, 0xFFFFFFFF);
            g.pose().pushPose();
            g.pose().scale(5, 5, 1);
            g.drawString(font, "\uE800", 10, 20, 0xFFFFFFFF);
            g.drawString(font, "\uE801", 50, 20, 0xFFFFFFFF);
            g.pose().popPose();
        }
    }
}
