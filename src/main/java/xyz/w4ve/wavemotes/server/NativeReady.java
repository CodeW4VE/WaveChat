package xyz.w4ve.wavemotes.server;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import xyz.w4ve.wavemotes.WaveMotes;

/** Rendering capability heartbeat, never an identity proof or audience grant. */
public record NativeReady(String connection) implements CustomPacketPayload {
    public static final Type<NativeReady> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(WaveMotes.MOD_ID, "native_ready"));
    public static final StreamCodec<RegistryFriendlyByteBuf, NativeReady> CODEC = StreamCodec.composite(
        ByteBufCodecs.stringUtf8(32), NativeReady::connection, NativeReady::new);
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public static void register() {
        PayloadTypeRegistry.playC2S().register(TYPE, CODEC);
        PayloadTypeRegistry.playS2C().register(TYPE, CODEC);
    }
}
