import java.nio.file.*;
import java.util.Arrays;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.launch.knot.Knot;

/** Apply the real server-side admission mixin without starting Minecraft. */
public final class ServerMixinCheck {
 public static void main(String[] args)throws Exception {
  String version=args.length==0?"1.21":args[0];
  Path scratch=Files.createTempDirectory("wavechat-server-mixins-");
  System.setProperty("fabric.development","true");System.setProperty("fabric.gameVersion",version);
  var knot=new Knot(EnvType.SERVER);
  var loader=knot.init(new String[]{"--gameDir",scratch.toString(),"--version",version});
  var target=Class.forName("net.minecraft.server.network.ServerGamePacketListenerImpl",false,loader);
  if(Arrays.stream(target.getDeclaredMethods()).noneMatch(m->m.getName().contains("awaitLink")))
   throw new AssertionError("required-link packet gate was not applied");
  Class.forName("xyz.w4ve.wavemotes.server.RequiredLink",false,loader).getDeclaredMethods();
  System.out.println("PASS actual dedicated-server mixin transformation "+version+"; no server main, world or network");
 }
}
