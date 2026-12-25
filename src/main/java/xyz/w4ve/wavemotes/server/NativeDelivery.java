package xyz.w4ve.wavemotes.server;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import xyz.w4ve.wavemotes.WaveMotes;

/** Canonical system message for an explicitly ready native renderer. */
public record NativeDelivery(String json) implements CustomPacketPayload {
    public static final Type<NativeDelivery> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(WaveMotes.MOD_ID, "native_delivery"));
    public static final StreamCodec<RegistryFriendlyByteBuf, NativeDelivery> CODEC = StreamCodec.composite(
        ByteBufCodecs.stringUtf8(65536), NativeDelivery::json, NativeDelivery::new);
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public static void register() { PayloadTypeRegistry.playS2C().register(TYPE, CODEC); }
}
