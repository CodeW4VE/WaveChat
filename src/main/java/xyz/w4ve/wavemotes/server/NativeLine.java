package xyz.w4ve.wavemotes.server;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import xyz.w4ve.wavemotes.WaveMotes;

/**
 * Which hub message an ordinary chat line of this server is.
 *
 * <p>A plain message travels through the game's own chat, so the server and
 * everything listening to it sees it. Right after showing it, the server
 * tells each player with the mod "the last line from this sender is its
 * #seq" ({@code id} empty), on the same connection and therefore in order;
 * once the hub has it, "#seq is message id". The client then draws that very
 * line as a hub message, with reactions and edits, without ever matching text.
 */
public record NativeLine(String json) implements CustomPacketPayload {
    public static final Type<NativeLine> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(WaveMotes.MOD_ID, "native_line"));
    public static final StreamCodec<RegistryFriendlyByteBuf, NativeLine> CODEC = StreamCodec.composite(
        ByteBufCodecs.stringUtf8(512), NativeLine::json, NativeLine::new);
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public static void register() { PayloadTypeRegistry.playS2C().register(TYPE, CODEC); }

    public static NativeLine of(java.util.UUID sender, long seq, String id) {
        var json = new com.google.gson.JsonObject();
        json.addProperty("sender", sender.toString());
        json.addProperty("seq", seq);
        json.addProperty("id", id == null ? "" : id);
        return new NativeLine(json.toString());
    }
}
