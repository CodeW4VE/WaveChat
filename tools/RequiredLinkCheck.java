import com.google.gson.JsonObject;
import java.nio.file.*;
import java.util.*;
import xyz.w4ve.wavemotes.server.*;

public final class RequiredLinkCheck {
 static JsonObject json(String value){return com.google.gson.JsonParser.parseString(value).getAsJsonObject();}
 static void require(boolean ok,String reason){if(!ok)throw new AssertionError(reason);}
 public static void main(String[] args)throws Exception {
  var directory=Files.createTempDirectory("required-link-check-");
  var config=ServerConfig.load(directory);
  require(!config.requireLink(),"gate must default OFF");
  RequiredLink.joined(null,config,null); // disabled means no player/network access
  Files.writeString(directory.resolve("wavechat-server.json"),"{\"require_link\":true,\"link_discord_url\":\"https://discord.gg/fixture\"}");
  config=ServerConfig.load(directory);require(config.requireLink(),"explicit setting ignored");
  var calls=new ArrayList<String>();
  RequiredLink.Transport unlinked=(url,token,body)->{
   calls.add(url.getPath());
   return switch(url.getPath()){
    case "/v2/chat/session" -> {require(body.get("proof").getAsString().equals("fixture-proof"),"proof lost");yield json("{\"token\":\"fixture-token\"}");}
    case "/v2/link/status" -> json("{\"linked\":false}");
    case "/v2/link/code" -> json("{\"code\":\"ABC-234\"}");
    default -> throw new AssertionError("unexpected route");
   };
  };
  var refused=RequiredLink.check("https://fixture.invalid","fixture-proof",unlinked);
  require(!refused.allowed()&&refused.code().equals("ABC-234"),"unlinked player admitted");
  String text=RequiredLink.message(refused.code(),config.linkDiscordUrl()).getString();
  require(text.contains("/link ABC-234")&&text.contains("https://discord.gg/fixture")&&text.contains("reconnect"),"kick lost code/place/next step");
  var allowed=RequiredLink.check("https://fixture.invalid","fixture-proof",(url,token,body)->{
   if(url.getPath().endsWith("session"))return json("{\"token\":\"fixture-token\"}");
   require(url.getPath().endsWith("status"),"linked player got a new code");return json("{\"linked\":true}");
  });
  require(allowed.allowed()&&allowed.code().isEmpty(),"linked player refused");
  for(String malformed:List.of("{}","{\"linked\":\"true\"}"))try{
   RequiredLink.check("https://fixture.invalid","proof",(url,token,body)->url.getPath().endsWith("session")?json("{\"token\":\"fixture\"}"):json(malformed));
   throw new AssertionError("malformed status admitted a player");
  }catch(IllegalArgumentException expected){}
  try{RequiredLink.check("https://fixture.invalid","proof",(url,token,body)->{throw new java.io.IOException("offline");});throw new AssertionError("outage admitted a player");}catch(java.io.IOException expected){}
  System.out.println("PASS require_link default off, explicit enable, linked/unlinked, kick code and destination, malformed status and outage");
 }
}
