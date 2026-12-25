package xyz.w4ve.wavemotes.client;

import com.mojang.brigadier.Message;
import com.mojang.brigadier.context.StringRange;

/** Sugerencia cuyo texto real lleva ID, pero cuya fila muestra imagen y nombre. */
public final class ExternalEmoteSuggestion extends LabeledSuggestion {
	private final String name;
	private final String file;

	public ExternalEmoteSuggestion(StringRange range, String insertion, String name,
			String file, Message tooltip) {
		// Three spaces reserve the 12 px where the mixin paints the thumbnail.
		super(range, insertion, "   :" + name + ":", tooltip);
		this.name = name;
		this.file = file;
	}

	public String name() {
		return name;
	}

	public String file() {
		return file;
	}
}
