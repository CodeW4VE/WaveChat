import java.nio.file.*;
import java.util.*;
import net.minecraft.client.*;
import xyz.w4ve.wavemotes.client.dm.DirectMessages;

/** Uses the real cache loader with two relays that reuse message IDs. */
public final class DmCacheCheck {
 public static void main(String[] args)throws Exception {
  ChatRendererCheck.main(new String[0]);
  var mc=Minecraft.getInstance();var uuid=UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
  ChatRendererCheck.set(mc,Minecraft.class,"user",new User("Alice",uuid,"local-fixture",Optional.empty(),Optional.empty(),User.Type.MSA));
  var type=DirectMessages.class;
  var relay=type.getDeclaredField("relay");relay.setAccessible(true);relay.set(null,"https://relay-one.test/upload");
  var messages=type.getDeclaredField("MESSAGES");messages.setAccessible(true);var map=(Map<?,?>)messages.get(null);map.clear();
  var pathMethod=type.getDeclaredMethod("cachePath");pathMethod.setAccessible(true);Path cache=(Path)pathMethod.invoke(null);Files.createDirectories(cache.getParent());
  var load=type.getDeclaredMethod("loadCache");load.setAccessible(true);
  String record="{\"selfUuid\":\""+"a".repeat(32)+"\",\"cursor\":99,\"messages\":[{\"id\":99,\"senderUuid\":\""+"a".repeat(32)+"\",\"senderName\":\"Alice\",\"recipientUuid\":\""+"b".repeat(32)+"\",\"recipientName\":\"Bob\",\"body\":\"from another relay\",\"created\":1}]}";
  Files.writeString(cache,record.substring(0,record.length()-1)+",\"relay\":\"https://relay-two.test/upload\"}");
  load.invoke(null);require(map.isEmpty(),"foreign relay history is rejected");
  require(Files.exists(cache.resolveSibling(cache.getFileName()+".before-relay-fix")),"rejected cache is preserved");
  Files.writeString(cache,record);load.invoke(null);require(map.isEmpty(),"unscoped hashed cache is rejected");
  Files.writeString(cache,record.replace("99","1").substring(0,record.replace("99","1").length()-1)+",\"relay\":\"https://relay-one.test/upload\"}");
  load.invoke(null);var conversation=DirectMessages.conversation("b".repeat(32));
  require(conversation.size()==1&&conversation.getLast().id()==1,"fresh low-ID message remains the newest in its own relay");
  System.out.println("PASS: real private cache isolation, preserved backup and newest message order");
 }
 static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
}
