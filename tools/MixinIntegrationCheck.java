import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.launch.knot.Knot;

/** Initialize Fabric's actual transformer, without launching Minecraft.main. */
public final class MixinIntegrationCheck {
 public static void main(String[] args)throws Exception {
  Path scratch=Files.createTempDirectory(Path.of("..").toAbsolutePath().normalize(),"mixin-check-");
  System.setProperty("fabric.development","true");
  System.setProperty("fabric.gameVersion","1.21");
  System.setProperty("java.awt.headless","true");
  var knot=new Knot(EnvType.CLIENT);
  var loader=knot.init(new String[]{"--gameDir",scratch.toString(),"--version","1.21"});
  var chat=Class.forName("net.minecraft.client.gui.components.ChatComponent",false,loader);
  var accessor=Class.forName("xyz.w4ve.wavemotes.client.mixin.ChatComponentAccessor",false,loader);
  if(!accessor.isAssignableFrom(chat))throw new AssertionError("chat accessor mixin not applied");
  if(Arrays.stream(chat.getDeclaredMethods()).noneMatch(m->m.getName().contains("rememberMessage")))
   throw new AssertionError("message-history injection missing");
  if(Arrays.stream(chat.getDeclaredMethods()).noneMatch(m->m.getName().contains("pumpUploads")))
   throw new AssertionError("render injection missing");
  var screen=Class.forName("net.minecraft.client.gui.screens.ChatScreen",false,loader);
  var host=Class.forName("xyz.w4ve.wavemotes.client.chat.ChatDraftHost",false,loader);
  if(!host.isAssignableFrom(screen))throw new AssertionError("reply draft mixin not applied");
  Class.forName("net.minecraft.client.gui.screens.Screen",false,loader).getDeclaredMethods();
  Class.forName("net.minecraft.server.network.ServerGamePacketListenerImpl",false,loader).getDeclaredMethods();
  if(args.length>0){
   knot.addToClassPath(Path.of(args[0]).toAbsolutePath().normalize());
   Class.forName("ChatMixinBehaviorCheck",true,loader).getMethod("main",String[].class)
    .invoke(null,(Object)new String[0]);
   Class.forName("NativeAdoptionCheck",true,loader).getMethod("main",String[].class)
    .invoke(null,(Object)new String[0]);
   Class.forName("RequiredLinkBehaviorCheck",true,loader).getMethod("main",String[].class)
    .invoke(null,(Object)new String[0]);
  }
  System.out.println("PASS: actual Fabric/Mixin transformation of ChatComponent, ChatScreen and Screen; no game main/window/audio");
 }
}
