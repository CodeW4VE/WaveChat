package xyz.w4ve.wavemotes.client;

/**
 * Marks a screen as one of ours.
 *
 * <p>It exists so the label-shrinking mixin knows where it may act. Without a
 * mark it would have to guess by package or, worse, change every button in the
 * game: vanilla and other mods keep their own behaviour, and only these screens
 * promise that a label never gets cut off.
 */
public interface WaveChatScreen {
}
