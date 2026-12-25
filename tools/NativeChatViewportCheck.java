import java.util.List;
import xyz.w4ve.wavemotes.client.chat.NativeChatViewport;

public final class NativeChatViewportCheck {
    private static NativeChatViewport.Item item(String id, int height) { return new NativeChatViewport.Item(id, height); }
    private static void require(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
    public static void main(String[] args) {
        var view = new NativeChatViewport();
        view.update(List.of(item("a", 30), item("b", 40), item("c", 50)), 60);
        require(view.offset() == 0 && view.visible().getFirst().item().id().equals("b"), "initial tail incorrect");
        view.scroll(40);
        require(view.visible().getFirst().item().id().equals("a") && view.visible().getFirst().top() == -20, "wrapped-row scroll incorrect");
        view.update(List.of(item("a", 30), item("b", 40), item("c", 50), item("d", 20)), 60);
        require(view.visible().getFirst().top() == -20 && view.offset() == 60, "incoming message moved older viewport");
        view.update(List.of(item("a", 50), item("b", 40), item("c", 50), item("d", 20)), 80);
        require(view.visible().getFirst().item().id().equals("a") && view.visible().getFirst().top() == -20, "resize lost anchor");
        require(view.jumpTo("c") && view.visible().stream().anyMatch(v -> v.item().id().equals("c")), "reply target not visible");
        require(!view.jumpTo("revoked"), "absent reply target invented");
        view.update(List.of(item("d", 20)), 80);
        require(view.offset() == 0 && view.visible().size() == 1, "revocation left old geometry");
        view.scroll(Double.NaN); view.scroll(1e20);
        require(view.offset() == 0, "scroll clamp failed");
        view.reset(); require(view.visible().isEmpty(), "connection reset kept rows");
        System.out.println("PASS wrapped geometry, partial rows, incoming-message anchor, resize, reply navigation, revocation, clamp and reset");
    }
}
