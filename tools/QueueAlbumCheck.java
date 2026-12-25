import xyz.w4ve.wavemotes.client.music.QueueAdvance;
import xyz.w4ve.wavemotes.client.music.Track;
import xyz.w4ve.wavemotes.client.music.MusicQueue;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Album metadata, repeated network failure and cancelled requests, with no game. */
public final class QueueAlbumCheck {
 public static void main(String[] args) {
  List<Track> album=new ArrayList<>();
  for(int i=0;i<12;i++) album.add(new Track("", "Song "+i,"Artist",null,120));
  List<String> heard=new ArrayList<>();
  while(!album.isEmpty()) {
   Track next=album.remove(0);
   QueueAdvance.run(next,t->new Track("video-"+t.title(),t.title(),t.artist(),null,t.seconds()),
    t->{ if(t.id().isEmpty()) throw new AssertionError("unresolved album track"); return t.id(); },
    (t,a)->heard.add(t.title()),()->true,t->album.add(0,t),e->{throw new AssertionError(e);});
  }
  require(heard.size()==12 && heard.get(11).equals("Song 11"),"whole album in order");
  Track failed=new Track("","Failed","Artist",null,120);
  album.add(new Track("next","Next","Artist",null,120));
  List<Exception> errors=new ArrayList<>();
  QueueAdvance.run(failed,t->new Track("valid","Failed","Artist",null,120),
   t->{throw new java.io.IOException("offline");},(t,a)->{throw new AssertionError("started offline");},
   ()->true,t->album.add(0,t),errors::add);
  require(album.size()==2 && album.get(0)==failed && errors.size()==1,"failure preserves queue");
  AtomicBoolean current=new AtomicBoolean(true);
  QueueAdvance.run(failed,t->t,t->{current.set(false);return "audio";},
   (t,a)->{throw new AssertionError("obsolete request started");},current::get,
   t->{throw new AssertionError("obsolete request changed queue");},e->{throw new AssertionError(e);});
  MusicQueue.clear();
  Track unresolved=new Track("","Album row","Artist",null,120);
  Track resolved=new Track("video","Album row","Artist",null,120);
  Track tail=new Track("tail","Tail","Artist",null,120);
  MusicQueue.add(unresolved); MusicQueue.add(tail);
  MusicQueue.resolved(unresolved,resolved);
  require(MusicQueue.poll()==resolved && MusicQueue.poll()==tail,"prefetch preserves row order");
  MusicQueue.resolved(unresolved,resolved);
  require(MusicQueue.size()==0,"prefetch cannot resurrect removed row");
  System.out.println("PASS: album order, failure retention, obsolete request, prefetch order/removal");
 }
 private static void require(boolean ok,String what){if(!ok)throw new AssertionError(what);}
}
