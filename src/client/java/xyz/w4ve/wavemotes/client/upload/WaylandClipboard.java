package xyz.w4ve.wavemotes.client.upload;
import java.util.concurrent.*;
import java.nio.file.*;

/** Native PNG clipboard on Linux, preserving resolution and avoiding AWT focus changes. */
final class WaylandClipboard {
 private WaylandClipboard(){}
 private static boolean usable(){return System.getenv("WAYLAND_DISPLAY")!=null&&System.getProperty("os.name","").toLowerCase(java.util.Locale.ROOT).contains("linux");}
 private static ProcessBuilder command(String... arguments){
  var command=new java.util.ArrayList<String>();
  var host=Path.of("/run/host/usr/bin",arguments[0]);
  if(Files.exists(Path.of("/.flatpak-info"))&&Files.isExecutable(host)){command.add(host.toString());command.addAll(java.util.Arrays.asList(arguments).subList(1,arguments.length));}
  else command.addAll(java.util.Arrays.asList(arguments));
  return new ProcessBuilder(command);
 }
 /**
  * True when wl-clipboard is there to ask. Then the clipboard is read ONLY through
  * it: AWT on Wayland goes through XWayland, takes focus away from the game (it
  * looked like an alt-tab, 21-dic) and on top of that does not see files copied
  * in Dolphin.
  */
 static boolean available(){
  if(!usable())return false;
  if(Files.exists(Path.of("/.flatpak-info"))&&Files.isExecutable(Path.of("/run/host/usr/bin/wl-paste")))return true;
  String path=System.getenv("PATH");
  if(path==null)return false;
  for(String dir:path.split(java.io.File.pathSeparator)){if(!dir.isEmpty()&&Files.isExecutable(Path.of(dir,"wl-paste")))return true;}
  return false;
 }
 /** The lines of text/uri-list: what a file manager leaves when a file is copied. Empty if there is none. */
 static java.util.List<String> uris(){
  if(!usable())return java.util.List.of();
  Process p=null;
  try{
   p=command("wl-paste","--no-newline","--type","text/uri-list").redirectError(ProcessBuilder.Redirect.DISCARD).start();
   Process active=p;
   var read=CompletableFuture.supplyAsync(()->{try(var in=active.getInputStream()){return in.readNBytes(64*1024);}catch(Exception e){return null;}});
   byte[] bytes=read.get(3,TimeUnit.SECONDS);
   if(bytes==null||!p.waitFor(1,TimeUnit.SECONDS)||p.exitValue()!=0)return java.util.List.of();
   var lines=new java.util.ArrayList<String>();
   for(String line:new String(bytes,java.nio.charset.StandardCharsets.UTF_8).split("\r?\n")){
    String t=line.trim();if(!t.isEmpty()&&!t.startsWith("#"))lines.add(t);
   }
   return lines;
  }catch(Exception e){return java.util.List.of();}finally{if(p!=null&&p.isAlive())p.destroyForcibly();}
 }
 static boolean copy(byte[] png){
  if(!usable())return false;
  try{
   Process p=command("wl-copy","--type","image/png").redirectError(ProcessBuilder.Redirect.DISCARD).start();
   try(var out=p.getOutputStream()){out.write(png);}
   if(!p.waitFor(3,TimeUnit.SECONDS)){p.destroyForcibly();return false;}return p.exitValue()==0;
  }catch(Exception e){return false;}
 }
 static byte[] read(int maximum){
  if(!usable())return null;
  Process p=null;
  try{
   p=command("wl-paste","--no-newline","--type","image/png").redirectError(ProcessBuilder.Redirect.DISCARD).start();
   Process active=p;
   var read=CompletableFuture.supplyAsync(()->{try(var in=active.getInputStream()){return in.readNBytes(maximum+1);}catch(Exception e){return null;}});
   byte[] bytes=read.get(3,TimeUnit.SECONDS);
   if(bytes==null||bytes.length<8||bytes.length>maximum||bytes[0]!=(byte)137||bytes[1]!=80||bytes[2]!=78||bytes[3]!=71)return null;
   return bytes;
  }catch(Exception e){return null;}finally{if(p!=null&&p.isAlive())p.destroyForcibly();}
 }
}
