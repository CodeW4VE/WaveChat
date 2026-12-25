package xyz.w4ve.wavemotes.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Where you pick which servers WaveChat works on.
 *
 * <p>The MineWave ones are always listed and cannot be removed: without them
 * the mod does nothing where it is meant to, and getting back would mean
 * hand-editing the JSON. They are drawn greyed out, which is the honest way of
 * saying "this one is not yours to touch", instead of offering an X that does
 * nothing.
 */
public final class ServerScopeScreen extends Screen {
	private static final int ROW_H = 21;
	private static final int GREY = 0xFF909090;

	private final Screen parent;
	private final WaveMotesConfig cfg = WaveMotesConfig.get();
	private final List<String> rows = new ArrayList<>();
	private final Set<String> fixed = WaveChatScope.defaultServers();

	private EditBox newServer;
	private Button addButton;
	private Button addCurrentButton;
	private int listX;
	private int listY;
	private int listWidth;
	private int visibleRows;
	private int scroll;
	private Component feedback = Component.empty();

	public ServerScopeScreen(Screen parent) {
		super(Component.translatable("screen.wavechat.servers"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		listWidth = Math.min(280, this.width - 40);
		listX = (this.width - listWidth) / 2;
		listY = 60;
		visibleRows = Math.max(1, (this.height - listY - 84) / ROW_H);

		newServer = new EditBox(this.font, listX, this.height - 74, listWidth - 54, 20,
				Component.translatable("wavechat.servers.add_hint"));
		newServer.setMaxLength(120);
		newServer.setHint(Component.translatable("wavechat.servers.add_hint"));
		newServer.setResponder(v -> refreshAddButton());
		addRenderableWidget(newServer);

		addButton = Button.builder(Component.translatable("wavechat.servers.add"), b -> addTyped())
				.bounds(listX + listWidth - 50, this.height - 74, 50, 20).build();
		addRenderableWidget(addButton);

		// What people actually want is the mod on the server they are on, not to type
		// a domain from memory.
		addCurrentButton = Button.builder(
						Component.translatable("wavechat.servers.add_current"), b -> addCurrent())
				.bounds(listX, this.height - 50, listWidth, 20).build();
		addRenderableWidget(addCurrentButton);

		addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
				.bounds(this.width / 2 - 60, this.height - 26, 120, 20).build());

		rebuild();
	}

	private void rebuild() {
		rows.clear();
		rows.addAll(fixed);
		for (String server : cfg.enabledServers) {
			String host = WaveChatScope.normalize(server);
			if (!fixed.contains(host) && !rows.contains(host)) {
				rows.add(host);
			}
		}
		scroll = Math.max(0, Math.min(scroll, Math.max(0, rows.size() - visibleRows)));
		refreshAddButton();
	}

	/** Grey = not allowed: no buttons that take the click and do nothing. */
	private void refreshAddButton() {
		String typed = newServer == null ? "" : WaveChatScope.normalize(newServer.getValue());
		addButton.active = isValidHost(typed) && !rows.contains(typed);
		String current = WaveChatScope.currentHost();
		addCurrentButton.active = current != null && !rows.contains(current);
	}

	/**
	 * A real host, not an IP with a port nor a sentence. A bare IP is accepted
	 * because plenty of home servers are exactly that.
	 */
	static boolean isValidHost(String host) {
		if (host == null || host.length() < 3 || host.length() > 120) {
			return false;
		}
		return host.matches("[a-z0-9]([a-z0-9.-]*[a-z0-9])?")
				&& host.indexOf('.') > 0
				&& !host.contains("..");
	}

	private void addTyped() {
		add(WaveChatScope.normalize(newServer.getValue()));
		newServer.setValue("");
	}

	private void addCurrent() {
		String host = WaveChatScope.currentHost();
		if (host != null) {
			add(host);
		}
	}

	private void add(String host) {
		if (!isValidHost(host) || rows.contains(host)) {
			return;
		}
		cfg.enabledServers.add(host);
		cfg.save();
		feedback = Component.translatable("wavechat.servers.added", host);
		rebuild();
	}

	private void remove(String host) {
		if (fixed.contains(host)) {
			return;
		}
		cfg.enabledServers.remove(host);
		cfg.save();
		feedback = Component.translatable("wavechat.servers.removed", host);
		rebuild();
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		if (button == 0) {
			for (int i = 0; i < visibleRows && i + scroll < rows.size(); i++) {
				String host = rows.get(i + scroll);
				int y = listY + i * ROW_H;
				int x = listX + listWidth - 18;
				if (!fixed.contains(host) && mouseX >= x && mouseX < x + 16
						&& mouseY >= y && mouseY < y + 16) {
					remove(host);
					return true;
				}
			}
		}
		return super.mouseClicked(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		int max = Math.max(0, rows.size() - visibleRows);
		scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(scrollY)));
		return true;
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		super.render(graphics, mouseX, mouseY, delta);
		graphics.drawCenteredString(this.font, this.title, this.width / 2, 16, 0xFFFFFFFF);

		String current = WaveChatScope.currentHost();
		Component where = current == null
				? Component.translatable("wavechat.servers.not_connected")
				: Component.translatable("wavechat.servers.current", current);
		graphics.drawCenteredString(this.font, where, this.width / 2, 32, 0xFFAAAAAA);

		for (int i = 0; i < visibleRows && i + scroll < rows.size(); i++) {
			String host = rows.get(i + scroll);
			boolean locked = fixed.contains(host);
			int y = listY + i * ROW_H;
			graphics.fill(listX, y, listX + listWidth, y + 18, 0x40000000);
			graphics.drawString(this.font,
					this.font.plainSubstrByWidth(host, listWidth - 26),
					listX + 5, y + 5, locked ? GREY : 0xFFE8E8E8, false);
			if (!locked) {
				int x = listX + listWidth - 18;
				boolean over = mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16;
				graphics.fill(x, y, x + 16, y + 16, over ? 0xFFB03030 : 0x40FFFFFF);
				graphics.drawCenteredString(this.font, "x", x + 8, y + 4, 0xFFFFFFFF);
			}
		}

		if (!feedback.getString().isEmpty()) {
			graphics.drawCenteredString(this.font, feedback, this.width / 2,
					this.height - 88, 0xFFFFAA00);
		}
	}

	@Override
	public void onClose() {
		cfg.save();
		this.minecraft.setScreen(parent);
	}

	/** For the harness: normalizes the same way the text box does. */
	static String normalizeForTest(String raw) {
		return WaveChatScope.normalize(raw.toLowerCase(Locale.ROOT));
	}
}
