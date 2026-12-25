package xyz.w4ve.wavemotes.server;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import xyz.w4ve.wavemotes.WaveMotes;

/**
 * A client asking the server to vouch for it, right before it uploads.
 *
 * <p>It carries nothing. It cannot: everything the answer needs -- who is
 * asking -- the server reads off the connection the packet arrived on, and
 * that is the entire point. A field saying who you are would be a field
 * somebody can fill in with somebody else's name.
 *
 * <p>Asked for at the moment of use rather than handed out at login, because a
 * note that is minted when it is needed can expire in two minutes. One handed
 * out at login would have to last as long as a play session.
 */
public record TokenRequest() implements CustomPacketPayload {

	public static final ResourceLocation ID =
			ResourceLocation.fromNamespaceAndPath(WaveMotes.MOD_ID, "token_request");

	public static final CustomPacketPayload.Type<TokenRequest> TYPE =
			new CustomPacketPayload.Type<>(ID);

	public static final StreamCodec<RegistryFriendlyByteBuf, TokenRequest> CODEC =
			StreamCodec.unit(new TokenRequest());

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}

	public static void register() {
		PayloadTypeRegistry.playC2S().register(TYPE, CODEC);
	}
}
