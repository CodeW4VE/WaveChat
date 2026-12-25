package xyz.w4ve.wavemotes.server;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import xyz.w4ve.wavemotes.WaveMotes;

/**
 * The signed note coming back, or an empty string meaning "I do not sign".
 *
 * <p>An empty answer is an answer, and it matters that there is one. Without
 * it the client would have to guess between "this server does not sign" and
 * "this server has not got round to answering yet", and the difference decides
 * whether it should fall back to the Mojang dance or wait a moment longer.
 *
 * <p>The note is only ever sent to the player it was minted for, on their own
 * connection. It is never broadcast, never logged in full and never put in
 * chat.
 */
public record TokenGrant(String token) implements CustomPacketPayload {

	public static final ResourceLocation ID =
			ResourceLocation.fromNamespaceAndPath(WaveMotes.MOD_ID, "token_grant");

	public static final CustomPacketPayload.Type<TokenGrant> TYPE =
			new CustomPacketPayload.Type<>(ID);

	/**
	 * A cap, because a length is the one thing a receiver can check before it
	 * has read anything. A note is around 200 characters; this is room for the
	 * format to grow without being room to send a megabyte.
	 */
	public static final int MAX = 1024;

	public static final StreamCodec<RegistryFriendlyByteBuf, TokenGrant> CODEC =
			StreamCodec.composite(
					ByteBufCodecs.stringUtf8(MAX), TokenGrant::token,
					TokenGrant::new);

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}

	public static void register() {
		PayloadTypeRegistry.playS2C().register(TYPE, CODEC);
	}
}
