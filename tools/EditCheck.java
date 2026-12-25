import xyz.w4ve.wavemotes.client.reply.ChatEdit;
import xyz.w4ve.wavemotes.client.reply.ChatReply;
import xyz.w4ve.wavemotes.client.reply.NotificationSound;

import java.time.LocalDate;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

/** Contrato del aviso de edicion bot -> clientes WaveChat. */
public class EditCheck {
	/** No language is loaded here, so this is the key: what matters is that it is the one used. */
	private static final String EDITED = Component.translatable("wavechat.chat.edited").getString();

	public static void main(String[] args) throws Exception {
		// The bridge that writes the mark in English, and what each language shows.
		ChatEdit.Notice english = ChatEdit.noticeOf("<TVTvirus> [wce:abcdefabcdef] ✎ edited: new text");
		if (english == null || !english.replacement().equals("new text")
				|| !"abcdefabcdef".equals(english.fingerprint())) {
			throw new AssertionError("the English mark was not recognised: " + english);
		}
		java.nio.file.Path lang = java.nio.file.Path.of("src/main/resources/assets/wavechat/lang");
		if (java.nio.file.Files.isDirectory(lang)) {
			String en = java.nio.file.Files.readString(lang.resolve("en_us.json"));
			String es = java.nio.file.Files.readString(lang.resolve("es_es.json"));
			if (!en.contains("\"wavechat.chat.edited\": \" (edited)\"")
					|| !es.contains("\"wavechat.chat.edited\": \" (editado)\"")) {
				throw new AssertionError("wavechat.chat.edited is not ' (edited)' / ' (editado)'");
			}
		}
		String old = "mensaje viejo";
		String fingerprint = ChatEdit.fingerprint(old);
		ChatEdit.Notice edit = ChatEdit.noticeOf("[smp] <TVTvirus> [wce:"
				+ fingerprint + "] ✎ editó: texto nuevo");
		if (edit == null || !edit.author().equals("TVTvirus")
				|| !edit.replacement().equals("texto nuevo")
				|| !edit.fingerprint().equals(fingerprint)) {
			throw new AssertionError("no se reconocio el aviso: " + edit);
		}
		if (!ChatEdit.displayed(edit).getString().equals("<TVTvirus> texto nuevo" + EDITED)) {
			throw new AssertionError("reemplazo inesperado: " + ChatEdit.displayed(edit).getString());
		}
		Component styledPrevious = Component.literal("<")
				.append(Component.literal("TVTvirus").withStyle(ChatFormatting.RED))
				.append(Component.literal("> mensaje viejo"));
		Component styledEdit = ChatEdit.displayed(edit, styledPrevious);
		if (!styledEdit.getString().equals("<TVTvirus> texto nuevo" + EDITED)) {
			throw new AssertionError("reemplazo con estilo inesperado: " + styledEdit.getString());
		}
		boolean[] keptRed = {false};
		styledEdit.visit((style, text) -> {
			if (text.contains("TVTvirus") && style.getColor() != null
					&& style.getColor().getValue() == ChatFormatting.RED.getColor()) {
				keptRed[0] = true;
			}
			return java.util.Optional.empty();
		}, Style.EMPTY);
		if (!keptRed[0]) {
			throw new AssertionError("la edicion perdio el color del jugador");
		}
		Component replyPrevious = Component.literal("<TVTvirus> ")
				.append(Component.literal("↪ Hugo: cita").withStyle(ChatFormatting.GRAY))
				.append(Component.literal("\nmensaje viejo"));
		String replyEdited = ChatEdit.displayed(edit, replyPrevious).getString();
		if (!replyEdited.equals("<TVTvirus> ↪ Hugo: cita\ntexto nuevo" + EDITED)) {
			throw new AssertionError("la edicion perdio su reply: " + replyEdited);
		}
		if (ChatEdit.noticeOf("<TVTvirus> mensaje normal") != null) {
			throw new AssertionError("un mensaje normal parecio una edicion");
		}
		if (!ChatEdit.fingerprint("  mensaje   viejo ").equals(fingerprint)) {
			throw new AssertionError("el identificador no normaliza espacios");
		}
		String nested = "↪ AmISalt [smp]: «y nadie hace la»\nla respuesta de Hugo";
		String prefix = ChatReply.prefixFor("ItsHugo89", nested);
		if (!prefix.equals("↪ ItsHugo89: la respuesta de Hugo | ")) {
			throw new AssertionError("reply anidado ilegible: " + prefix);
		}
		String fromDiscord = "↪ AmISalt [smp]: «y nadie hace la» Hugo contesta esto";
		String discordPrefix = ChatReply.prefixFor("ItsHugo89", fromDiscord);
		if (!discordPrefix.equals("↪ ItsHugo89: Hugo contesta esto | ")) {
			throw new AssertionError("reply de Discord ilegible: " + discordPrefix);
		}
		if (!ChatReply.repliesTo("<Hugo> ↪ TVTvirus: hola | respuesta", "TVTvirus")) {
			throw new AssertionError("reply de Minecraft no activa el ping");
		}
		if (!ChatReply.repliesTo("[dc] <Hugo> ↪ TVTvirus: «hola» respuesta", "TVTvirus")) {
			throw new AssertionError("reply de Discord no activa el ping");
		}
		if (ChatReply.repliesTo("<Hugo> ↪ AmISalt: hola | respuesta", "TVTvirus")) {
			throw new AssertionError("sono una reply dirigida a otra persona");
		}
		if (!NotificationSound.isAprilFools(LocalDate.of(2027, 4, 1))
				|| NotificationSound.isAprilFools(LocalDate.of(2027, 4, 2))) {
			throw new AssertionError("fecha de April Fools incorrecta");
		}
		if (Math.abs(NotificationSound.pitchForSemitone(-12) - 0.5F) > 0.0001F
				|| Math.abs(NotificationSound.pitchForSemitone(0) - 1.0F) > 0.0001F
				|| Math.abs(NotificationSound.pitchForSemitone(12) - 2.0F) > 0.0001F) {
			throw new AssertionError("conversion de semitonos incorrecta");
		}
		System.out.println("OK: edit notices are strict and preserve author/replacement");
	}
}
