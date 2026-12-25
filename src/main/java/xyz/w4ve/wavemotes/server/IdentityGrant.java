package xyz.w4ve.wavemotes.server;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import xyz.w4ve.wavemotes.WaveMotes;

/** A single-use w4ve1 proof, sent only on its player's connection. */
public record IdentityGrant(String proof) implements CustomPacketPayload {
    public static final Type<IdentityGrant> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(WaveMotes.MOD_ID, "identity_grant"));
    public static final StreamCodec<RegistryFriendlyByteBuf, IdentityGrant> CODEC =
            StreamCodec.composite(ByteBufCodecs.stringUtf8(2048), IdentityGrant::proof, IdentityGrant::new);
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public static void register() { PayloadTypeRegistry.playS2C().register(TYPE, CODEC); }
}
