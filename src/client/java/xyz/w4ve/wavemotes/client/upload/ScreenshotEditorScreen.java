package xyz.w4ve.wavemotes.client.upload;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveChatScreen;
import xyz.w4ve.wavemotes.client.media.DecodedMedia;
import xyz.w4ve.wavemotes.client.media.MediaDecoder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** Editor local de capturas: pincel, recorte, deshacer, rehacer, guardar y mandar. */
public class ScreenshotEditorScreen extends Screen implements WaveChatScreen {
	private static final AtomicInteger IDS = new AtomicInteger();
	private static final SystemToast.SystemToastId SAVED_TOAST =
			new SystemToast.SystemToastId(5_000L);
	private static final int HEADER_H = 30;
	private static final int FOOTER_H = 32;
	private static final int MAX_HISTORY = 20;
	/** Interface colours in ARGB. When painting they are converted to ABGR for NativeImage. */
	private static final int[] COLORS = {
			0xFFE31B23,
			0xFFFF8A00,
			0xFFFFD21F,
			0xFF35C759,
			0xFF32ADE6,
			0xFF207BFF,
			0xFFAF52DE,
			0xFFFFFFFF,
			0xFF111111
	};

	private final Screen parent;
	private final Path path;
	private volatile DecodedMedia decoded;
	private volatile boolean failed;
	private volatile boolean closed;
	private volatile boolean saving;

	private NativeImage image;
	private DynamicTexture texture;
	private ResourceLocation textureId;
	private int viewX;
	private int viewY;
	private int viewW;
	private int viewH;
	private float viewScale=1.0F;
    private double zoom=1,zoomTarget=1,panX,panY,panTargetX,panTargetY;
    private long animationTime;
    private boolean panning;

	private int colorIndex;
	private int brushSize = 1;
	private Tool tool = Tool.CROP;
	private boolean paletteOpen;
	private boolean drawing;
	private int lastImageX;
	private int lastImageY;
	private Map<Integer,Integer> strokeBefore;
    private int dirtyX0=Integer.MAX_VALUE,dirtyY0=Integer.MAX_VALUE,dirtyX1=-1,dirtyY1=-1;
    private void uploadDirty(){
        if(dirtyX1<dirtyX0)return;
        texture.bind();
        image.upload(0,dirtyX0,dirtyY0,dirtyX0,dirtyY0,dirtyX1-dirtyX0+1,dirtyY1-dirtyY0+1,viewScale<1,false,false,false);
        dirtyX0=dirtyY0=Integer.MAX_VALUE;dirtyX1=dirtyY1=-1;
    }
	private final Deque<EditAction> undo = new ArrayDeque<>();
	private final Deque<EditAction> redo = new ArrayDeque<>();

	private CropDrag cropDrag = CropDrag.NONE;
	private int cropStartX;
	private int cropStartY;
	private int cropEndX;
	private int cropEndY;
	private int cropBeforeX0;
	private int cropBeforeY0;
	private int cropBeforeX1;
	private int cropBeforeY1;
	private int cropAnchorX;
	private int cropAnchorY;

	public ScreenshotEditorScreen(Screen parent, Path path) {
		super(Component.translatable("screen.wavechat.shot_editor"));
		this.parent = parent;
		this.path = path;
		load();
	}

	private void load() {
		Thread thread = new Thread(() -> {
			try {
				DecodedMedia result = MediaDecoder.decode(Files.readAllBytes(path), 8192, 1, 64.0);
				synchronized(this){if(closed)result.close();else decoded=result;}
			} catch (Throwable e) {
				failed = true;
				WaveMotes.LOGGER.warn("[WaveChat] the editor could not open {}: {}", path, e.toString());
			}
		}, "WaveChat-Shot-Editor");
		thread.setDaemon(true);
		thread.start();
	}

	@Override
	public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		graphics.fill(0, 0, width, height, 0xFF101010);
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		super.render(graphics, mouseX, mouseY, delta);
		uploadIfReady();

		graphics.fill(0, 0, width, HEADER_H, 0xFF242424);
		graphics.fill(0, height - FOOTER_H, width, height, 0xFF181818);
		drawButton(graphics, 8, 7, 54, 16, Component.translatable("gui.back"),
				inside(mouseX, mouseY, 8, 7, 54, 16), true);
		String filename=path.getFileName().toString();
        if(font.width(filename)>width-145)filename=font.plainSubstrByWidth(filename,Math.max(20,width-154))+"…";
        graphics.drawCenteredString(font,filename,width/2,10,0xFFE8E8E8);
		drawButton(graphics, width - 64, 7, 56, 16,
				Component.translatable("wavechat.editor.share"),
				inside(mouseX, mouseY, width - 64, 7, 56, 16), image!=null&&!saving);

		if (failed) {
			graphics.drawCenteredString(font, Component.translatable("wavechat.compose.failed"),
					width / 2, height / 2, 0xFFFF8080);
			return;
		}
		if (image == null || textureId == null) {
			graphics.drawCenteredString(font, Component.translatable("wavechat.compose.loading"),
					width / 2, height / 2, 0xFFAAAAAA);
			return;
		}

        long now=System.nanoTime();double dt=animationTime==0?1:Math.min(.1,(now-animationTime)/1e9);animationTime=now;
        double ease=1-Math.exp(-18*dt);zoom+=(zoomTarget-zoom)*ease;panX+=(panTargetX-panX)*ease;panY+=(panTargetY-panY)*ease;
		layoutImage();
        texture.setFilter(viewScale<1,false);
        graphics.enableScissor(14,HEADER_H+8,width-14,height-FOOTER_H-8);
		graphics.fill(viewX - 1, viewY - 1, viewX + viewW + 1, viewY + viewH + 1, 0xFFAAAAAA);
		// Source region (the WHOLE image) and destination (the slot) given separately.
		// The short blit overload makes them equal, so it was sampling viewW x viewH
		// pixels from (0,0): with any real screenshot, viewScale < 1 and all you saw
		// was the corner crop at 1:1. Reported by kades on 2026-08-13.
		graphics.blit(textureId, viewX, viewY, viewW, viewH, 0.0F, 0.0F,
				image.getWidth(), image.getHeight(), image.getWidth(), image.getHeight());
		renderCrop(graphics);
        graphics.disableScissor();
		renderToolbar(graphics, mouseX, mouseY);
	}

	private void uploadIfReady() {
		DecodedMedia pending = decoded;
		if (pending == null || image != null) {
			return;
		}
		decoded = null;
		image = pending.atlas();
		cropStartX = 0;
		cropStartY = 0;
		cropEndX = image.getWidth() - 1;
		cropEndY = image.getHeight() - 1;
		texture = new DynamicTexture(image);
		textureId = ResourceLocation.fromNamespaceAndPath(
				WaveMotes.MOD_ID, "shot-editor/" + IDS.incrementAndGet());
		Minecraft.getInstance().getTextureManager().register(textureId, texture);
	}

	@Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical){
        if(image==null||y<=HEADER_H||y>=height-FOOTER_H)return super.mouseScrolled(x,y,horizontal,vertical);
        double ix=(x-viewX)/viewScale,iy=(y-viewY)/viewScale;
        zoomTarget=Math.max(1,Math.min(16,zoomTarget*Math.pow(1.15,vertical)));
        double fit=Math.min(1,Math.min((width-32)/(double)image.getWidth(),(height-HEADER_H-FOOTER_H-16)/(double)image.getHeight()));
        double scale=fit*zoomTarget,w=image.getWidth()*scale,h=image.getHeight()*scale;
        panTargetX=x-(width-w)/2-ix*scale;
        panTargetY=y-(HEADER_H+8+(height-HEADER_H-FOOTER_H-16-h)/2)-iy*scale;
        panTargetX=Math.max(-Math.max(0,(w-width+32)/2),Math.min(Math.max(0,(w-width+32)/2),panTargetX));
        panTargetY=Math.max(-Math.max(0,(h-height+HEADER_H+FOOTER_H+16)/2),Math.min(Math.max(0,(h-height+HEADER_H+FOOTER_H+16)/2),panTargetY));
        return true;
    }
    private void layoutImage() {
		int availableW = Math.max(1, width - 32);
		int availableH = Math.max(1, height - HEADER_H - FOOTER_H - 16);
		float fit=Math.min(1F,Math.min(availableW/(float)image.getWidth(),availableH/(float)image.getHeight()));
        viewScale=(float)(fit*zoom);
		viewW = Math.max(1, Math.round(image.getWidth() * viewScale));
		viewH = Math.max(1, Math.round(image.getHeight() * viewScale));
		double maxX=Math.max(0,(viewW-availableW)/2.0),maxY=Math.max(0,(viewH-availableH)/2.0);
        panX=Math.max(-maxX,Math.min(maxX,panX));panY=Math.max(-maxY,Math.min(maxY,panY));
        viewX=(width-viewW)/2+(int)Math.round(panX);
        viewY=HEADER_H+8+(availableH-viewH)/2+(int)Math.round(panY);
	}

	private void renderToolbar(GuiGraphics graphics, int mouseX, int mouseY) {
		int y=height-24;
        String dimensions=(cropEndX-cropStartX+1)+" × "+(cropEndY-cropStartY+1)+" px · "+Math.round(viewScale*100)+"%";
        graphics.drawString(font,dimensions,width-font.width(dimensions)-12,HEADER_H+3,0xFFAAAAAA,false);
		int x = 10;
		drawToolButton(graphics, x, y, 24, 18, Component.literal("✎"),
				inside(mouseX, mouseY, x, y, 24, 18), tool == Tool.DRAW);
		if (inside(mouseX, mouseY, x, y, 24, 18)) {
			setTooltipForNextRenderPass(Component.translatable("wavechat.editor.brush"));
		}
		x += 28;
		drawToolButton(graphics, x, y, 24, 18, Component.literal("⌗"),
				inside(mouseX, mouseY, x, y, 24, 18), tool == Tool.CROP);
		if (inside(mouseX, mouseY, x, y, 24, 18)) {
			setTooltipForNextRenderPass(Component.translatable("wavechat.editor.crop"));
		}
		x += 30;
		graphics.fill(x, y, x + 18, y + 18, 0xFF080808);
		graphics.fill(x + 3, y + 3, x + 15, y + 15, COLORS[colorIndex]);
		if (inside(mouseX, mouseY, x, y, 18, 18)) {
			setTooltipForNextRenderPass(Component.translatable("wavechat.editor.color"));
		}
		if (paletteOpen) {
			renderPalette(graphics, mouseX, mouseY, x, y - 22);
		}
		x += 26;
		renderBrushSizes(graphics, mouseX, mouseY, x, y);
		x += 76;
		drawButton(graphics, x, y, 28, 18, Component.literal("↶"),
				inside(mouseX, mouseY, x, y, 28, 18), !undo.isEmpty());
		x += 32;
		drawButton(graphics, x, y, 28, 18, Component.literal("↷"),
				inside(mouseX, mouseY, x, y, 28, 18), !redo.isEmpty());

		drawButton(graphics, width - 68, y, 58, 18,
				Component.translatable("wavechat.editor.save"),
				inside(mouseX, mouseY, width - 68, y, 58, 18), image != null && !saving);
	}

	private void drawToolButton(GuiGraphics graphics, int x, int y, int w, int h,
			Component label, boolean hovered, boolean selected) {
		int fill = selected ? 0xFF426A94 : hovered ? 0xFF686868 : 0xFF3B3B3B;
		graphics.fill(x, y, x + w, y + h, selected ? 0xFF9BCBFF : 0xFF080808);
		graphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
		graphics.drawCenteredString(font, label, x + w / 2, y + (h - 8) / 2, 0xFFFFFFFF);
	}

	private void renderBrushSizes(GuiGraphics graphics, int mouseX, int mouseY, int x, int y) {
		graphics.fill(x, y, x + 70, y + 18, 0xFF080808);
		graphics.fill(x + 1, y + 1, x + 69, y + 17, 0xFF2E2E2E);
		for (int i = 0; i < 5; i++) {
			int bx = x + 7 + i * 12;
			int barH = 6 + i * 2;
			int color = brushSize == i + 1 ? 0xFFFFFFFF : 0xFF595959;
			graphics.fill(bx, y + 9 - barH / 2, bx + 6, y + 9 + (barH + 1) / 2, color);
		}
		if (inside(mouseX, mouseY, x, y, 70, 18)) {
			setTooltipForNextRenderPass(Component.translatable(
					"wavechat.editor.brush_size", brushSize));
		}
	}

	private void renderPalette(GuiGraphics graphics, int mouseX, int mouseY, int x, int y) {
		int width = COLORS.length * 16 + 4;
		graphics.fill(x, y, x + width, y + 20, 0xFF080808);
		for (int i = 0; i < COLORS.length; i++) {
			int sx = x + 3 + i * 16;
			boolean selected = i == colorIndex;
			graphics.fill(sx - 1, y + 2, sx + 13, y + 18,
					selected ? 0xFFFFFFFF : 0xFF444444);
			graphics.fill(sx, y + 3, sx + 12, y + 17, COLORS[i]);
		}
	}

	private void drawButton(GuiGraphics graphics, int x, int y, int w, int h,
			Component label, boolean hovered, boolean enabled) {
		int fill = !enabled ? 0xFF202020 : hovered ? 0xFF686868 : 0xFF3B3B3B;
		graphics.fill(x, y, x + w, y + h, 0xFF080808);
		graphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
		int color = enabled ? 0xFFFFFFFF : 0xFF777777;
		graphics.drawCenteredString(font, font.plainSubstrByWidth(label.getString(), w - 4),
				x + w / 2, y + (h - 8) / 2, color);
	}

	private void renderCrop(GuiGraphics graphics) {
		int x0 = cropScreenX0();
		int y0 = cropScreenY0();
		int x1 = cropScreenX1();
		int y1 = cropScreenY1();
		graphics.fill(viewX, viewY, viewX + viewW, y0, 0x88000000);
		graphics.fill(viewX, y1, viewX + viewW, viewY + viewH, 0x88000000);
		graphics.fill(viewX, y0, x0, y1, 0x88000000);
		graphics.fill(x1, y0, viewX + viewW, y1, 0x88000000);
		graphics.fill(x0, y0, x1, y0 + 1, 0x88FFFFFF);
		graphics.fill(x0, y1 - 1, x1, y1, 0x88FFFFFF);
		graphics.fill(x0, y0, x0 + 1, y1, 0x88FFFFFF);
		graphics.fill(x1 - 1, y0, x1, y1, 0x88FFFFFF);
		// L-shaped handles, always visible as in the reference.
		int handle = 8;
		int thick = 2;
		graphics.fill(x0, y0, x0 + handle, y0 + thick, 0xFFFFFFFF);
		graphics.fill(x0, y0, x0 + thick, y0 + handle, 0xFFFFFFFF);
		graphics.fill(x1 - handle, y0, x1, y0 + thick, 0xFFFFFFFF);
		graphics.fill(x1 - thick, y0, x1, y0 + handle, 0xFFFFFFFF);
		graphics.fill(x0, y1 - thick, x0 + handle, y1, 0xFFFFFFFF);
		graphics.fill(x0, y1 - handle, x0 + thick, y1, 0xFFFFFFFF);
		graphics.fill(x1 - handle, y1 - thick, x1, y1, 0xFFFFFFFF);
		graphics.fill(x1 - thick, y1 - handle, x1, y1, 0xFFFFFFFF);
		// Rule of thirds: gives an immediate visual reference, like the usual photo
		// editors, without covering the image.
		int thirdX1 = x0 + (x1 - x0) / 3;
		int thirdX2 = x0 + (x1 - x0) * 2 / 3;
		int thirdY1 = y0 + (y1 - y0) / 3;
		int thirdY2 = y0 + (y1 - y0) * 2 / 3;
		graphics.fill(thirdX1, y0, thirdX1 + 1, y1, 0x55FFFFFF);
		graphics.fill(thirdX2, y0, thirdX2 + 1, y1, 0x55FFFFFF);
		graphics.fill(x0, thirdY1, x1, thirdY1 + 1, 0x55FFFFFF);
		graphics.fill(x0, thirdY2, x1, thirdY2 + 1, 0x55FFFFFF);
	}

	@Override
	public boolean mouseClicked(double mouseX,double mouseY,int button){
        if(button==2&&image!=null&&mouseY>HEADER_H&&mouseY<height-FOOTER_H){panning=true;return true;}
		if (button != 0) {
			return super.mouseClicked(mouseX, mouseY, button);
		}
		if (inside(mouseX, mouseY, 8, 7, 54, 16)) {
			onClose();
			return true;
		}
		if (image != null && inside(mouseX, mouseY, width - 64, 7, 56, 16)) {
			share();
			return true;
		}
		if (image != null && toolbarClick(mouseX, mouseY)) {
			return true;
		}
		if (paletteOpen) {
			paletteOpen = false;
		}
		if (image != null && inside(mouseX, mouseY, viewX - 7, viewY - 7, viewW + 14, viewH + 14)) {
			int ix = imageX(mouseX);
			int iy = imageY(mouseY);
			if (tool == Tool.CROP) {
				CropDrag hit = cropHit(mouseX, mouseY);
				if (hit != CropDrag.NONE) {
					beginCrop(hit, ix, iy);
				}
				return true;
			}
			if (ix >= cropStartX && ix <= cropEndX && iy >= cropStartY && iy <= cropEndY) {
				beginStroke(ix, iy);
			}
			return true;
		}
		return super.mouseClicked(mouseX, mouseY, button);
	}

	private boolean toolbarClick(double mouseX, double mouseY) {
		int y = height - 24;
		int x = 10;
		if (inside(mouseX, mouseY, x, y, 24, 18)) {
			tool = Tool.DRAW;
			paletteOpen = false;
			return true;
		}
		x += 28;
		if (inside(mouseX, mouseY, x, y, 24, 18)) {
			tool = Tool.CROP;
			paletteOpen = false;
			return true;
		}
		x += 30;
		if (paletteOpen && inside(mouseX, mouseY, x, y - 22, COLORS.length * 16 + 4, 20)) {
			int picked = clamp((int) ((mouseX - x - 3) / 16), 0, COLORS.length - 1);
			colorIndex = picked;
			paletteOpen = false;
			return true;
		}
		if (inside(mouseX, mouseY, x, y, 18, 18)) {
			paletteOpen = !paletteOpen;
			return true;
		}
		x += 26;
		if (inside(mouseX, mouseY, x, y, 70, 18)) {
			brushSize = clamp((int) ((mouseX - x - 2) / 12) + 1, 1, 5);
			return true;
		}
		x += 76;
		if (inside(mouseX, mouseY, x, y, 28, 18)) {
			undo();
			return true;
		}
		x += 32;
		if (inside(mouseX, mouseY, x, y, 28, 18)) {
			redo();
			return true;
		}
		if (inside(mouseX, mouseY, width - 68, y, 58, 18)) {
			save();
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseDragged(double mouseX,double mouseY,int button,double dragX,double dragY){
        if(button==2&&panning){panTargetX=panX+=dragX;panTargetY=panY+=dragY;layoutImage();return true;}
		if (button == 0 && drawing) {
			int ix = imageX(mouseX);
			int iy = imageY(mouseY);
			drawLine(lastImageX, lastImageY, ix, iy);
			lastImageX = ix;
			lastImageY=iy;
            uploadDirty();
			return true;
		}
		if (button == 0 && cropDrag != CropDrag.NONE) {
			updateCrop(imageX(mouseX), imageY(mouseY));
			return true;
		}
		return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(double mouseX,double mouseY,int button){
        if(button==2&&panning){panning=false;return true;}
		if (button == 0 && drawing) {
			finishStroke();
			return true;
		}
		if (button == 0 && cropDrag != CropDrag.NONE) {
			finishCrop();
			return true;
		}
		return super.mouseReleased(mouseX, mouseY, button);
	}

	private void beginStroke(int x, int y) {
		drawing = true;
		strokeBefore = new LinkedHashMap<>();
		lastImageX = x;
		lastImageY = y;
		paintCircle(x,y);uploadDirty();
	}

	private void beginCrop(CropDrag drag, int anchorX, int anchorY) {
		cropDrag = drag;
		cropAnchorX = anchorX;
		cropAnchorY = anchorY;
		cropBeforeX0 = cropStartX;
		cropBeforeY0 = cropStartY;
		cropBeforeX1 = cropEndX;
		cropBeforeY1 = cropEndY;
	}

	private void updateCrop(int x,int y){
        x=clamp(x,0,image.getWidth()-1);y=clamp(y,0,image.getHeight()-1);
		if (cropDrag == CropDrag.MOVE) {
			int dx = x - cropAnchorX;
			int dy = y - cropAnchorY;
			int cropW = cropBeforeX1 - cropBeforeX0;
			int cropH = cropBeforeY1 - cropBeforeY0;
			cropStartX = clamp(cropBeforeX0 + dx, 0, image.getWidth() - 1 - cropW);
			cropStartY = clamp(cropBeforeY0 + dy, 0, image.getHeight() - 1 - cropH);
			cropEndX = cropStartX + cropW;
			cropEndY = cropStartY + cropH;
			return;
		}
		switch (cropDrag) {
			case LEFT, TOP_LEFT, BOTTOM_LEFT -> cropStartX = Math.min(x,cropEndX);
			case RIGHT, TOP_RIGHT, BOTTOM_RIGHT -> cropEndX = Math.max(x,cropStartX);
			default -> { }
		}
		switch (cropDrag) {
			case TOP, TOP_LEFT, TOP_RIGHT -> cropStartY = Math.min(y,cropEndY);
			case BOTTOM, BOTTOM_LEFT, BOTTOM_RIGHT -> cropEndY = Math.max(y,cropStartY);
			default -> { }
		}
	}

	private void finishCrop() {
		cropDrag = CropDrag.NONE;
		if (cropBeforeX0 == cropStartX && cropBeforeY0 == cropStartY
				&& cropBeforeX1 == cropEndX && cropBeforeY1 == cropEndY) {
			return;
		}
		pushAction(new CropEdit(cropBeforeX0, cropBeforeY0, cropBeforeX1, cropBeforeY1,
				cropStartX, cropStartY, cropEndX, cropEndY));
	}

	private CropDrag cropHit(double mouseX, double mouseY) {
		int x0 = cropScreenX0();
		int y0 = cropScreenY0();
		int x1 = cropScreenX1();
		int y1 = cropScreenY1();
		int corner = 10;
		int edge = 7;
		boolean left = Math.abs(mouseX - x0) <= edge && mouseY >= y0 - edge && mouseY <= y1 + edge;
		boolean right = Math.abs(mouseX - x1) <= edge && mouseY >= y0 - edge && mouseY <= y1 + edge;
		boolean top = Math.abs(mouseY - y0) <= edge && mouseX >= x0 - edge && mouseX <= x1 + edge;
		boolean bottom = Math.abs(mouseY - y1) <= edge && mouseX >= x0 - edge && mouseX <= x1 + edge;
		if (left && Math.abs(mouseY - y0) <= corner) return CropDrag.TOP_LEFT;
		if (right && Math.abs(mouseY - y0) <= corner) return CropDrag.TOP_RIGHT;
		if (left && Math.abs(mouseY - y1) <= corner) return CropDrag.BOTTOM_LEFT;
		if (right && Math.abs(mouseY - y1) <= corner) return CropDrag.BOTTOM_RIGHT;
		if (left) return CropDrag.LEFT;
		if (right) return CropDrag.RIGHT;
		if (top) return CropDrag.TOP;
		if (bottom) return CropDrag.BOTTOM;
		if (mouseX > x0 && mouseX < x1 && mouseY > y0 && mouseY < y1) return CropDrag.MOVE;
		return CropDrag.NONE;
	}

	@Override
	public boolean keyPressed(int key,int scanCode,int modifiers){
        if(image!=null&&hasControlDown()&&key==90){if(hasShiftDown())redo();else undo();return true;}
        if(image!=null&&hasControlDown()&&key==89){redo();return true;}
        if(image!=null&&key==70){zoomTarget=1;panTargetX=panTargetY=0;return true;}
		if (image != null && tool == Tool.CROP && key >= 262 && key <= 265) {
			int step = hasShiftDown() ? 10 : 1;
			int dx = key == 262 ? step : key == 263 ? -step : 0;
			int dy = key == 264 ? step : key == 265 ? -step : 0;
			moveCrop(dx, dy);
			return true;
		}
		return super.keyPressed(key, scanCode, modifiers);
	}

	private void moveCrop(int dx, int dy) {
		int beforeX0 = cropStartX;
		int beforeY0 = cropStartY;
		int beforeX1 = cropEndX;
		int beforeY1 = cropEndY;
		int cropW = cropEndX - cropStartX;
		int cropH = cropEndY - cropStartY;
		cropStartX = clamp(cropStartX + dx, 0, image.getWidth() - 1 - cropW);
		cropStartY = clamp(cropStartY + dy, 0, image.getHeight() - 1 - cropH);
		cropEndX = cropStartX + cropW;
		cropEndY = cropStartY + cropH;
		if (beforeX0 != cropStartX || beforeY0 != cropStartY) {
			pushAction(new CropEdit(beforeX0, beforeY0, beforeX1, beforeY1,
					cropStartX, cropStartY, cropEndX, cropEndY));
		}
	}

	private int cropScreenX0() {
		return viewX + Math.round(cropStartX * viewScale);
	}

	private int cropScreenY0() {
		return viewY + Math.round(cropStartY * viewScale);
	}

	private int cropScreenX1() {
		return viewX + Math.round((cropEndX + 1) * viewScale);
	}

	private int cropScreenY1() {
		return viewY + Math.round((cropEndY + 1) * viewScale);
	}

	private void drawLine(int x0, int y0, int x1, int y1) {
		int dx = x1 - x0;
		int dy = y1 - y0;
		int steps = Math.max(Math.abs(dx), Math.abs(dy));
		if (steps == 0) {
			paintCircle(x0, y0);
			return;
		}
		for (int i = 1; i <= steps; i++) {
			paintCircle(x0 + dx * i / steps, y0 + dy * i / steps);
		}
	}

	private void paintCircle(int cx, int cy) {
		int radius = Math.max(1, Math.round(brushSize / Math.max(0.01F, viewScale)));
		int rr = radius * radius;
		for (int y = Math.max(cropStartY,cy-radius); y <= Math.min(cropEndY,cy+radius); y++) {
			for (int x = Math.max(cropStartX,cx-radius); x <= Math.min(cropEndX,cx+radius); x++) {
				if ((x - cx) * (x - cx) + (y - cy) * (y - cy) > rr) {
					continue;
				}
				int index=y*image.getWidth()+x;
                if(image.getPixelRGBA(x,y)==argbToAbgr(COLORS[colorIndex]))continue;
                dirtyX0=Math.min(dirtyX0,x);dirtyY0=Math.min(dirtyY0,y);dirtyX1=Math.max(dirtyX1,x);dirtyY1=Math.max(dirtyY1,y);
				strokeBefore.putIfAbsent(index, image.getPixelRGBA(x, y));
				image.setPixelRGBA(x, y, argbToAbgr(COLORS[colorIndex]));
			}
		}
	}

	private void finishStroke() {
		drawing = false;
		if (strokeBefore == null || strokeBefore.isEmpty()) {
			return;
		}
		int n = strokeBefore.size();
		int[] indexes = new int[n];
		int[] before = new int[n];
		int[] after = new int[n];
		int i = 0;
		for (Map.Entry<Integer, Integer> entry : strokeBefore.entrySet()) {
			int index = entry.getKey();
			indexes[i] = index;
			before[i] = entry.getValue();
			after[i] = image.getPixelRGBA(index % image.getWidth(), index / image.getWidth());
			i++;
		}
		pushAction(new Stroke(indexes, before, after));
		strokeBefore = null;
	}

	private void pushAction(EditAction action) {
		undo.addLast(action);
		while(undo.size()>MAX_HISTORY || (undo.size()>1 && historyBytes()>64L*1024*1024))undo.removeFirst();
		redo.clear();
	}

	private long historyBytes(){long n=0;for(var action:undo)if(action instanceof Stroke stroke)n+=(long)stroke.indexes().length*12;return n;}
    private void undo() {
		EditAction action = undo.pollLast();
		if (action == null) {
			return;
		}
		action.apply(this, false);
		redo.addLast(action);
		texture.upload();
	}

	private void redo() {
		EditAction action = redo.pollLast();
		if (action == null) {
			return;
		}
		action.apply(this, true);
		undo.addLast(action);
		texture.upload();
	}

	private void save() {
		if (saving || image == null) {
			return;
		}
		saving = true;
		NativeImage output = snapshot();
		Path target = editedPath();
		Thread thread = new Thread(() -> {
			try (output) {
				output.writeToFile(target);
				Minecraft client = Minecraft.getInstance();
				client.execute(() -> {
					ScreenshotShelf.add(target);
					Component saved = Component.translatable(
							"wavechat.editor.saved", target.getFileName().toString());
					client.gui.getChat().addMessage(saved);
					SystemToast.addOrUpdate(client.getToasts(), SAVED_TOAST,
							Component.translatable("wavechat.shot.toast"), saved);
					if (client.screen == this) {
						client.setScreen(parent);
					}
				});
			} catch (Throwable e) {
				WaveMotes.LOGGER.warn("[WaveChat] could not save the edited screenshot: {}", e.toString());
				Minecraft client = Minecraft.getInstance();
				client.execute(() -> {
					saving = false;
					SystemToast.addOrUpdate(client.getToasts(), SAVED_TOAST,
							Component.translatable("wavechat.shot.toast"),
							Component.translatable("wavechat.editor.save_failed"));
				});
			}
		}, "WaveChat-Shot-Save");
		thread.setDaemon(true);
		thread.start();
	}

	private void share(){
        if(saving||image==null)return;saving=true;
		NativeImage output = snapshot();
		Thread thread = new Thread(() -> {
			try (output) {
				byte[] data=output.asByteArray();
				Minecraft client = Minecraft.getInstance();
				client.execute(()->{if(client.screen==this&&!closed)client.setScreen(new DiscordChannelPickerScreen(parent,data,"edited-screenshot.png",null));});
			} catch (Throwable e) {
				saving=false;
                WaveMotes.LOGGER.warn("[WaveChat] could not prepare the edited screenshot: {}",e.toString());
			}
		}, "WaveChat-Shot-Share");
		thread.setDaemon(true);
		thread.start();
	}

	private NativeImage snapshot() {
		int x0 = cropStartX;
		int y0 = cropStartY;
		int x1 = cropEndX + 1;
		int y1 = cropEndY + 1;
		x0 = clamp(x0, 0, image.getWidth() - 1);
		y0 = clamp(y0, 0, image.getHeight() - 1);
		x1 = clamp(x1, x0 + 1, image.getWidth());
		y1 = clamp(y1, y0 + 1, image.getHeight());
		NativeImage output = new NativeImage(x1 - x0, y1 - y0, false);
		image.copyRect(output,x0,y0,0,0,x1-x0,y1-y0,false,false);
		return output;
	}

	private Path editedPath() {
		String filename = path.getFileName().toString();
		int dot = filename.lastIndexOf('.');
		String stem = dot > 0 ? filename.substring(0, dot) : filename;
		Path candidate = path.resolveSibling(stem + "-edited.png");
		int number = 2;
		while (Files.exists(candidate)) {
			candidate = path.resolveSibling(stem + "-edited-" + number++ + ".png");
		}
		return candidate;
	}

	private int imageX(double mouseX) {
		return clamp((int) ((mouseX - viewX) / viewScale), 0, image.getWidth() - 1);
	}

	private int imageY(double mouseY) {
		return clamp((int) ((mouseY - viewY) / viewScale), 0, image.getHeight() - 1);
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	/** Convierte 0xAARRGGBB de GuiGraphics a 0xAABBGGRR de NativeImage. */
	private static int argbToAbgr(int argb) {
		return (argb & 0xFF00FF00)
				| ((argb & 0x00FF0000) >>> 16)
				| ((argb & 0x000000FF) << 16);
	}

	private static boolean inside(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	@Override
	public void onClose() {
		minecraft.setScreen(parent);
	}

	@Override
	public void removed() {
        synchronized(this){closed=true;}
		if (textureId != null) {
			Minecraft.getInstance().getTextureManager().release(textureId);
			texture.close();
			texture = null;
			textureId = null;
			image = null;
		}
		DecodedMedia pending;
        synchronized(this){pending=decoded;decoded=null;}
        if(pending!=null)pending.close();
	}

	@Override
	public boolean isPauseScreen() {
		return true;
	}

	private enum CropDrag {
		NONE,
		MOVE,
		LEFT,
		RIGHT,
		TOP,
		BOTTOM,
		TOP_LEFT,
		TOP_RIGHT,
		BOTTOM_LEFT,
		BOTTOM_RIGHT
	}

	private enum Tool {
		DRAW,
		CROP
	}

	private interface EditAction {
		void apply(ScreenshotEditorScreen editor, boolean forward);
	}

	private record Stroke(int[] indexes, int[] before, int[] after) implements EditAction {
		@Override
		public void apply(ScreenshotEditorScreen editor, boolean forward) {
			int width = editor.image.getWidth();
			int[] colors = forward ? after : before;
			for (int i = 0; i < indexes.length; i++) {
				editor.image.setPixelRGBA(indexes[i] % width, indexes[i] / width, colors[i]);
			}
		}
	}

	private record CropEdit(int beforeX0, int beforeY0, int beforeX1, int beforeY1,
			int afterX0, int afterY0, int afterX1, int afterY1) implements EditAction {
		@Override
		public void apply(ScreenshotEditorScreen editor, boolean forward) {
			editor.cropStartX = forward ? afterX0 : beforeX0;
			editor.cropStartY = forward ? afterY0 : beforeY0;
			editor.cropEndX = forward ? afterX1 : beforeX1;
			editor.cropEndY = forward ? afterY1 : beforeY1;
		}
	}
}
