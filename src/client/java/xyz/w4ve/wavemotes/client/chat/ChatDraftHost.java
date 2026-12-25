package xyz.w4ve.wavemotes.client.chat;
import xyz.w4ve.wavemotes.client.reply.ReplyBar;
/** Restore the draft and its exact reply target after a failed send. */
public interface ChatDraftHost { void wavechat$restoreReply(ReplyBar reply); }
