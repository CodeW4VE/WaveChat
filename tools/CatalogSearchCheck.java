import xyz.w4ve.wavemotes.client.music.*;
import com.google.gson.*;
public final class CatalogSearchCheck {
 public static void main(String[] args)throws Exception{
  var d=JsonParser.parseString("{\"data\":[{\"id\":123,\"title\":\"Song\",\"duration\":240,\"artist\":{\"name\":\"Artist\"},\"album\":{\"cover_medium\":\"https://example.com/art.jpg\"}}]}").getAsJsonObject();
  var songs=CatalogSearch.deezerSongs(d,5);assertTrue(songs.size()==1&&songs.getFirst().id().isEmpty()&&songs.getFirst().seconds()==240,"catalog IDs never become YouTube video IDs");
  var i=JsonParser.parseString("{\"results\":[{\"wrapperType\":\"collection\"},{\"kind\":\"song\",\"trackName\":\"B\",\"artistName\":\"Artist\",\"discNumber\":2,\"trackNumber\":1,\"trackTimeMillis\":240000},{\"kind\":\"song\",\"trackName\":\"A\",\"artistName\":\"Artist\",\"discNumber\":1,\"trackNumber\":1,\"trackTimeMillis\":180000}]}").getAsJsonObject();
  var tracks=CatalogSearch.itunesSongs(i,10);assertTrue(tracks.size()==2&&tracks.getFirst().title().equals("A")&&tracks.getFirst().seconds()==180,"album metadata excluded and disc/track order preserved");
  assertTrue(CatalogSearch.Engine.parse("outdated-config")==CatalogSearch.Engine.AUTO,"unknown saved provider safely defaults");
  assertTrue(CatalogSearch.isAlbum("itunes:123")&&!CatalogSearch.isAlbum("itunes:../../secret"),"catalog album IDs validated");
  if(args.length>0)for(var engine:new CatalogSearch.Engine[]{CatalogSearch.Engine.DEEZER,CatalogSearch.Engine.ITUNES,CatalogSearch.Engine.MUSICBRAINZ}){
   var live=CatalogSearch.songs(engine,"Radiohead",3);assertTrue(!live.isEmpty(),engine+" real song search");System.out.println(engine+" songs="+live.size()+" first="+live.getFirst().title());
   var albums=CatalogSearch.albums(engine,"Radiohead",2);assertTrue(!albums.isEmpty(),engine+" real album search");var album=albums.getFirst();var contents=engine==CatalogSearch.Engine.MUSICBRAINZ?MusicBrainz.tracks(album.id(),50):CatalogSearch.tracks(album.id(),50);assertTrue(!contents.isEmpty(),engine+" album tracks");System.out.println(engine+" album tracks="+contents.size());
  }
  System.out.println("PASS catalog parsing, provider preferences and album order");
 }
 static void assertTrue(boolean value,String label){if(!value)throw new AssertionError(label);}
}
