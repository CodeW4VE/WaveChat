package xyz.w4ve.wavemotes.server;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import xyz.w4ve.wavemotes.WaveMotes;

/** Versioned public discovery: no issuer or service credential. */
public record IdentityAnnouncement(String json) implements CustomPacketPayload {
    public static final Type<IdentityAnnouncement> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(WaveMotes.MOD_ID, "identity_announcement"));
    public static final StreamCodec<RegistryFriendlyByteBuf, IdentityAnnouncement> CODEC =
            StreamCodec.composite(ByteBufCodecs.stringUtf8(2048), IdentityAnnouncement::json, IdentityAnnouncement::new);
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public static void register() { PayloadTypeRegistry.playS2C().register(TYPE, CODEC); }
}
