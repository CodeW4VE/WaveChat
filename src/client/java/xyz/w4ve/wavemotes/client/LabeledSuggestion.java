package xyz.w4ve.wavemotes.client;

import com.mojang.brigadier.Message;
import com.mojang.brigadier.context.StringRange;
import com.mojang.brigadier.suggestion.Suggestion;

/** A suggestion that shows both identities but inserts only the readable alias. */
public class LabeledSuggestion extends Suggestion {
	private final String insertion;
	private final String label;

	public LabeledSuggestion(StringRange range, String insertion, String label, Message tooltip) {
		super(range, insertion, tooltip);
		this.insertion = insertion;
		this.label = label;
	}

	@Override
	public String getText() {
		return label;
	}

	public String insertion() {
		return insertion;
	}
}
