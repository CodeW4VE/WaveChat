import com.google.gson.JsonParser;
import net.minecraft.network.chat.contents.TranslatableContents;
import xyz.w4ve.wavemotes.client.music.JamActivity;

/** 5.0: "Sandwich moved to 1:20" is said once, never to Sandwich, and nothing from before joining. */
public class JamActivityCheck {
 public static void main(String[] args){
  JamActivity.reset();
  require(JamActivity.take("r1",did(5,"Hugo","track","Old song",0),"TVTvirus")==null,"joining a room replays nothing");
  var c=JamActivity.take("r1",did(6,"Sandwich","seek","Song",80.4),"TVTvirus");
  require(c!=null,"a change by somebody else is news");
  var t=(TranslatableContents)c.getContents();
  require(t.getKey().equals("wavechat.jam.did.seek"),"key per action");
  require(t.getArgs()[0].equals("Sandwich")&&t.getArgs()[2].equals("1:20"),"who and where");
  require(JamActivity.take("r1",did(6,"Sandwich","seek","Song",80.4),"TVTvirus")==null,"the same change arriving again is not news");
  require(JamActivity.take("r1",did(7,"tvtvirus","track","Mine",0),"TVTvirus")==null,"never told about your own change");
  require(JamActivity.take("r1",did(8,"Hugo","pause","Song",90),"TVTvirus")!=null,"pause after your own change still shows");
  require(JamActivity.take("r1",did(9,"Hugo","explode","Song",0),"TVTvirus")==null,"unknown action ignored");
  require(JamActivity.take("r2",did(3,"Hugo","track","X",0),"TVTvirus")==null,"moving room starts over");
  require(JamActivity.take("r2",did(4,"Hugo","resume","X",0),"TVTvirus")!=null,"and then follows the new room");
  System.out.println("PASS: jam activity once, never your own, nothing from before joining");
 }
 static com.google.gson.JsonObject did(int seq,String who,String what,String title,double at){
  return JsonParser.parseString("{\"seq\":"+seq+",\"who\":\""+who+"\",\"what\":\""+what+"\",\"title\":\""+title+"\",\"at\":"+at+"}").getAsJsonObject();
 }
 static void require(boolean ok,String label){if(!ok)throw new AssertionError(label);}
}
