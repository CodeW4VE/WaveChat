package xyz.w4ve.wavemotes.client;

import net.minecraft.client.gui.GuiGraphics;

/**
 * The WaveChat wave, 12 x 12, drawn with fills: crisp at any GUI scale and the same
 * call on every Minecraft version (no texture, no blit that changes between releases).
 * Generated from the logo; each row is {x, y, width, ARGB}.
 */
public final class WaveLogo {
	private WaveLogo() {}
	public static final int SIZE = 12;
	private static final int[][] RUNS = {
		{4,0,5,0xFF38B0F0},
		{2,1,1,0xFFA0DAF8},
		{3,1,3,0xFF38B0F0},
		{6,1,3,0xFFA0DAF8},
		{9,1,1,0xFFE8F6FF},
		{1,2,1,0xFFA0DAF8},
		{2,2,1,0xFF38B0F0},
		{3,2,3,0xFFA0DAF8},
		{6,2,5,0xFFE8F6FF},
		{1,3,2,0xFF38B0F0},
		{3,3,3,0xFF1E7CD6},
		{6,3,1,0xFF38B0F0},
		{7,3,3,0xFFE8F6FF},
		{10,3,1,0xFFA0DAF8},
		{11,3,1,0xFFE8F6FF},
		{0,4,3,0xFF38B0F0},
		{3,4,2,0xFF1E7CD6},
		{10,4,1,0xFFE8F6FF},
		{0,5,3,0xFF38B0F0},
		{3,5,1,0xFF124AA0},
		{0,6,3,0xFF38B0F0},
		{3,6,1,0xFF124AA0},
		{0,7,2,0xFF38B0F0},
		{2,7,2,0xFF1E7CD6},
		{1,8,1,0xFF38B0F0},
		{2,8,3,0xFF1E7CD6},
		{5,8,1,0xFF38B0F0},
		{7,8,1,0xFFE8F6FF},
		{8,8,4,0xFFA0DAF8},
		{1,9,2,0xFF38B0F0},
		{3,9,2,0xFF1E7CD6},
		{5,9,1,0xFF38B0F0},
		{6,9,1,0xFFA0DAF8},
		{7,9,1,0xFF38B0F0},
		{8,9,2,0xFF1E7CD6},
		{10,9,1,0xFF38B0F0},
		{2,10,3,0xFF38B0F0},
		{5,10,4,0xFF1E7CD6},
		{9,10,1,0xFF38B0F0},
		{2,11,2,0xFF38B0F0},
		{5,11,2,0xFF38B0F0}
	};
	public static void draw(GuiGraphics g, int x, int y) {
		for (int[] run : RUNS) g.fill(x + run[0], y + run[1], x + run[0] + run[2], y + run[1] + 1, run[3]);
	}
}
