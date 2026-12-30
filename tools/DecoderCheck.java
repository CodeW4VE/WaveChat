import com.mojang.blaze3d.platform.NativeImage;
import xyz.w4ve.wavemotes.client.media.DecodedMedia;
import xyz.w4ve.wavemotes.client.media.MediaDecoder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Decoder check outside the game: STB, atlas and pixel format. */
public class DecoderCheck {
	static int fails = 0;

	static void check(String what, Object got, Object expected) {
		boolean ok = got.equals(expected);
		if (!ok) fails++;
		System.out.println((ok ? "  OK   " : "  FALLA") + " " + what + ": " + got
				+ (ok ? "" : " (esperaba " + expected + ")"));
	}

	/** NativeImage guarda 0xAABBGGRR; lo pasamos a RGBA legible. */
	static String rgba(int p) {
		return String.format("%02X%02X%02X%02X", p & 0xFF, (p >> 8) & 0xFF, (p >> 16) & 0xFF, (p >>> 24) & 0xFF);
	}

	public static void main(String[] args) throws Exception {
		System.out.println("== GIF animado 8x6, 3 cuadros (rojo, verde, azul), delays 100/200/300 ==");
		byte[] gif = Files.readAllBytes(Path.of(args[0]));
		DecodedMedia g = MediaDecoder.decode(gif, 1024, 120, 64.0);
		check("frameCount", g.frameCount(), 3);
		check("frameWidth", g.frameWidth(), 8);
		check("frameHeight", g.frameHeight(), 6);
		check("animated", g.animated(), true);
		check("delays", Arrays.toString(g.delaysMs()), "[100, 200, 300]");
		check("atlas ancho = columnas*ancho", g.atlas().getWidth(), g.columns() * 8);
		int rows = (g.frameCount() + g.columns() - 1) / g.columns();
		check("atlas alto = filas*alto", g.atlas().getHeight(), rows * 6);

		// Frame k lives in cell (k%columns, k/columns) of the atlas.
		String[] want = {"FF0000FF", "00FF00FF", "0000FFFF"};
		for (int k = 0; k < 3; k++) {
			int ox = (k % g.columns()) * g.frameWidth();
			int oy = (k / g.columns()) * g.frameHeight();
			check("cuadro " + k + " centro", rgba(g.atlas().getPixelRGBA(ox + 4, oy + 3)), want[k]);
			check("cuadro " + k + " esquina", rgba(g.atlas().getPixelRGBA(ox, oy)), want[k]);
		}
		g.close();

		System.out.println("== El mismo GIF con un cero suelto tras la paleta (Pillow) ==");
		int cut = 13 + ((gif[10] & 0x80) != 0 ? 3 * (2 << (gif[10] & 7)) : 0);
		byte[] stray = new byte[gif.length + 1];
		System.arraycopy(gif, 0, stray, 0, cut);
		System.arraycopy(gif, cut, stray, cut + 1, gif.length - cut);
		DecodedMedia z = MediaDecoder.decode(stray, 1024, 120, 64.0);
		check("frameCount", z.frameCount(), 3);
		check("delays", Arrays.toString(z.delaysMs()), "[100, 200, 300]");
		check("cuadro 0 centro", rgba(z.atlas().getPixelRGBA(4, 3)), want[0]);
		z.close();

		System.out.println("== PNG estatico 10x4 azul-cielo opaco ==");
		DecodedMedia p = MediaDecoder.decode(Files.readAllBytes(Path.of(args[1])), 1024, 120, 64.0);
		check("frameCount", p.frameCount(), 1);
		check("animated", p.animated(), false);
		check("ancho", p.frameWidth(), 10);
		check("alto", p.frameHeight(), 4);
		check("pixel", rgba(p.atlas().getPixelRGBA(5, 2)), "0080FFFF");
		p.close();

		System.out.println("== Reduccion: el mismo PNG con tope de 4 px de lado ==");
		DecodedMedia s = MediaDecoder.decode(Files.readAllBytes(Path.of(args[1])), 4, 120, 64.0);
		check("ancho reducido", s.frameWidth(), 4);
		check("alto reducido (proporcion)", s.frameHeight(), 2);
		check("color se mantiene", rgba(s.atlas().getPixelRGBA(1, 1)), "0080FFFF");
		s.close();

		System.out.println("== GIF con tope de 2 cuadros: reparte, no corta ==");
		DecodedMedia t = MediaDecoder.decode(gif, 1024, 2, 64.0);
		check("frameCount", t.frameCount(), 2);
		// It keeps frame 0 and frame 1; frame 1 inherits the duration of frame 2.
		check("delays repartidos", Arrays.toString(t.delaysMs()), "[100, 500]");
		check("el bucle dura lo mismo que el original", t.totalDurationMs(), 600);
		t.close();

		System.out.println("== Presupuesto de megapixeles: achica, no tira cuadros ==");
		DecodedMedia b = MediaDecoder.decode(gif, 1024, 120, 0.25);
		check("conserva los 3 cuadros", b.frameCount(), 3);
		check("bucle intacto", b.totalDurationMs(), 600);
		b.close();

		System.out.println(fails == 0 ? "\nTODO OK" : "\n" + fails + " COMPROBACIONES FALLARON");
		System.exit(fails == 0 ? 0 : 1);
	}
}
