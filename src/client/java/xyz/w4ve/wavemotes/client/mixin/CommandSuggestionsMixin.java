package xyz.w4ve.wavemotes.client.mixin;

import com.mojang.brigadier.LiteralMessage;
import com.mojang.brigadier.context.StringRange;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;

import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import xyz.w4ve.wavemotes.client.CommandMessage;
import xyz.w4ve.wavemotes.client.EmoteCatalog;
import xyz.w4ve.wavemotes.client.WaveChatScope;
import xyz.w4ve.wavemotes.client.DiscordMentions;
import xyz.w4ve.wavemotes.client.ExternalEmoteSuggestion;
import xyz.w4ve.wavemotes.client.LabeledSuggestion;
import xyz.w4ve.wavemotes.client.media.ChatMedia;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Makes typing {@code :} (and then {@code :name}) pop up on its own, with no
 * Tab needed, the very same suggestion popup you get with {@code /}, but full
 * of emotes. Picking one inserts the glyph (which shows up rendered by the
 * font embedded in the mod).
 *
 * We intercept at HEAD and, when an emote token is detected, we build the
 * suggestions ourselves and cancel the vanilla updateCommandInfo, so that its
 * flag handling (keepSuggestions, etc.) does not cover our popup.
 * If there is no emote, vanilla is left to run normally.
 */
@Mixin(CommandSuggestions.class)
public abstract class CommandSuggestionsMixin {
	@Shadow @Final EditBox input;
	@Shadow private CompletableFuture<Suggestions> pendingSuggestions;
	@Shadow private CommandSuggestions.SuggestionsList suggestions;
	@Shadow boolean keepSuggestions;
	@Shadow public abstract void showSuggestions(boolean narrateFirstSuggestion);
	@Shadow public abstract void updateCommandInfo();

	/**
	 * An already closed shortcode is not a new query. If we let vanilla carry on,
	 * some servers hand back all of their {@code :emotes:} again when Tab is
	 * pressed (and sometimes the previous mod popup stays visible).
	 */
	@Inject(method = "updateCommandInfo", at = @At("HEAD"), cancellable = true)
	private void wavemotes$closeSuggestionsAfterCompletedEmote(CallbackInfo ci) {
		if (!WaveChatScope.active()) {
			return;
		}
		String text = this.input.getValue();
		int cursor = this.input.getCursorPosition();
		if (cursor < 3 || cursor > text.length() || text.startsWith("/")) {
			return;
		}
		if (!CommandMessage.endsWithShortcode(text.substring(0, cursor))) {
			return;
		}
		this.pendingSuggestions = Suggestions.empty();
		this.showSuggestions(false);
		ci.cancel();
	}

	@Inject(method = "updateCommandInfo", at = @At("HEAD"), cancellable = true)
	private void wavemotes$emoteSuggestions(CallbackInfo ci) {
		if (!WaveChatScope.active()) {
			return;
		}
		String text = this.input.getValue();
		int cursor = this.input.getCursorPosition();
		if (cursor < 1 || cursor > text.length() || text.startsWith("/")) {
			return;
		}
		Suggestions emotes = wavemotes$emotesAt(text, cursor, 0);
		if (emotes == null) {
			return; // que vanilla siga (puede ser otra cosa)
		}
		this.pendingSuggestions = CompletableFuture.completedFuture(emotes);
		this.showSuggestions(false);
		ci.cancel();
	}

	/**
	 * The same popup inside the free text of a command ({@code /msg Pyra :so}).
	 *
	 * <p>At RETURN and without cancelling, unlike plain chat: vanilla has to parse
	 * the command first, or the colours of the arguments and the usage hint would
	 * be left describing the previous keystroke. Only the suggestions are ours, and
	 * only when the cursor is past the player name (see {@link CommandMessage}).
	 */
	@Inject(method = "updateCommandInfo", at = @At("RETURN"))
	private void wavemotes$emoteSuggestionsInCommandText(CallbackInfo ci) {
		if (!WaveChatScope.active()) {
			return;
		}
		String text = this.input.getValue();
		int cursor = this.input.getCursorPosition();
		if (cursor < 1 || cursor > text.length() || !text.startsWith("/")) {
			return;
		}
		// Picking from a list already shown edits the box too; that list stays.
		if (this.keepSuggestions && this.suggestions != null) {
			return;
		}
		int start = CommandMessage.inChatLine(text);
		if (start < 0 || cursor < start) {
			return;
		}
		if (CommandMessage.endsWithShortcode(text.substring(start, cursor))) {
			this.pendingSuggestions = Suggestions.empty();
			this.suggestions = null;
			return;
		}
		Suggestions emotes = wavemotes$emotesAt(text, cursor, start);
		if (emotes == null) {
			return;
		}
		this.pendingSuggestions = CompletableFuture.completedFuture(emotes);
		this.showSuggestions(false);
	}

	/**
	 * Emotes for the {@code :word} that ends at the cursor, or null if there is no
	 * such token. The ':' cannot sit before {@code floor} (where a command's free
	 * text starts) and has to open a word, so "12:30" or "http://" do not fire it.
	 * An empty word (just ":") lists them all, same as "/".
	 */
	private static Suggestions wavemotes$emotesAt(String text, int cursor, int floor) {
		int colon = text.lastIndexOf(':', cursor - 1);
		if (colon < floor || (colon > 0 && text.charAt(colon - 1) != ' ')) {
			return null;
		}
		String word = text.substring(colon + 1, cursor);
		if (word.indexOf(' ') >= 0) {
			return null;
		}
		List<EmoteCatalog.Entry> matches = EmoteCatalog.matching(word);
		if (matches.isEmpty()) {
			return null;
		}
		StringRange range = StringRange.between(colon, cursor);
		List<Suggestion> list = new ArrayList<>(matches.size());
		for (EmoteCatalog.Entry m : matches) {
			String externalFile = m.savedExternalFile();
			LiteralMessage tooltip = new LiteralMessage(":" + m.name() + ":");
			list.add(externalFile != null
					? new ExternalEmoteSuggestion(range, m.insert(), m.name(), externalFile, tooltip)
					: new Suggestion(range, m.insert(), tooltip));
		}
		return new Suggestions(range, list);
	}

	/**
	 * The bar keeps the real token so it can be sent, but visually it turns into
	 * the same marked gap that received chat uses.
	 */
	@Inject(method = "formatChat", at = @At("RETURN"), cancellable = true)
	private void wavemotes$formatSavedExternal(String text, int offset,
			CallbackInfoReturnable<FormattedCharSequence> cir) {
		if (text.indexOf("[dmo:") < 0) {
			return;
		}
		Component expanded = ChatMedia.expandEmotes(Component.literal(text));
		if (!expanded.getString().equals(text)) {
			cir.setReturnValue(expanded.getVisualOrderText());
		}
	}

	/**
	 * Autocomplete for Discord members: {@code @pyra + Tab} leaves a readable
	 * name. The bot turns that name into the ID when publishing, which is where
	 * the real ping happens without littering Minecraft chat with {@code <@123>}.
	 */
	@Inject(method = "updateCommandInfo", at = @At("HEAD"), cancellable = true)
	private void wavemotes$discordMentionSuggestions(CallbackInfo ci) {
		if (!WaveChatScope.active()) {
			return;
		}
		String text = this.input.getValue();
		int cursor = this.input.getCursorPosition();
		if (cursor < 1 || cursor > text.length() || text.startsWith("/")) {
			return;
		}
		int at = text.lastIndexOf('@', cursor - 1);
		if (at < 0 || (at > 0 && !Character.isWhitespace(text.charAt(at - 1)))) {
			return;
		}
		String word = text.substring(at + 1, cursor);
		if (word.indexOf('\n') >= 0 || word.length() > 64) {
			return;
		}
		if (!DiscordMentions.loaded()) {
			// The first press of @ can arrive before the preload. When it finishes, the
			// popup is recomputed without demanding another keystroke from the user.
			DiscordMentions.refresh(this::updateCommandInfo);
			return;
		}
		List<DiscordMentions.Entry> matches = DiscordMentions.matching(word);
		if (matches.isEmpty()) {
			return;
		}

		StringRange range = StringRange.between(at, cursor);
		List<Suggestion> list = new ArrayList<>(matches.size());
		for (DiscordMentions.Entry match : matches) {
			list.add(new LabeledSuggestion(range, "@" + match.mention(), match.label(),
					new LiteralMessage(match.detail().isBlank() ? "Discord" : match.detail())));
		}
		this.pendingSuggestions = CompletableFuture.completedFuture(new Suggestions(range, list));
		this.showSuggestions(false);
		ci.cancel();
	}

	/**
	 * In ordinary prose some servers mix scoreboards and other entries in with the
	 * players. We keep the vanilla autocomplete of online players and strip only
	 * the noise that is not a real name.
	 */
	@Inject(method = "updateCommandInfo", at = @At("RETURN"))
	private void wavemotes$filterPlainChatSuggestions(CallbackInfo ci) {
		if (!WaveChatScope.active()) {
			return;
		}
		int cursor = this.input.getCursorPosition();
		String text = this.input.getValue();
		if (cursor < 0 || cursor > text.length() || text.startsWith("/")
				|| this.pendingSuggestions == null) {
			return;
		}
		String before = text.substring(0, cursor);
		int wordStart = before.length();
		while (wordStart > 0 && !Character.isWhitespace(before.charAt(wordStart - 1))) {
			wordStart--;
		}
		String word = before.substring(wordStart);
		if (word.startsWith("@") || word.startsWith(":")) {
			return;
		}
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.getConnection() == null) {
			return;
		}
		Set<String> onlinePlayers = new HashSet<>();
		minecraft.getConnection().getOnlinePlayers().forEach(player ->
				onlinePlayers.add(player.getProfile().getName().toLowerCase(Locale.ROOT)));
		this.pendingSuggestions = this.pendingSuggestions.thenApply(suggestions -> {
			List<Suggestion> filtered = suggestions.getList().stream()
					.filter(suggestion -> onlinePlayers.contains(
							suggestion.getText().toLowerCase(Locale.ROOT)))
					.toList();
			return new Suggestions(suggestions.getRange(), filtered);
		});
	}
}
