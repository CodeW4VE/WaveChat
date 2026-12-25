package xyz.w4ve.wavemotes.server;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import xyz.w4ve.wavemotes.WaveMotes;

/** No client-supplied identity: the connected player is read from context. */
public record IdentityRequest() implements CustomPacketPayload {
    public static final Type<IdentityRequest> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(WaveMotes.MOD_ID, "identity_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, IdentityRequest> CODEC =
            StreamCodec.unit(new IdentityRequest());
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public static void register() { PayloadTypeRegistry.playC2S().register(TYPE, CODEC); }
}
