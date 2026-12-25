package xyz.w4ve.wavemotes.client.music;

import com.google.gson.*;
import xyz.w4ve.wavemotes.client.WaveHttp;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

/** Public music catalog searches; named tracks use the existing audio resolver. */
public final class CatalogSearch {
 private CatalogSearch(){}
 public enum Engine {
  AUTO("Automatic",true),YTMUSIC("YouTube Music",true),YOUTUBE("YouTube",true),MUSICBRAINZ("MusicBrainz",true),DEEZER("Deezer",true),ITUNES("iTunes",true),SOUNDCLOUD("SoundCloud",false),SERVER("MineWave library",false);
  public final String title;public final boolean albums;
  Engine(String title,boolean albums){this.title=title;this.albums=albums;}
  public static Engine parse(String name){try{return valueOf(name==null?"AUTO":name);}catch(Exception ignored){return AUTO;}}
 }
 private static final Map<String,String> covers=Collections.synchronizedMap(new LinkedHashMap<>(){
  protected boolean removeEldestEntry(Map.Entry<String,String> entry){return size()>256;}
 });
 private static String enc(String value){return URLEncoder.encode(value,StandardCharsets.UTF_8);}
 private static JsonObject get(String url)throws Exception{
  var request=HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15)).header("User-Agent","WaveChat/4.9 (https://w4ve.xyz)").GET().build();
  var response=WaveHttp.sendFollowing(request,HttpResponse.BodyHandlers.ofString());
  if(response.statusCode()!=200)throw new IllegalStateException("HTTP "+response.statusCode());
  return JsonParser.parseString(response.body()).getAsJsonObject();
 }
 static String str(JsonObject row,String key){var value=row.get(key);return value==null||value.isJsonNull()?"":value.getAsString();}
 static double number(JsonObject row,String key){var value=row.get(key);return value==null||value.isJsonNull()?0:value.getAsDouble();}
 static JsonArray array(JsonObject row,String key){var value=row.get(key);return value!=null&&value.isJsonArray()?value.getAsJsonArray():new JsonArray();}
 static JsonObject object(JsonObject row,String key){var value=row.get(key);return value!=null&&value.isJsonObject()?value.getAsJsonObject():new JsonObject();}
 public static List<Track> songs(Engine engine,String query,int limit)throws Exception{
  return switch(engine){
   case YTMUSIC -> YouTubeSearch.songs(query,limit);
   case YOUTUBE -> YouTubeSearch.search(query,limit);
   case MUSICBRAINZ -> MusicBrainz.songs(query,limit);
   case DEEZER -> deezerSongs(get("https://api.deezer.com/search?q="+enc(query)+"&limit="+limit),limit);
   case ITUNES -> itunesSongs(get("https://itunes.apple.com/search?term="+enc(query)+"&media=music&entity=song&limit="+limit),limit);
   case SOUNDCLOUD -> LocalFetch.searchMany("scsearch"+limit+":"+query,limit).stream().map(t->new Track("",t.title(),t.artist(),t.artUrl(),t.seconds())).toList();
   case SERVER -> MusicService.searchServer(query,limit);
   case AUTO -> throw new IllegalArgumentException("Automatic search is handled by the existing fallback chain");
  };
 }
 public static List<YouTubeSearch.Album> albums(Engine engine,String query,int limit)throws Exception{
  if(engine==Engine.MUSICBRAINZ)return MusicBrainz.albums(query,limit);
  if(engine==Engine.YTMUSIC)return YouTubeSearch.musicAlbums(query,limit);
  if(engine==Engine.YOUTUBE)return YouTubeSearch.albums(query,limit);
  if(!engine.albums)return List.of();
  var root=get(engine==Engine.DEEZER?"https://api.deezer.com/search/album?q="+enc(query)+"&limit="+limit:"https://itunes.apple.com/search?term="+enc(query)+"&media=music&entity=album&limit="+limit);
  var found=new ArrayList<YouTubeSearch.Album>();
  for(var item:array(root,engine==Engine.DEEZER?"data":"results")){
   var row=item.getAsJsonObject();String id,title,artist,art;
   if(engine==Engine.DEEZER){id="deezer:"+str(row,"id");title=str(row,"title");artist=str(object(row,"artist"),"name");art=str(row,"cover_medium");}
   else{id="itunes:"+str(row,"collectionId");title=str(row,"collectionName");artist=str(row,"artistName");art=str(row,"artworkUrl100");}
   if(title.isBlank()||!isAlbum(id))continue;
   covers.put(id,art);found.add(new YouTubeSearch.Album(id,title,artist,(int)number(row,engine==Engine.DEEZER?"nb_tracks":"trackCount")));
   if(found.size()>=limit)break;
  }
  return List.copyOf(found);
 }
 public static boolean isAlbum(String id){return id!=null&&id.matches("(?:deezer|itunes):[0-9]{1,20}");}
 public static String cover(String id){return covers.getOrDefault(id,"");}
 public static List<Track> tracks(String id,int limit)throws Exception{
  if(!isAlbum(id))throw new IllegalArgumentException("invalid album");
  String key=id.substring(id.indexOf(':')+1);
  return id.startsWith("deezer:")?deezerSongs(get("https://api.deezer.com/album/"+key+"/tracks?limit="+limit),limit,false):itunesSongs(get("https://itunes.apple.com/lookup?id="+key+"&entity=song&limit="+limit),limit);
 }
 public static List<Track> deezerSongs(JsonObject root,int limit){return deezerSongs(root,limit,true);}
 private static List<Track> deezerSongs(JsonObject root,int limit,boolean dedupe){
  var tracks=new ArrayList<Track>();var seen=new HashSet<String>();
  for(var element:array(root,"data")){
   var row=element.getAsJsonObject();String title=str(row,"title"),artist=str(object(row,"artist"),"name");
   if(title.isBlank()||(dedupe&&!seen.add((title+'\u0000'+artist).toLowerCase(Locale.ROOT))))continue;
   tracks.add(new Track("",title,artist,str(object(row,"album"),"cover_medium"),number(row,"duration")));
   if(tracks.size()>=limit)break;
  }
  return List.copyOf(tracks);
 }
 public static List<Track> itunesSongs(JsonObject root,int limit){
  var entries=new ArrayList<JsonObject>();for(var element:array(root,"results"))if("song".equals(str(element.getAsJsonObject(),"kind")))entries.add(element.getAsJsonObject());
  // Album lookup includes its collection row and may span multiple discs.
  boolean album=root.has("results")&&array(root,"results").size()>0&&"collection".equals(str(array(root,"results").get(0).getAsJsonObject(),"wrapperType"));
  if(album)
   entries.sort(Comparator.comparingDouble((JsonObject r)->number(r,"discNumber")).thenComparingDouble(r->number(r,"trackNumber")));
  var tracks=new ArrayList<Track>();var seen=new HashSet<String>();
  for(var row:entries){String title=str(row,"trackName"),artist=str(row,"artistName");if(title.isBlank()||(!album&&!seen.add((title+'\u0000'+artist).toLowerCase(Locale.ROOT))))continue;
   tracks.add(new Track("",title,artist,str(row,"artworkUrl100"),number(row,"trackTimeMillis")/1000));if(tracks.size()>=limit)break;}
  return List.copyOf(tracks);
 }
}
