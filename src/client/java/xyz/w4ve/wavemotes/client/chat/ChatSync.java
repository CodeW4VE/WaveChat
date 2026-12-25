package xyz.w4ve.wavemotes.client.chat;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import xyz.w4ve.wavemotes.client.WaveHttp;
import xyz.w4ve.wavemotes.client.hub.Hubs;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Each connection owns its endpoint, session and cursor. Stale work cannot cross servers. */
public final class ChatSync {
 private ChatSync(){}
 private static final AtomicBoolean sending=new AtomicBoolean();
 private static final class Session {
  final Object connection;final String base;
  volatile String token="",generation="";volatile long cursor,nextPoll;
  Session(Object connection,String base){this.connection=connection;this.base=base;}
 }
 private static volatile Session current;
 private static boolean live(Session s,Minecraft mc){return s==current&&s.connection==mc.getConnection()&&s.base.equals(Hubs.music())&&MinecraftChatRenderer.active()&&!xyz.w4ve.wavemotes.client.hub.NativeIdentity.announced();}
 public static void tick(Minecraft mc){
  if(!MinecraftChatRenderer.active()||xyz.w4ve.wavemotes.client.hub.NativeIdentity.announced()||mc.getConnection()==null){current=null;return;}
  String base=Hubs.music();
  Session s=current;
  if(s==null||s.connection!=mc.getConnection()||!s.base.equals(base)){s=new Session(mc.getConnection(),base);current=s;}
  long now=System.currentTimeMillis();
  if(now<s.nextPoll||!sending.compareAndSet(false,true))return;
  s.nextPoll=now+3000;final Session expected=s;
  CompletableFuture.runAsync(()->poll(mc,expected));
 }
 private static void poll(Minecraft mc,Session s){
  try{
   if(!live(s,mc))return;
   if(s.token.isEmpty()){
    String serverId=xyz.w4ve.wavemotes.client.upload.Proof.mojangServerId();var user=mc.getUser();
    mc.getMinecraftSessionService().joinServer(user.getProfileId(),user.getAccessToken(),serverId);
    var data=new JsonObject();data.addProperty("username",user.getName());data.addProperty("serverId",serverId);
    var response=send(s,"session",data);
    if(response.statusCode()!=200){s.nextPoll=System.currentTimeMillis()+30000;return;}
    if(!live(s,mc))return;
    s.token=JsonParser.parseString(response.body()).getAsJsonObject().get("token").getAsString();
   }
   var response=send(s,"events?cursor="+s.cursor+"&generation="+s.generation,null);
   if(response.statusCode()!=200){if(response.statusCode()==401)s.token="";s.nextPoll=System.currentTimeMillis()+30000;return;}
   var data=JsonParser.parseString(response.body()).getAsJsonObject();
   mc.execute(()->{
    if(!live(s,mc))return;
    MinecraftChatRenderer.anchorScroll();
    for(var value:data.getAsJsonArray("events")){
     var event=value.getAsJsonObject();var reactions=new TreeMap<String,Integer>();
     if(event.has("reactions"))for(var item:event.getAsJsonObject("reactions").entrySet())reactions.put(item.getKey(),item.getValue().getAsInt());
     if(event.has("avatar"))DiscordAvatars.remember(text(event,"author"),text(event,"avatar"));
     ChatTimeline.LIVE.update(text(event,"id"),text(event,"author"),text(event,"body"),text(event,"reply_to"),reactions,event.has("edited")&&event.get("edited").getAsBoolean());
     var own=new HashSet<String>();if(event.has("own_reactions"))for(var emoji:event.getAsJsonArray("own_reactions"))own.add(emoji.getAsString());
     ChatTimeline.LIVE.own(text(event,"id"),own);
     overlay(s,text(event,"id"),own,true);
    }
    s.generation=text(data,"generation");s.cursor=data.get("cursor").getAsLong();
   });
  }catch(Exception ignored){s.nextPoll=System.currentTimeMillis()+30000;}
  finally{sending.set(false);}
 }
 public static CompletableFuture<Boolean> reply(String target,String body,String nonce){
  Session s=current;Minecraft mc=Minecraft.getInstance();
  if(s==null||s.token.isEmpty()||!live(s,mc))return CompletableFuture.completedFuture(false);
  return CompletableFuture.supplyAsync(()->{
   try{
    if(!live(s,mc))return false;
    var data=new JsonObject();data.addProperty("reply_to",target);data.addProperty("body",body);data.addProperty("nonce",nonce);
    var response=send(s,"reply",data);if(response.statusCode()==401)s.token="";
    // Ask for the reply's id and metadata now instead of at the next 3 s poll.
    if(response.statusCode()==200)s.nextPoll=Math.min(s.nextPoll,System.currentTimeMillis()+400);
    return response.statusCode()==200&&live(s,mc);
   }catch(Exception ignored){return false;}
  });
 }
 private static final class ReactionAction {
  final Session session;final String id,emoji;boolean wanted,confirmed,flight;long expires;
  ReactionAction(Session s,String id,String emoji,boolean confirmed){session=s;this.id=id;this.emoji=emoji;wanted=confirmed;this.confirmed=confirmed;}
 }
 // Game-thread state; network callbacks return here before touching it.
 private static final Map<String,ReactionAction> reacting=new HashMap<>();
 private static long nextReactionSend;
 private static String reactionKey(Session s,String id,String emoji){return s.base+":"+id+":"+emoji;}
 private static void overlay(Session s,String id,Set<String> serverOwn,boolean echoed){
  for(var item:List.copyOf(reacting.entrySet())){
   var action=item.getValue();
   if(action.session!=s){if(!action.flight)reacting.remove(item.getKey(),action);continue;}
   if(!action.id.equals(id))continue;
   if(!action.flight&&(echoed&&serverOwn.contains(action.emoji)==action.wanted||System.currentTimeMillis()>action.expires)){
    reacting.remove(item.getKey(),action);continue;
   }
   ChatTimeline.LIVE.reaction(id,action.emoji,action.wanted);
  }
 }
 public static void react(String id,String emoji){
  Session s=current;Minecraft mc=Minecraft.getInstance();var entry=ChatTimeline.LIVE.find(id);
  if(s==null||s.token.isEmpty()||!live(s,mc)||entry==null||entry.privateMessage())return;
  String key=reactionKey(s,id,emoji);var action=reacting.get(key);
  if(action==null||action.session!=s){action=new ReactionAction(s,id,emoji,entry.ownReactions.contains(emoji));reacting.put(key,action);}
  action.wanted=!entry.ownReactions.contains(emoji);action.expires=System.currentTimeMillis()+15000;
  MinecraftChatRenderer.anchorScroll();ChatTimeline.LIVE.reaction(id,emoji,action.wanted);
  schedule(action);
 }
 private static void schedule(ReactionAction action){
  if(action.flight)return;action.flight=true;
  CompletableFuture.delayedExecutor(150,TimeUnit.MILLISECONDS).execute(()->Minecraft.getInstance().execute(()->submit(action)));
 }
 private static void submit(ReactionAction action){
  Minecraft mc=Minecraft.getInstance();Session s=action.session;
  if(!live(s,mc)){reacting.remove(reactionKey(s,action.id,action.emoji),action);action.flight=false;return;}
  boolean requested=action.wanted;
  if(requested==action.confirmed){action.flight=false;return;}
  long wait=nextReactionSend-System.currentTimeMillis();
  if(wait>0){CompletableFuture.delayedExecutor(wait,TimeUnit.MILLISECONDS).execute(()->mc.execute(()->submit(action)));return;}
  nextReactionSend=System.currentTimeMillis()+650;
  CompletableFuture.runAsync(()->{
   JsonObject result=null;boolean throttled=false;
   try{
    var data=new JsonObject();data.addProperty("id",action.id);data.addProperty("emoji",action.emoji);data.addProperty("active",requested);
    var response=send(s,"react",data);if(response.statusCode()==401)s.token="";
    throttled=response.statusCode()==429;
    if(response.statusCode()==200)result=JsonParser.parseString(response.body()).getAsJsonObject();
   }catch(Exception ignored){}
   JsonObject answer=result;boolean retryLater=throttled;
   mc.execute(()->{
    action.flight=false;if(!live(s,mc))return;
    if(answer!=null){
     var own=new HashSet<String>();for(var value:answer.getAsJsonArray("own_reactions"))own.add(value.getAsString());
     var counts=new TreeMap<String,Integer>();for(var item:answer.getAsJsonObject("reactions").entrySet())counts.put(item.getKey(),item.getValue().getAsInt());
     action.confirmed=own.contains(action.emoji);action.expires=System.currentTimeMillis()+15000;
     var entry=ChatTimeline.LIVE.find(action.id);if(entry!=null){ChatTimeline.LIVE.update(action.id,"","",entry.replyTo,counts);ChatTimeline.LIVE.own(action.id,own);overlay(s,action.id,own,false);}
     if(action.wanted!=action.confirmed)schedule(action);
    }else if(retryLater){nextReactionSend=Math.max(nextReactionSend,System.currentTimeMillis()+1500);schedule(action);}
    else if(action.wanted!=requested){schedule(action);}
    else{
     ChatTimeline.LIVE.reaction(action.id,action.emoji,action.confirmed);reacting.remove(reactionKey(s,action.id,action.emoji),action);
     mc.gui.getChat().addMessage(net.minecraft.network.chat.Component.translatable("wavechat.reaction.failed").withStyle(net.minecraft.ChatFormatting.GRAY));
    }
   });
  });
 }
 private static String text(JsonObject o,String key){return o.has(key)&&!o.get(key).isJsonNull()?o.get(key).getAsString():"";}
 private static HttpResponse<String> send(Session s,String endpoint,JsonObject data)throws Exception{
  var request=HttpRequest.newBuilder(URI.create((s.base.endsWith("/")?s.base:s.base+"/")+"chat/"+endpoint))
   .timeout(Duration.ofSeconds(20)).header("X-WaveChat-Session",s.token);
  if(data==null)request.GET();else request.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(data.toString()));
  return WaveHttp.send(request.build(),HttpResponse.BodyHandlers.ofString());
 }
}
