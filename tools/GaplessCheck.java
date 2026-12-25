import xyz.w4ve.wavemotes.client.music.MusicStream;
import java.nio.file.*;
/**
 * El relevo entre dos canciones: que la linea NO se pare entre una y otra.
 *
 * Se mide lo unico que importa para un disco con canciones pegadas: cuanto
 * tiempo pasa la tarjeta sin nada que sonar. Si el buffer no se vacia, es cero.
 */
public class GaplessCheck {
  public static void main(String[] a) throws Exception {
    Path song = Path.of(a[0]);
    // Una pista muy corta para llegar rapido al final: se corta a proposito.
    MusicStream one = MusicStream.play(() -> limited(song, 400_000), 0.0, 0.0F);
    while (!one.needleDown()) Thread.sleep(2);
    long t0 = System.currentTimeMillis();
    while (!one.completed() && System.currentTimeMillis() - t0 < 30000) Thread.sleep(5);
    long said = System.currentTimeMillis();
    System.out.println("dijo 'terminada' a los " + (said - t0) + " ms de sonar");
    double left = one.positionSeconds();
    one.close();
    MusicStream two = MusicStream.play(() -> Files.newInputStream(song), 0.0, 0.0F);
    while (!two.needleDown() && System.currentTimeMillis() - said < 8000) Thread.sleep(1);
    long gap = System.currentTimeMillis() - said;
    System.out.println("la siguiente empezo a escribir " + gap + " ms despues");
    System.out.println(gap < 500
        ? "OK: entra dentro del medio segundo que queda sonando -> sin hueco"
        : "FALLA: llega tarde, se oiria el hueco");
    Thread.sleep(400); two.close();
    System.exit(gap < 500 ? 0 : 1);
  }
  static java.io.InputStream limited(Path p, long bytes) throws Exception {
    return new java.io.FilterInputStream(Files.newInputStream(p)) {
      long left = bytes;
      public int read(byte[] b, int o, int l) throws java.io.IOException {
        if (left <= 0) return -1;
        int n = super.read(b, o, (int) Math.min(l, left));
        if (n > 0) left -= n;
        return n;
      }
    };
  }
}
