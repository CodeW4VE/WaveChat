package xyz.w4ve.wavemotes.client.upload;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.client.WaveChatScreen;
import xyz.w4ve.wavemotes.client.upload.UploadService.DiscordChannel;

import java.nio.file.Path;
import java.util.List;

/** Picks an allowed MineWave channel before opening the composer. */
public class DiscordChannelPickerScreen extends Screen implements WaveChatScreen {
	private static final List<String> CATEGORIES = List.of("General Channels", "Members Cave");
	private static final int BUTTON_W = 230;
	private static final int BUTTON_H = 20;
	private static final int GAP = 4;

	private final Screen parent;
	private final byte[] data;
	private final String filename;
	private final Path sourcePath;

	private List<DiscordChannel> channels = List.of();
	private boolean requested;
	private boolean loading = true;
	private boolean failed;
	private int page;
	private int rowsPerPage = 1;

	public DiscordChannelPickerScreen(Screen parent, byte[] data, String filename, Path sourcePath) {
		super(Component.translatable("screen.wavechat.discord_channels"));
		this.parent = parent;
		this.data = data;
		this.filename = filename;
		this.sourcePath = sourcePath;
	}

	@Override
	protected void init() {
		addRenderableWidget(Button.builder(Component.literal("‹"), button -> onClose())
				.bounds(10, 10, 24, 20).build());

		rowsPerPage = Math.max(1, (height - 112) / (BUTTON_H + GAP));
		int pages = pageCount();
		page = Math.max(0, Math.min(page, pages - 1));
		int totalW = Math.min(width - 28, BUTTON_W * 2 + GAP);
		int columnW = (totalW - GAP) / 2;
		int left = (width - totalW) / 2;
		for (int column = 0; column < CATEGORIES.size(); column++) {
			List<DiscordChannel> group = channelsIn(CATEGORIES.get(column));
			int from = page * rowsPerPage;
			int to = Math.min(group.size(), from + rowsPerPage);
			for (int index = from; index < to; index++) {
				DiscordChannel channel = group.get(index);
				int x = left + column * (columnW + GAP);
				int y = 64 + (index - from) * (BUTTON_H + GAP);
				String label = font.plainSubstrByWidth("#" + channel.name(), columnW - 12);
				addRenderableWidget(Button.builder(Component.literal(label),
						button -> choose(channel)).bounds(x, y, columnW, BUTTON_H).build());
			}
		}

		if (pages > 1) {
			int y = height - 30;
			addRenderableWidget(Button.builder(Component.literal("‹"), button -> {
				page = Math.max(0, page - 1);
				rebuildWidgets();
			}).bounds(width / 2 - 58, y, 24, 20).build()).active = page > 0;
			addRenderableWidget(Button.builder(Component.literal("›"), button -> {
				page = Math.min(pages - 1, page + 1);
				rebuildWidgets();
			}).bounds(width / 2 + 34, y, 24, 20).build()).active = page + 1 < pages;
		}

		if (!requested) {
			requested = true;
			loadChannels();
		}
	}

	private List<DiscordChannel> channelsIn(String category) {
		return channels.stream().filter(channel -> category.equals(channel.category())).toList();
	}

	private int pageCount() {
		int largest = CATEGORIES.stream().mapToInt(category -> channelsIn(category).size()).max().orElse(0);
		return Math.max(1, (largest + rowsPerPage - 1) / rowsPerPage);
	}

	private void loadChannels() {
		UploadService.discordChannels().whenComplete((result, error) -> {
			Minecraft client = Minecraft.getInstance();
			client.execute(() -> {
				if (client.screen != this) {
					return;
				}
				loading = false;
				failed = error != null;
				channels = error == null && result != null ? result : List.of();
				rebuildWidgets();
			});
		});
	}

	private void choose(DiscordChannel channel) {
		minecraft.setScreen(new ComposeScreen(parent, data, filename, sourcePath, channel));
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		super.render(graphics, mouseX, mouseY, delta);
		graphics.drawCenteredString(font, title, width / 2, 16, 0xFFFFFFFF);
		graphics.drawCenteredString(font, Component.translatable("wavechat.discord.choose_hint"),
				width / 2, 32, 0xFF9C9C9C);
		if (!loading && !failed && !channels.isEmpty()) {
			int totalW = Math.min(width - 28, BUTTON_W * 2 + GAP);
			int columnW = (totalW - GAP) / 2;
			int left = (width - totalW) / 2;
			for (int column = 0; column < CATEGORIES.size(); column++) {
				graphics.drawCenteredString(font, CATEGORIES.get(column),
						left + column * (columnW + GAP) + columnW / 2, 50, 0xFF65B8FF);
			}
		}
		if (loading) {
			graphics.drawCenteredString(font, Component.translatable("wavechat.discord.loading"),
					width / 2, height / 2, 0xFFB8B8B8);
		} else if (failed) {
			graphics.drawCenteredString(font, Component.translatable("wavechat.discord.failed"),
					width / 2, height / 2, 0xFFFF8080);
		} else if (channels.isEmpty()) {
			graphics.drawCenteredString(font, Component.translatable("wavechat.discord.none"),
					width / 2, height / 2, 0xFFB8B8B8);
		}
		int pages = pageCount();
		if (pages > 1) {
			graphics.drawCenteredString(font, (page + 1) + " / " + pages,
					width / 2, height - 24, 0xFFB8B8B8);
		}
	}

	@Override
	public void onClose() {
		minecraft.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	public static void open(Screen parent, byte[] data, String filename, Path sourcePath) {
		Minecraft client = Minecraft.getInstance();
		client.execute(() -> client.setScreen(
				new DiscordChannelPickerScreen(parent, data, filename, sourcePath)));
	}

	/** Opens from a reader thread and keeps whichever screen is visible. */
	public static void open(byte[] data, String filename, Path sourcePath) {
		Minecraft client = Minecraft.getInstance();
		client.execute(() -> client.setScreen(
				new DiscordChannelPickerScreen(client.screen, data, filename, sourcePath)));
	}
}
