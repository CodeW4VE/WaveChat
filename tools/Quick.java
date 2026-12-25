import xyz.w4ve.wavemotes.client.media.*;
import java.nio.file.*;
public class Quick {
  public static void main(String[] a) throws Exception {
    for (String f : a) {
      DecodedMedia m = MediaDecoder.decode(Files.readAllBytes(Path.of(f)), 1280, 120, 4.0);
      System.out.printf("%-34s %4dx%-4d %3d cuadros  atlas %5dx%-5d  %6.1f MB VRAM  %d ms%n",
        Path.of(f).getFileName(), m.frameWidth(), m.frameHeight(), m.frameCount(),
        m.atlas().getWidth(), m.atlas().getHeight(),
        m.atlas().getWidth() * m.atlas().getHeight() * 4 / 1048576.0, m.totalDurationMs());
      m.close();
    }
  }
}
