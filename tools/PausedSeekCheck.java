import java.nio.file.*;
import xyz.w4ve.wavemotes.client.music.*;
public class PausedSeekCheck {
 static void require(boolean ok,String why){if(!ok)throw new AssertionError(why);}
 static void dump()throws Exception{var f=MusicPlayer.class.getDeclaredField("current");f.setAccessible(true);Object stream=f.get(null);for(String key:new String[]{"running","line","completed","finished","startedAt","baseMicros","needleDown","paused","error"}){var v=MusicStream.class.getDeclaredField(key);v.setAccessible(true);System.out.println(key+"="+v.get(stream));}}
 public static void main(String[] a)throws Exception{
  var source=(java.util.concurrent.Callable<java.io.InputStream>)()->Files.newInputStream(Path.of(a[0]));
  MusicPlayer.start(source,System.currentTimeMillis(),120);
  Thread.sleep(1000);MusicPlayer.setPaused(true);MusicPlayer.seekTo(42);
  Thread.sleep(1000);System.out.println("held="+MusicPlayer.position()+" error="+MusicPlayer.error()+" sounding="+MusicPlayer.isSounding());require(MusicPlayer.paused(),"seek retains pause");require(Math.abs(MusicPlayer.position()-42)<.1,"paused seek remains at held position");require(!MusicPlayer.isSounding(),"paused seek does not emit sound");
  MusicPlayer.setPaused(false);Thread.sleep(1000);System.out.println("resumed="+MusicPlayer.position()+" error="+MusicPlayer.error()+" sounding="+MusicPlayer.isSounding());require(MusicPlayer.position()>42.2,"resume advances from seek target");MusicPlayer.stop();
  var held=MusicStream.playPaused(source,18,.01f);Thread.sleep(1000);require(held.paused()&&Math.abs(held.positionSeconds()-18)<.1,"paused join holds exact position from thread creation");require(!held.isSounding(),"paused join emits no initial sound");held.resume();Thread.sleep(700);require(held.positionSeconds()>18.2,"paused join resumes");held.stop();
  System.out.println("PASS: paused seek and paused join preserve position and do not play before resume");
 }
}
