package xyz.w4ve.wavemotes.server;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import xyz.w4ve.wavemotes.WaveMotes;

/**
 * The server telling a client where its WaveChat is, in one packet.
 *
 * <p>DNS already does this, and it does it without asking anything of the
 * server: a TXT record at {@code _wavechat.<host>} is enough, which is why it
 * is the first thing the client tries. But DNS is not always somebody's to
 * change. Plenty of servers run on an address they were given, on a name owned
 * by a host, or on a bare IP.
 *
 * <p>So this is the second answer: install the same jar on the server, put one
 * line in its config, and every client that has WaveChat hears it on the way
 * in. Nothing else changes. A client without the mod never sees this packet,
 * a server without the mod never sends one, and neither notices the other.
 *
 * <p>⚠️ It is only ever an <b>address</b>, never a command, a token or
 * anything the client acts on directly. What the client does with it is ask
 * it what it is, exactly as it would ask an address found any other way, and
 * that answer has to look like a WaveChat before it is believed.
 */
public record HubAnnouncement(String url) implements CustomPacketPayload {

	public static final ResourceLocation ID =
			ResourceLocation.fromNamespaceAndPath(WaveMotes.MOD_ID, "hub");

	public static final CustomPacketPayload.Type<HubAnnouncement> TYPE =
			new CustomPacketPayload.Type<>(ID);

	/**
	 * A cap on the address, because a length is the one thing a receiver can
	 * check before it has read anything.
	 */
	public static final int MAX = 512;

	public static final StreamCodec<RegistryFriendlyByteBuf, HubAnnouncement> CODEC =
			StreamCodec.composite(
					ByteBufCodecs.stringUtf8(MAX), HubAnnouncement::url,
					HubAnnouncement::new);

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}

	/**
	 * Registered on both sides, once.
	 *
	 * <p>Both, even though only the server ever sends it: a payload type the
	 * client does not know about is a packet the client disconnects over.
	 */
	public static void register() {
		PayloadTypeRegistry.playS2C().register(TYPE, CODEC);
	}
}
