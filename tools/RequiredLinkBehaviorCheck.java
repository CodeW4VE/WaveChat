import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import xyz.w4ve.wavemotes.server.RequiredLink;

/** Execute the real packet handlers after Fabric applies the common mixin. */
public final class RequiredLinkBehaviorCheck {
 public static void main(String[] args)throws Exception{
  var listener=ChatRendererCheck.allocate(ServerGamePacketListenerImpl.class);
  var player=ChatRendererCheck.allocate(ServerPlayer.class);
  ChatRendererCheck.set(listener,ServerGamePacketListenerImpl.class,"player",player);
  var field=RequiredLink.class.getDeclaredField("PENDING");field.setAccessible(true);
  var pending=(Map<ServerPlayer,Long>)field.get(null);pending.put(player,System.nanoTime());
  for(String name:List.of("handleMovePlayer","handleMoveVehicle","handlePlayerAction","handleUseItemOn","handleUseItem","handleInteract","handleContainerClick","handleSetCreativeModeSlot","handlePlayerCommand","handleChat","handleChatCommand","handleSignedChatCommand")){
   var method=Arrays.stream(ServerGamePacketListenerImpl.class.getDeclaredMethods()).filter(m->m.getName().equals(name)&&m.getParameterCount()==1).findFirst().orElseThrow();
   method.invoke(listener,new Object[]{null}); // ungated handlers dereference this packet
  }
  RequiredLink.left(player);
  if(RequiredLink.pending(player))throw new AssertionError("disconnect retained gate");
  System.out.println("PASS actual transformed packet handlers block pending movement and world interactions; gate clears on disconnect");
 }
}
