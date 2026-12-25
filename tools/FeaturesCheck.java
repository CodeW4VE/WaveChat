import xyz.w4ve.wavemotes.client.chat.*;
import xyz.w4ve.wavemotes.client.dm.*;
import xyz.w4ve.wavemotes.client.update.*;
import xyz.w4ve.wavemotes.client.*;
import net.minecraft.client.GuiMessage;
import net.minecraft.network.chat.Component;
import java.util.*;
public final class FeaturesCheck {
 public static void main(String[] args)throws Exception{
  ChatRendererCheck.main(new String[0]);
  long now=1_000_000_000L;
  require(MinecraftChatRenderer.entrance(now,now)==0,"entrance starts at zero");
  require(MinecraftChatRenderer.entrance(now,now+240_000_000L)==1,"entrance ends in 240ms");
  float middle=MinecraftChatRenderer.entrance(now,now+120_000_000L);require(middle>0.5&&middle<1,"ease out curve");
  var message=new DirectMessages.Message(42,"a".repeat(32),"Alice","b".repeat(32),"Bob","<Spoof> private",0);
  var privateText=WhisperCommands.displayed(message,"b".repeat(32));
  require("wc:private:42".equals(privateText.getStyle().getInsertion()),"private marker survives formatting");
  var timeline=new ChatTimeline();timeline.add(new GuiMessage(1,privateText,null,null),privateText);
  timeline.update("123","Spoof","private","",Map.of("heart",1));
  require(timeline.find("123")==null,"public metadata cannot bind a private message");
  var raw=Component.literal("<Alice> before");timeline.add(new GuiMessage(2,raw,null,null),raw);
  timeline.update("124","Alice","before","",Map.of());
  var cfg=WaveMotesConfig.get();cfg.chatMediaEnabled=false;
  long arrived=timeline.find("124").introducedAt;
  timeline.update("124","Alice","after","",Map.of("heart",2),true);
  require(timeline.find("124").raw.getString().equals("<Alice> after"),"Discord edit updates existing message");
  require(timeline.entries().size()==2&&timeline.find("124").introducedAt==arrived,"edit keeps position and arrival time");
  var json=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/assets/wavechat/patch-notes.json"));
  // Compare with the file itself: the notes change every release, the language rule does not.
  var notes=com.google.gson.JsonParser.parseString(json).getAsJsonObject();
  String es=notes.getAsJsonArray("es").get(0).getAsString(), en=notes.getAsJsonArray("en").get(0).getAsString();
  require(!es.equals(en),"Spanish and English notes differ");
  require(PatchNotes.lines(json,"es_es").getFirst().equals(es),"Spanish release notes");
  require(PatchNotes.lines(json,"en_us").getFirst().equals(en),"English release notes");
  System.out.println("PASS: easing, private message isolation, Discord edits and localized patch notes");
 }
 static void require(boolean ok,String label){if(!ok)throw new AssertionError(label);}
}
