import xyz.w4ve.wavemotes.client.chat.ChatTimeline;
import xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer;
import xyz.w4ve.wavemotes.client.reply.ChatReply;
import xyz.w4ve.wavemotes.client.reply.ChatEdit;
import xyz.w4ve.wavemotes.client.reply.ReplyBar;
import net.minecraft.client.GuiMessage;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import java.util.Map;

public final class ChatTimelineCheck {
 public static void main(String[] args)throws Exception{
  // The edited path reads WaveMotesConfig, which needs a config dir: a scratch one.
  var scratch=java.nio.file.Files.createTempDirectory("timeline-check-");
  var loader=net.fabricmc.loader.impl.FabricLoaderImpl.INSTANCE;
  for(String field:new String[]{"configDir","gameDir"}){
   var f=loader.getClass().getDeclaredField(field);f.setAccessible(true);f.set(loader,scratch);
  }
  net.minecraft.SharedConstants.tryDetectVersion();
  Bootstrap.bootStrap();
  ChatReply.quote("Alice: example").getVisualOrderText().accept((index,style,cp)->{
   if(cp==0x21AA){
    require(style.getFont().equals(net.minecraft.resources.ResourceLocation.withDefaultNamespace("uniform")),"reply arrow uses text font rather than emoji art");
    require(style.getColor().getValue()==0xAAAAAA,"reply arrow remains gray");
   }
   return true;
  });
  var history=new ChatTimeline();
  var raw=Component.literal("<TVTvirus> hola");
  history.add(new GuiMessage(10,raw,null,null),raw);
  history.add(new GuiMessage(11,raw,null,null),raw);
  history.update("100","TVTvirus","hola","",Map.of());
  history.update("101","TVTvirus","hola","100",Map.of("heart",2));
  require(history.entries().get(1).id.equals("100"),"first equal message bound first");
  require(history.entries().get(0).id.equals("101"),"second equal message has its own id");
  require(history.entries().get(0).visible().getString().endsWith("heart 2"),"reaction on selected message");
  history.update("101","TVTvirus","hola","100",Map.of());
  require(!history.find("101").visible().getString().contains("heart"),"reaction removed");
  history.update("101","TVTvirus","hola","100",Map.of("\uE000",2,"\uE001",3,"♥",1));
  var beforeKeys=java.util.List.copyOf(history.find("101").reactionKeys());
  history.reaction("101","\uE001",true);
  require(java.util.List.copyOf(history.find("101").reactionKeys()).equals(beforeKeys),"clicked chip cannot move beneath pointer");
  history.reaction("101","\uE001",false);
  var reactionLine=history.find("101").visible();
  require(reactionLine.getString().contains("\uE000 2")&&reactionLine.getString().contains("\uE001 3"),"internal static and animated glyphs retain counts");
  reactionLine.getVisualOrderText().accept((index,style,cp)->{
   if(cp==0xE000||cp==0xE001)require(style.getColor().getValue()==0xFFFFFF,"internal texture is not tinted gray");
   if(cp=='2'||cp=='3')require(style.getColor().getValue()==0xAAAAAA,"reaction count stays discreet gray");
   return true;
  });
  var early=new ChatTimeline();
  early.update("102","Hugo","hey","",Map.of("heart",1));
  var hugo=Component.literal("[dc] <Hugo> hey");
  early.own("102",java.util.Set.of("heart"));
  early.add(new GuiMessage(20,hugo,null,null),hugo);
  require(early.find("102")!=null,"metadata may arrive before vanilla delivery");
  require(early.find("102").ownReactions.contains("heart"),"own reaction arriving before message is retained");
  early.reaction("102","heart",false);
  require(!early.find("102").ownReactions.contains("heart")&&early.find("102").reactions.getOrDefault("heart",0)==0,"removal responds immediately");
  require(early.find("102").reactionKeys().contains("heart"),"last removed chip remains available to re-add");
  early.reaction("102","heart",true);early.reaction("102","heart",false);early.reaction("102","heart",true);
  require(early.find("102").ownReactions.contains("heart")&&early.find("102").reactions.get("heart")==1,"rapid toggles preserve final intent and count");
  var notice=Component.literal("<TVTvirus> [wce:"+ChatEdit.fingerprint("hola")+"] "+ChatEdit.MARK+"changed");
  history.add(new GuiMessage(30,Component.literal("<TVTvirus> changed"),null,null),notice);
  require(history.entries().size()==2 && history.find("101").message.addedTime()==11,"editing keeps position and message id");
  require(ChatReply.decorate(Component.literal("[dc] <Hugo> ↪ TVTvirus: «hola» hey")).getString().equals("↪ TVTvirus: hola\n[dc] <Hugo> hey"),"Discord quote above normal Minecraft message");
  var styled=Component.literal("[dc] ").withStyle(net.minecraft.ChatFormatting.GRAY)
   .append(Component.literal("<Hugo> ↪ TVTvirus: hola | reply").withStyle(net.minecraft.ChatFormatting.WHITE));
  require(ChatReply.decorate(styled).getString().equals("↪ TVTvirus: hola\n[dc] <Hugo> reply"),"quote spans styled bridge components");
  require(ChatReply.wireBodyOf(ChatReply.decorate(styled).getString()).equals("↪ TVTvirus: hola | reply"),"new quote layout round-trips for edits");
  var markdown=Component.literal("<Hugo> bold");
  early.add(new GuiMessage(21,markdown,null,null),markdown);
  early.update("103","Hugo","**bold**","",Map.of());
  require(early.find("103")!=null,"server markdown does not lose message identity");
  xyz.w4ve.wavemotes.client.EmoteCatalog.mergeDynamic(Map.of("fixture_emote",0xE001));
  var glyph=Component.literal("<Hugo> \uE001");
  early.add(new GuiMessage(22,glyph,null,null),glyph);
  early.update("104","Hugo",":fixture_emote:","",Map.of());
  require(early.find("104")!=null,"server glyph and emote shortcode share identity");
  xyz.w4ve.wavemotes.client.EmoteCatalog.load();
  var nativeEyes=Component.literal("<Hugo> \uD83D\uDC40");
  early.add(new GuiMessage(23,nativeEyes,null,null),nativeEyes);
  early.update("105","Hugo",":eyes:","",Map.of());
  require(early.find("105")!=null,"native eyes and server shortcode share identity");
  var customEyes=Component.literal("<Hugo> \uE004");
  early.add(new GuiMessage(24,customEyes,null,null),customEyes);
  early.update("106","Hugo",":EyEs:","",Map.of());
  require(early.find("106")!=null,"custom eyes retain separate message identity");
  var reply=new ReplyBar("Hugo","hey");
  require(reply.nonce("hello").equals(reply.nonce("hello"))&&!reply.nonce("hello").equals(reply.nonce("different")),"retry nonce stable for same draft only");
  require(MinecraftChatRenderer.fade(0)==1&&MinecraftChatRenderer.fade(200)==0,"vanilla fade boundary");
  // 7-dic: a reply came back from the Discord bridge flagged as edited and the
  // line was rebuilt as plain text, so <TVTvirus> lost its team red.
  xyz.w4ve.wavemotes.client.WaveMotesConfig.get().chatMediaEnabled=false;
  var teamed=new ChatTimeline();
  var red=Component.literal("<").append(Component.literal("TVTvirus").withStyle(net.minecraft.ChatFormatting.RED))
   .append("> ↪ MySandwich7727: plus the last pair i had | make snese");
  teamed.add(new GuiMessage(40,red,null,null),red);
  teamed.update("200","TVTvirus","↪ MySandwich7727: plus the last pair i had | make snese","",Map.of());
  teamed.update("200","TVTvirus","↪ MySandwich7727: plus the last pair i had for 2 years was | make snese","",Map.of(),true);
  var rebuilt=teamed.find("200");
  require(rebuilt!=null&&rebuilt.raw.getString().endsWith("| make snese"),"bridge edit applied to the reply");
  require(colorOf(rebuilt.raw,"TVTvirus")==0xFF5555,"bridge edit keeps the team colour of the name");
  require(colorOf(rebuilt.message.content(),"TVTvirus")==0xFF5555,"drawn reply keeps the team colour of the name");
  teamed.add(new GuiMessage(41,Component.literal("<TVTvirus> changed"),null,null),
   Component.literal("<TVTvirus> [wce:"+ChatEdit.fingerprint("↪ MySandwich7727: plus the last pair i had for 2 years was | make snese")+"] "+ChatEdit.MARK+"make sense"));
  require(colorOf(teamed.find("200").raw,"TVTvirus")==0xFF5555,"in-game edit keeps the team colour of the name");
  history.clear();require(history.entries().isEmpty(),"clear own history");
  // 5.0: a reply is drawn as soon as it is sent and the real line takes its place.
  var fast=new ChatTimeline();
  fast.add(new GuiMessage(1,Component.literal("<Hugo> make sense"),null,null),Component.literal("<Hugo> make sense"));
  var shown=fast.pendingReply(2,"TVTvirus","Hugo","make sense","it does");
  require(fast.entries().size()==2&&fast.entries().get(0)==shown&&shown.pending(),"pending reply shows at once");
  require(shown.raw.getString().contains("it does")&&shown.message.content().getString().contains("Hugo"),"pending reply carries quote and body");
  var echo=Component.literal("<TVTvirus> "+xyz.w4ve.wavemotes.client.reply.ChatReply.compose("Hugo","make sense","it does"));
  fast.add(new GuiMessage(3,xyz.w4ve.wavemotes.client.reply.ChatReply.decorate(echo),null,null),echo);
  require(fast.entries().size()==2&&fast.entries().stream().noneMatch(e->e.pending()),"the real line replaces the early one, no duplicate");
  var other=fast.pendingReply(4,"TVTvirus","Hugo","make sense","with :joy: inside");
  var echo2=Component.literal("<TVTvirus> "+xyz.w4ve.wavemotes.client.reply.ChatReply.compose("Hugo","make sense","with \uE000 inside"));
  fast.add(new GuiMessage(5,echo2,null,null),echo2);
  require(fast.entries().stream().noneMatch(e->e.pending()),"emote drawn differently still settles the oldest pending reply");
  fast.add(new GuiMessage(6,Component.literal("<TVTvirus> plain chat"),null,null),Component.literal("<TVTvirus> plain chat"));
  var failed=fast.pendingReply(7,"TVTvirus","Hugo","make sense","lost");
  fast.add(new GuiMessage(8,Component.literal("<TVTvirus> not a reply"),null,null),Component.literal("<TVTvirus> not a reply"));
  require(failed.pending()&&fast.entries().contains(failed),"a normal message does not settle a pending reply");
  fast.dropPending(failed);
  require(!fast.entries().contains(failed),"failed send removes the early copy");
  // The early copy keeps the team colour: from the player's last line, or from their team name.
  var teamLine=new ChatTimeline();
  var redLine=Component.literal("<").append(Component.literal("TVTvirus").withStyle(net.minecraft.ChatFormatting.RED)).append("> hi");
  teamLine.add(new GuiMessage(1,redLine,null,null),redLine);
  var hugoLine=Component.literal("<Hugo> make sense");
  teamLine.add(new GuiMessage(2,hugoLine,null,null),hugoLine);
  var tinted=teamLine.pendingReply(3,"TVTvirus",null,"Hugo","make sense","yes");
  require(colorOf(tinted.raw,"TVTvirus")==0xFF5555,"early reply keeps the team colour of the last line");
  require(colorOf(tinted.message.content(),"TVTvirus")==0xFF5555,"and so does the drawn early reply");
  require(tinted.raw.getString().endsWith("yes")&&!tinted.raw.getString().contains("hi"),"only the prefix is borrowed");
  var fresh=new ChatTimeline();
  var mine=fresh.pendingReply(1,"TVTvirus",Component.literal("TVTvirus").withStyle(net.minecraft.ChatFormatting.RED),"Hugo","make sense","yes");
  require(colorOf(mine.raw,"TVTvirus")==0xFF5555,"nothing written yet: the team name is used");
  // The early copy gets the look a line gets on arrival: an emote keeps the emoji font.
  var forced=xyz.w4ve.wavemotes.client.EmojiFont.class.getDeclaredField("forced");forced.setAccessible(true);forced.set(null,Boolean.TRUE);
  var withEmote=new ChatTimeline().pendingReply(1,"TVTvirus",null,"Hugo","make sense","lol \uE000",xyz.w4ve.wavemotes.client.chat.EarlyLook::of);
  var fonts=new java.util.ArrayList<String>();
  withEmote.message.content().visit((style,text)->{if(text.indexOf('\uE000')>=0)fonts.add(String.valueOf(style.getFont()));return java.util.Optional.empty();},net.minecraft.network.chat.Style.EMPTY);
  require(fonts.size()==1&&fonts.get(0).startsWith("wavechat:"),"emote in an early reply is drawn in WaveChat's emoji font "+fonts);
  require(withEmote.message.content().getString().contains("Hugo"),"and the quote is still there");
  forced.set(null,null);
  System.out.println("PASS: repeated messages, reorder, reactions, edits, replies, draft retries, fade");
 }
 /** Colour of the first character of `word` inside `text`, or -1. */
 static int colorOf(Component text,String word){
  int at=text.getString().indexOf(word);if(at<0)return -1;
  int[] seen={0},color={-1};
  text.visit((style,part)->{
   if(color[0]<0&&at>=seen[0]&&at<seen[0]+part.length())color[0]=style.getColor()==null?0xFFFFFF:style.getColor().getValue();
   seen[0]+=part.length();return java.util.Optional.empty();
  },net.minecraft.network.chat.Style.EMPTY);
  return color[0];
 }
 static void require(boolean ok,String label){if(!ok)throw new AssertionError(label);}
}
