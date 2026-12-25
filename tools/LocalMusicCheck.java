import java.nio.file.*;
import java.lang.reflect.*;
import java.util.*;
import xyz.w4ve.wavemotes.client.music.*;
public class LocalMusicCheck {
 static void require(boolean ok,String why){if(!ok)throw new AssertionError(why);}
 public static void main(String[] args)throws Exception{
  ChatRendererCheck.main(new String[0]);
  Path file=Path.of(args[0]);byte[] before=Files.readAllBytes(file);Track local=MusicFiles.trackOf(file);
  require(local.local(),"local paths marked as local");require(MusicService.cached(local.id()).equals(file),"local queue resolves original file instead of YouTube");
  MusicService.prepare(local);require(Arrays.equals(before,Files.readAllBytes(file)),"preparing local music preserves original audio");
  require(JamInvite.compose(local).isEmpty(),"local-only files do not expose their path in invitations");
  Class<?> hubs=Class.forName("xyz.w4ve.wavemotes.client.hub.Hubs");
  var files=MusicService.class.getDeclaredMethod("files");files.setAccessible(true);
  require(files.invoke(null).equals(hubs.getMethod("musicFiles").invoke(null)),"audio uses music_files endpoint");
  System.out.println("PASS: queued local Ogg, original preservation, local-only invitation and file endpoint");
 }
}
