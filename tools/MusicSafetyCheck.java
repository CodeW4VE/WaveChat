import xyz.w4ve.wavemotes.client.music.*;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.lang.reflect.*;
public final class MusicSafetyCheck {
 public static void main(String[] args)throws Exception{
  ChatRendererCheck.main(new String[0]);
  var service=MusicService.class;var claim=service.getDeclaredMethod("claim");claim.setAccessible(true);
  var finish=service.getDeclaredMethod("finishRequest",long.class);finish.setAccessible(true);
  long first=(long)claim.invoke(null),second=(long)claim.invoke(null);
  finish.invoke(null,first);require(MusicService.busy(),"stale completion does not clear a newer download");
  finish.invoke(null,second);require(!MusicService.busy(),"owner clears its own busy state");
  long pending=(long)claim.invoke(null);MusicPlayer.stopByUser();
  var current=service.getDeclaredMethod("current",long.class);current.setAccessible(true);
  require(!(boolean)current.invoke(null,pending)&&!MusicService.busy(),"stop cancels pending playback");
  Path dir=Files.createTempDirectory("wavechat-safety-");byte[] bytes=new byte[10000];Arrays.fill(bytes,(byte)7);System.arraycopy("OggS".getBytes(),0,bytes,0,4);
  var fragmented=StreamingDownload.start(()->new ByteArrayInputStream(bytes){public synchronized int read(byte[] b,int o,int l){return super.read(b,o,Math.min(1,l));}},dir.resolve("fragmented.ogg"));
  fragmented.awaitStart();try(var in=fragmented.open()){require(Arrays.equals(bytes,in.readAllBytes()),"split Ogg header is accepted");}
  var gate=new CountDownLatch(1);var began=new CountDownLatch(1);
  var old=StreamingDownload.start(()->new InputStream(){int i;public int read(){throw new UnsupportedOperationException();}public int read(byte[] b,int o,int l)throws IOException{
   if(i==0){int n=Math.min(4,l);System.arraycopy("OggS".getBytes(),0,b,o,n);i+=n;return n;}
   began.countDown();try{gate.await();}catch(InterruptedException e){throw new IOException(e);}throw new IOException("old connection failed");
  }public void close(){gate.countDown();}},dir.resolve("same.ogg"));
  require(began.await(1,TimeUnit.SECONDS),"old download started");
  var fresh=StreamingDownload.start(()->new ByteArrayInputStream(bytes),dir.resolve("same.ogg"));fresh.awaitStart();
  old.close();Thread.sleep(50);
  require(Files.exists(dir.resolve("same.ogg"))&&Arrays.equals(Files.readAllBytes(dir.resolve("same.ogg")),bytes),"old cleanup cannot delete the replacement download");
  require(!Files.exists(StreamingDownload.markerOf(dir.resolve("same.ogg"))),"replacement completes its own marker");
  MusicQueue.clear();MusicQueue.add(new Track("first","First","Artist",null,30));MusicQueue.add(new Track("second","Second","Artist",null,40));
  Path queue=dir.resolve("queue.json");MusicQueue.save(queue);require(MusicQueue.load(queue).size()==2,"queue persistence survives atomic replacement");
  System.out.println("PASS: request ownership, stop cancellation, fragmented headers, concurrent cache downloads and atomic queue save");
 }
 static void require(boolean b,String s){if(!b)throw new AssertionError(s);}
}
