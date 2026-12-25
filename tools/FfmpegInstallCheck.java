import java.nio.file.*;
import java.util.zip.*;
import xyz.w4ve.wavemotes.client.music.ToolInstaller;

/**
 * 5.0: ffmpeg offered from the music screen. Downloads the real build for this machine
 * (checksum verified), checks it runs and turns a tone into Ogg Vorbis; and checks a zip
 * cannot drop anything outside the tools folder.
 * Usage: FfmpegInstallCheck <scratch dir> [skip-download]
 */
public class FfmpegInstallCheck {
 public static void main(String[] args)throws Exception{
  Path root=Path.of(args[0]);Files.createDirectories(root);
  // A zip with a path escaping the folder and a stray file: only bin/ executables and dlls by name.
  Path zip=root.resolve("evil.zip");
  try(var out=new ZipOutputStream(Files.newOutputStream(zip))){
   for(String name:new String[]{"pkg/bin/ffmpeg.exe","pkg/bin/../../../evil.dll","pkg/doc/readme.txt","pkg/bin/avcodec-61.dll"}){out.putNextEntry(new ZipEntry(name));out.write(name.getBytes());out.closeEntry();}
  }
  Path into=root.resolve("unzip");Files.createDirectories(into);
  ToolInstaller.unzipBin(zip,into);
  require(Files.exists(into.resolve("ffmpeg.exe"))&&Files.exists(into.resolve("avcodec-61.dll")),"exe and dll kept");
  require(Files.exists(into.resolve("evil.dll"))&&!Files.exists(root.getParent().resolve("evil.dll"))&&!Files.exists(root.resolve("evil.dll")),"a ../ name lands inside, by its file name only");
  require(!Files.exists(into.resolve("readme.txt")),"nothing outside bin/");
  System.out.println("zip: only bin/ by file name");
  if(args.length>1){System.out.println("PASS (download skipped)");return;}
  Path tools=root.resolve("tools");
  ToolInstaller.installFfmpeg(tools,m->{});
  Path ffmpeg=tools.resolve("ffmpeg").resolve("ffmpeg");
  require(Files.isExecutable(ffmpeg),"ffmpeg installed and executable");
  require(Files.isExecutable(tools.resolve("ffmpeg").resolve("ffprobe")),"ffprobe next to it");
  require(!Files.exists(tools.resolve("ffmpeg-unpack"))&&Files.list(tools).noneMatch(p->p.toString().endsWith(".part")),"no leftovers");
  Path ogg=root.resolve("tone.ogg");
  var p=new ProcessBuilder(ffmpeg.toString(),"-loglevel","error","-y","-f","lavfi","-i","sine=frequency=440:duration=3","-c:a","libvorbis",ogg.toString()).inheritIO().start();
  require(p.waitFor()==0&&Files.size(ogg)>1000,"it converts to Ogg Vorbis");
  System.out.println("PASS: real ffmpeg downloaded, checksum verified, unpacked and converting");
 }
 static void require(boolean ok,String label){if(!ok)throw new AssertionError(label);}
}
