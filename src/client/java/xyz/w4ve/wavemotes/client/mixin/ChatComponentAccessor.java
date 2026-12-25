package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.GuiMessage;
import net.minecraft.client.gui.components.ChatComponent;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

/**
 * Access to what chat keeps to itself: the already split lines and the
 * conversion from screen coordinates to chat coordinates. Used by the click on
 * an image to know which line the cursor landed on.
 */
@Mixin(ChatComponent.class)
public interface ChatComponentAccessor {
	@Invoker("refreshTrimmedMessages")
	void wavemotes$refreshTrimmedMessages();
	@Accessor("allMessages")
	List<GuiMessage> wavemotes$allMessages();

	@Accessor("trimmedMessages")
	List<GuiMessage.Line> wavemotes$trimmedMessages();

	@Accessor("chatScrollbarPos")
	int wavemotes$scrollbarPos();

	@Accessor("chatScrollbarPos")
	void wavemotes$setScrollbarPos(int position);

	@Accessor("newMessageSinceScroll")
	void wavemotes$setNewMessageSinceScroll(boolean value);

	@Invoker("screenToChatX")
	double wavemotes$screenToChatX(double x);

	@Invoker("screenToChatY")
	double wavemotes$screenToChatY(double y);

	@Invoker("getMessageLineIndexAt")
	int wavemotes$getMessageLineIndexAt(double chatX, double chatY);

	@Invoker("getLineHeight")
	int wavemotes$getLineHeight();
}
