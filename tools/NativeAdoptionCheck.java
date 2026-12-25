import java.util.*;
import com.google.gson.JsonObject;
import net.minecraft.client.GuiMessage;
import net.minecraft.network.chat.Component;
import xyz.w4ve.wavemotes.client.chat.*;
import xyz.w4ve.wavemotes.client.hub.NativeConnection;
import xyz.w4ve.wavemotes.server.*;

/** Runs inside the real transformed ChatMixinBehaviorCheck fixture. */
public final class NativeAdoptionCheck {
 static class SilentNarrator extends net.minecraft.client.GameNarrator {
  SilentNarrator(){super(null);}
  @Override public void sayChat(Component text){}
 }
 public static void main(String[] args)throws Exception {
  var mc=net.minecraft.client.Minecraft.getInstance();
  ChatRendererCheck.set(mc,mc.getClass(),"narrator",ChatRendererCheck.allocate(SilentNarrator.class));
  var fixture=ChatRendererCheck.allocate(ChatRendererCheck.ChatFixture.class);
  fixture.messages=new ArrayList<>();fixture.lines=new ArrayList<>();
  ChatRendererCheck.chat=fixture;
  var type=NativeConnection.class;
  var connection=new NativeConnection("{\"protocol\":2,\"proof\":\"w4ve1\",\"hub\":\"https://fixture.invalid\",\"community\":\"qa\",\"instance\":\"smp\"}",UUID.randomUUID());
  ChatRendererCheck.set(connection,type,"token","fixture-token-value");
  ChatRendererCheck.set(connection,type,"expires",System.currentTimeMillis()/1000+600);
  ChatRendererCheck.set(connection,type,"viewUpdated",System.currentTimeMillis());
  ChatRendererCheck.set(connection,type,"channelView",List.of(new NativeConnection.Channel("general","General",true,false)));
  var field=type.getDeclaredField("timeline");field.setAccessible(true);
  var timeline=(NativeTimeline)field.get(connection);
  var message=new NativeMessage("qa","m_"+"a".repeat(32),"general","minecraft:"+"b".repeat(32),"Alice","smp","same text","",1,1000,1,false,Map.of(),NativeProvenance.unattributed());
  JsonObject feed=new JsonObject();feed.addProperty("generation","fixture");feed.addProperty("cursor",0);feed.addProperty("reset",true);
  feed.add("events",new com.google.gson.JsonArray());var rows=new com.google.gson.JsonArray();var row=message.toJson();row.add("own_reactions",new com.google.gson.JsonArray());rows.add(row);feed.add("messages",rows);timeline.apply(feed);
  for(boolean hubFirst:List.of(true,false)) {
   NativeChatProjection.clear();fixture.messages.clear();
   var seat=new GuiMessage(4242,Component.literal("<Alice> same text"),null,null);
   if(hubFirst){NativeChatProjection.accept(connection,message);fixture.messages.addFirst(seat);}
   else fixture.messages.add(seat);
   NativeChatProjection.adopt(connection,message.id(),seat);
   NativeChatProjection.synchronize(connection);
   require(fixture.messages.size()==1,"duplicate for hubFirst="+hubFirst);
   // Whoever arrives first, the line drawn is the hub's, with the vanilla
   // line's identity: replies and image controls find it by its time.
   var shown=fixture.messages.getFirst();
   require(shown!=seat,"hub line not drawn for hubFirst="+hubFirst);
   require(shown.addedTime()==seat.addedTime(),"vanilla time lost for hubFirst="+hubFirst+": "+shown.addedTime());
   // View refresh must restore exactly the original seat, never two lines.
   ChatRendererCheck.set(connection,type,"viewUpdated",0L);NativeChatProjection.synchronize(connection);
   require(fixture.messages.size()==1&&fixture.messages.getFirst()==seat,"seat lost on refresh");
   ChatRendererCheck.set(connection,type,"viewUpdated",System.currentTimeMillis());NativeChatProjection.synchronize(connection);
   require(fixture.messages.size()==1,"refresh duplicated seat");
  }
  NativeChatProjection.clear();
  System.out.println("PASS native echo adoption before/after hub and view refresh");
 }
 static void require(boolean ok,String why){if(!ok)throw new AssertionError(why);}
}
