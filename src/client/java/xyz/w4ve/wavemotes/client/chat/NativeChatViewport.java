package xyz.w4ve.wavemotes.client.chat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Geometry only: no message bodies, credentials or cross-connection cache. */
public final class NativeChatViewport {
    public record Item(String id, int height) {}
    public record Visible(Item item, int top) {}
    private List<Item> items = List.of();
    private int height, total, offset;

    public void reset() { items = List.of(); total = offset = height = 0; }
    public int offset() { return offset; }
    public int maximum() { return Math.max(0, total - height); }
    private int contentTop() { return Math.max(0, total - height - offset); }
    public void update(List<Item> next, int viewportHeight) {
        String anchor = ""; int within = 0;
        boolean following = offset == 0;
        if (!following) {
            int at = 0, top = contentTop();
            for (var item : items) {
                if (at + item.height() > top) { anchor = item.id(); within = top - at; break; }
                at += item.height();
            }
        }
        int nextTotal = 0; var ids = new HashSet<String>();
        if (next.size() > 100) throw new IllegalArgumentException("viewport message limit");
        for (var item : next) {
            if (item.id() == null || item.id().isEmpty() || !ids.add(item.id()) || item.height() < 1 || item.height() > 200000)
                throw new IllegalArgumentException("invalid viewport item");
            nextTotal += item.height();
        }
        items = List.copyOf(next); height = Math.max(0, viewportHeight); total = nextTotal;
        if (following) offset = 0;
        else {
            int at = 0;
            for (var item : items) {
                if (item.id().equals(anchor)) {
                    offset = total - height - at - Math.min(within, item.height() - 1); break;
                }
                at += item.height();
            }
            offset = Math.max(0, Math.min(maximum(), offset));
        }
    }
    public void scroll(double pixels) {
        if (!Double.isFinite(pixels)) return;
        offset = (int)Math.max(0, Math.min(maximum(), offset + pixels));
    }
    public boolean jumpTo(String id) {
        int at = 0;
        for (var item : items) {
            if (item.id().equals(id)) { offset = Math.max(0, Math.min(maximum(), total - height - at)); return true; }
            at += item.height();
        }
        return false;
    }
    public List<Visible> visible() {
        var shown = new ArrayList<Visible>(); int at = -contentTop();
        for (var item : items) {
            if (at + item.height() > 0 && at < height) shown.add(new Visible(item, at));
            at += item.height();
        }
        return List.copyOf(shown);
    }
}
