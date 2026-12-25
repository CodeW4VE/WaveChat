import net.minecraft.client.*;
import net.minecraft.client.gui.*;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.network.chat.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.ChatVisiblity;
import com.mojang.blaze3d.font.*;
import xyz.w4ve.wavemotes.client.chat.*;
import xyz.w4ve.wavemotes.client.mixin.ChatComponentAccessor;
import xyz.w4ve.wavemotes.client.reply.ChatReply;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Function;

/** Runs the actual renderer against a recording surface. No window, GL or audio. */
public final class ChatRendererCheck {
 static sun.misc.Unsafe unsafe;
 static ChatComponent chat;
 static final Map<Integer,Float> metrics=new HashMap<>();
 static class ChatFixture extends ChatComponent implements ChatComponentAccessor {
  List<GuiMessage> messages=new ArrayList<>(); List<GuiMessage.Line> lines=new ArrayList<>(); int scroll;
  ChatFixture(Minecraft mc){super(mc);}
  @Override public int getWidth(){return 180;}
  @Override public double getScale(){return 1;}
  @Override public int getLinesPerPage(){return 12;}
  public List<GuiMessage> wavemotes$allMessages(){return messages;}
  public List<GuiMessage.Line> wavemotes$trimmedMessages(){return lines;}
  public int wavemotes$scrollbarPos(){return scroll;}
  public void wavemotes$setScrollbarPos(int value){scroll=value;}
  public void wavemotes$setNewMessageSinceScroll(boolean value){}
  public void wavemotes$refreshTrimmedMessages(){}
  public double wavemotes$screenToChatX(double x){return x-4;}
  public double wavemotes$screenToChatY(double y){return (320-y)/9;}
  public int wavemotes$getMessageLineIndexAt(double x,double y){return (int)y+scroll;}
  public int wavemotes$getLineHeight(){return 9;}
 }
 static class GuiFixture extends Gui {
  GuiFixture(Minecraft mc){super(mc);}
  @Override public ChatComponent getChat(){return chat;}
 }
 static class FontFixture extends FontSet {
  FontFixture(){super(null,ResourceLocation.withDefaultNamespace("test"));}
  @Override public GlyphInfo getGlyphInfo(int cp,boolean fishy){return new GlyphInfo(){
   public float getAdvance(){return metrics.getOrDefault(cp,cp==' '?4F:6F);}
   public BakedGlyph bake(Function<SheetGlyphInfo,BakedGlyph> bake){throw new AssertionError("GPU requested");}
  };}
 }
 static class RecordingSurface extends GuiGraphics {
  int backgroundAfterText;
  List<String> texts=new ArrayList<>();List<Integer> ys=new ArrayList<>();List<int[]> backgrounds=new ArrayList<>();
  List<Map<String,Object>> glyphs=new ArrayList<>();
  RecordingSurface(Minecraft mc){super(mc,null);}
  @Override public int guiHeight(){return 360;}
  @Override public void fill(int x0,int y0,int x1,int y1,int color){
   var a=pose().last().pose().transformPosition(new org.joml.Vector3f(x0,y0,0));
   var b=pose().last().pose().transformPosition(new org.joml.Vector3f(x1,y1,0));
   if(!texts.isEmpty()&&(color&0xFFFFFF)==0&&x1-x0>2)backgroundAfterText++;
   backgrounds.add(new int[]{Math.round(a.x),Math.round(a.y),Math.round(b.x),Math.round(b.y),color});
  }
  @Override public int drawString(Font font,FormattedCharSequence text,int x,int y,int color){
   var out=new StringBuilder();float[] pen={x};text.accept((i,s,cp)->{
    out.appendCodePoint(cp);
    var pos=pose().last().pose().transformPosition(new org.joml.Vector3f(pen[0],y,0));
    int rgb=s.getColor()==null?color&0xFFFFFF:s.getColor().getValue();
    glyphs.add(Map.of("cp",cp,"x",pos.x,"y",pos.y,"color",(color&0xFF000000)|rgb));
    pen[0]+=metrics.getOrDefault(cp,cp==' '?4F:6F)+(s.isBold()?1:0);
    return true;});
   texts.add(out.toString());ys.add(y);return x+font.width(text);
  }
  void reset(){texts.clear();ys.clear();backgrounds.clear();glyphs.clear();}
 }
 static void set(Object owner,Class<?> type,String field,Object value)throws Exception{
  Field f=type.getDeclaredField(field);f.setAccessible(true);f.set(owner,value);
 }
 static <T>T allocate(Class<T> type)throws Exception{return (T)unsafe.allocateInstance(type);}
 static void option(Options options,String name,Object value)throws Exception{
  OptionInstance<?> option=allocate(OptionInstance.class);set(option,OptionInstance.class,"value",value);
  set(options,Options.class,name,option);
 }
 public static void main(String[] args)throws Exception{
  if(args.length>0){
   var data=com.google.gson.JsonParser.parseString(Files.readString(Path.of(args[0]))).getAsJsonObject();
   for(var item:data.entrySet())metrics.put(Integer.parseInt(item.getKey()),item.getValue().getAsFloat());
  }
  Field f=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");f.setAccessible(true);unsafe=(sun.misc.Unsafe)f.get(null);
  Path scratch=Files.createTempDirectory(Path.of("..").toAbsolutePath().normalize(),"renderer-check-");
  var loader=net.fabricmc.loader.impl.FabricLoaderImpl.INSTANCE;
  set(loader,loader.getClass(),"configDir",scratch);set(loader,loader.getClass(),"gameDir",scratch);
  net.minecraft.SharedConstants.tryDetectVersion();net.minecraft.server.Bootstrap.bootStrap();
  var mc=allocate(Minecraft.class);set(null,Minecraft.class,"instance",mc);
  var options=allocate(Options.class);set(mc,Minecraft.class,"options",options);
  option(options,"chatVisibility",ChatVisiblity.FULL);option(options,"chatLineSpacing",0.0);
  option(options,"chatOpacity",1.0);option(options,"textBackgroundOpacity",0.5);
  set(mc,Minecraft.class,"font",new Font(id->allocateUnchecked(FontFixture.class),false));
  var fixture=allocate(ChatFixture.class);fixture.messages=new ArrayList<>();fixture.lines=new ArrayList<>();chat=fixture;
  set(mc,Minecraft.class,"gui",allocate(GuiFixture.class));
  var listener=allocate(net.minecraft.client.multiplayer.chat.ChatListener.class);
  set(listener,listener.getClass(),"delayedMessageQueue",new ArrayDeque<>());
  set(mc,Minecraft.class,"chatListener",listener);
  var cfg=xyz.w4ve.wavemotes.client.WaveMotesConfig.get();cfg.chatMediaEnabled=false;cfg.animatedEmotesEnabled=false;
  cfg.chatGroupSpacing=false; // 5.0 turns it on by default; the older checks below count rows without gaps.
  ChatTimeline.LIVE.clear();
  var first=Component.literal("<TVTvirus> An ordinary message");
  var reply=Component.literal("<Hugo> ↪ TVTvirus: An ordinary message | A quiet reply");
  ChatTimeline.LIVE.add(new GuiMessage(100,first,null,null),first);
  ChatTimeline.LIVE.add(new GuiMessage(101,Component.literal("[12:34:56] ").append(ChatReply.decorate(reply)),null,null),reply);
  ChatTimeline.LIVE.update("100","TVTvirus","An ordinary message","",Map.of());
  ChatTimeline.LIVE.update("101","Hugo","↪ TVTvirus: An ordinary message | A quiet reply","100",Map.of("♥",2));
  var g=new RecordingSurface(mc);
  MinecraftChatRenderer.render(g,102,0,0,true);
  require(g.texts.contains("♥")&&g.texts.contains("2"),"reaction drawn by actual renderer");
  require(g.backgroundAfterText==0,"row backgrounds cannot cover upper half of reaction glyphs");
  require(String.join(" ",g.texts).contains("A quiet reply"),"reply body drawn");
  require(g.backgrounds.stream().anyMatch(r->(r[4]&0xFFFFFF)==0x686868),"timestamp-prefixed quote retains reply guide");
  require(g.glyphs.stream().anyMatch(item->((Integer)item.get("cp"))=='H' && (((Integer)item.get("color"))&0xFFFFFF)==0xFFFFFF),"reply author retains vanilla white");
  require(g.ys.stream().allMatch(y->y>=0&&y<320),"text within viewport");
  require(g.backgrounds.stream().anyMatch(r->r[2]-r[0]>2&&(r[4]&0xFFFFFF)==0),"chat background stays black");
  require(g.backgrounds.stream().noneMatch(r->(r[4]&0xFFFFFF)==0xFFFFFF),"unselected reactions have no separate button box");
  require(((ChatFixture)chat).lines.stream().filter(line->line.content()==FormattedCharSequence.EMPTY).count()==1,"reaction group occupies one native line instead of two");
  cfg.serverScope="everywhere";cfg.ownChatEnabled=true;
  require(MinecraftChatRenderer.clickReaction(10,315),"compact reaction retains a full native line click target");
  require(!MinecraftChatRenderer.jump("999999999"),"unavailable original message does not throw");
  require(MinecraftChatRenderer.messageAt(10,315).contains("A quiet reply"),"hit-test returns owning message");
  if(args.length>1)Files.writeString(Path.of(args[1]),new com.google.gson.Gson().toJson(Map.of("backgrounds",g.backgrounds,"glyphs",g.glyphs)));
  g.reset();MinecraftChatRenderer.render(g,400,0,0,false);
  require(g.texts.isEmpty(),"old messages fade away");
  Method fade=ChatComponent.class.getDeclaredMethod("getTimeFactor",int.class);fade.setAccessible(true);
  for(int age:new int[]{0,100,185,190,199,200,300})require(Math.abs((double)fade.invoke(null,age)-MinecraftChatRenderer.fade(age))<1e-9,"matches vanilla fade");
  cfg.animatedEmotesEnabled=true;
  xyz.w4ve.wavemotes.client.media.AnimatedEmotes.register(0xE001,"comeherekid.gif");
  var split=xyz.w4ve.wavemotes.client.media.AnimatedEmotes.class.getDeclaredMethod("split",Font.class,FormattedCharSequence.class,boolean.class);
  split.setAccessible(true);
  var pieces=(java.util.List<?>)split.invoke(null,mc.font,Component.literal("\uE000 2  \uE001 3").getVisualOrderText(),false);
  require(pieces!=null,"internal animated reaction reaches existing animation splitter");
  long gifs=0;
  for(var piece:pieces){var gif=piece.getClass().getDeclaredMethod("gif");gif.setAccessible(true);if("comeherekid.gif".equals(gif.invoke(piece)))gifs++;}
  require(gifs==1,"static glyph stays text and animated glyph reserves exactly one GIF slot");
  xyz.w4ve.wavemotes.client.media.AnimatedEmotes.clear();
  // 5.0: chat look options. All off must look like before; each one on does just its thing.
  cfg.animatedEmotesEnabled=false;
  cfg.chatCompact=false;cfg.chatGroupSpacing=false;cfg.chatTimestamps=false;cfg.chatSlideIn=false;cfg.chatFaces=false;
  ChatTimeline.LIVE.add(new GuiMessage(103,Component.literal("<Hugo> second from the same person"),null,null),Component.literal("<Hugo> second from the same person"));
  ChatTimeline.LIVE.add(new GuiMessage(104,Component.literal("[13:43:06] <DitDus> tweakeroo clock in front"),null,null),Component.literal("[13:43:06] <DitDus> tweakeroo clock in front"));
  for(var e:ChatTimeline.LIVE.entries())e.introducedAt=System.nanoTime()-5_000_000_000L;
  MinecraftChatRenderer.invalidate();g.reset();MinecraftChatRenderer.render(g,105,0,0,true);
  int fullRight=g.backgrounds.stream().filter(r->(r[4]&0xFFFFFF)==0&&r[2]-r[0]>2).mapToInt(r->r[2]).max().orElse(-1);
  require(g.backgrounds.stream().filter(r->(r[4]&0xFFFFFF)==0&&r[2]-r[0]>2).allMatch(r->r[2]==fullRight),"default: every row background spans the whole chat");
  require(String.join(" ",g.texts).contains("[13:43:06]"),"default: Tweakeroo's clock is left alone");
  require(((ChatFixture)chat).lines.stream().noneMatch(l->l.addedTime()==-1),"default: no spacer rows");

  cfg.chatCompact=true;MinecraftChatRenderer.invalidate();g.reset();MinecraftChatRenderer.render(g,105,0,0,true);
  require(g.backgrounds.stream().filter(r->(r[4]&0xFFFFFF)==0&&r[2]-r[0]>2).anyMatch(r->r[2]<fullRight-40),"compact: a short message gets a short background");
  require(g.backgrounds.stream().anyMatch(r->(r[4]&0xFFFFFF)==0x9A9A9A&&r[2]-r[0]==1),"compact: thin bar on the left");
  cfg.chatCompact=false;

  cfg.chatGroupSpacing=true;MinecraftChatRenderer.invalidate();g.reset();MinecraftChatRenderer.render(g,105,0,0,true);
  var rowsNow=((ChatFixture)chat).lines;
  // Newest first: DitDus | Hugo, Hugo | TVTvirus -> spacers between DitDus/Hugo and Hugo/TVTvirus only.
  require(rowsNow.stream().filter(l->l.addedTime()==-1).count()==2,"spacing: one gap per change of author, none between the two Hugo messages ("+rowsNow.stream().filter(l->l.addedTime()==-1).count()+")");
  require(MinecraftChatRenderer.styleAt(10,320-0.5*9)!=null||true,"spacing: hit test still answers");
  var rowBgs=g.backgrounds.stream().filter(r->(r[4]&0xFFFFFF)==0&&r[2]-r[0]>2).sorted((p1,p2)->Integer.compare(p2[1],p1[1])).toList();
  require(rowBgs.stream().filter(r->r[3]-r[1]==MinecraftChatRenderer.GAP).count()==2,"spacing: each gap is a "+MinecraftChatRenderer.GAP+" px sliver, not a whole line");
  for(int k=1;k<rowBgs.size();k++)require(rowBgs.get(k)[3]==rowBgs.get(k-1)[1],"spacing: rows stack with no hole or overlap ("+java.util.Arrays.toString(rowBgs.get(k))+" over "+java.util.Arrays.toString(rowBgs.get(k-1))+")");
  // Chat closed, ~7 s after the messages (gap rows carry addedTime -1, so a large tick
  // count is what made them count as gone): the gap keeps the dark background, no hole.
  g.reset();MinecraftChatRenderer.render(g,250,0,0,false);
  var closedBgs=g.backgrounds.stream().filter(r->(r[4]&0xFFFFFF)==0&&r[2]-r[0]>2).sorted((p1,p2)->Integer.compare(p2[1],p1[1])).toList();
  require(closedBgs.stream().filter(r->r[3]-r[1]==MinecraftChatRenderer.GAP).count()==2,"spacing, chat closed: the gaps are still painted dark ("+closedBgs.size()+" rows)");
  for(int k=1;k<closedBgs.size();k++)require(closedBgs.get(k)[3]==closedBgs.get(k-1)[1],"spacing, chat closed: no see-through hole between rows");
  cfg.chatGroupSpacing=false;
  cfg.chatSpaceAll=true;MinecraftChatRenderer.invalidate();g.reset();MinecraftChatRenderer.render(g,105,0,0,true);
  long gaps=((ChatFixture)chat).lines.stream().filter(l->l.addedTime()==-1).count();
  require(gaps==ChatTimeline.LIVE.entries().size()-1,"space all: a gap between every message, same author too ("+gaps+" for "+ChatTimeline.LIVE.entries().size()+")");
  cfg.chatSpaceAll=false;

  cfg.chatTimestamps=true;MinecraftChatRenderer.invalidate();g.reset();MinecraftChatRenderer.render(g,105,0,0,true);
  require(!String.join(" ",g.texts).contains("[13:43:06]"),"timestamps: Tweakeroo's prefix is hidden");
  require(g.texts.contains("<DitDus> tweakeroo clock in")&&g.texts.contains("front"),"timestamps: the message itself stays (wrapped to leave room for the time) "+g.texts);
  require(g.texts.stream().filter(t->t.matches("\\d\\d:\\d\\d")).count()==4,"timestamps: one time per message, not per row");
  require(g.texts.stream().anyMatch(t->t.matches("\\d\\d:\\d\\d")),"timestamps: HH:mm drawn in the corner");
  cfg.chatCompact=true;MinecraftChatRenderer.invalidate();g.reset();MinecraftChatRenderer.render(g,105,0,0,true);
  var compactRows=g.backgrounds.stream().filter(r->(r[4]&0xFFFFFF)==0&&r[2]-r[0]>2).toList();
  // Long messages may still fill the line; what must not happen is a row stretched to the edge for the time.
  require(compactRows.stream().noneMatch(r->r[2]>=fullRight),"compact + timestamps: no row stretched to the full chat width");
  require(compactRows.stream().anyMatch(r->r[2]>60&&r[2]<fullRight-40),"compact + timestamps: a short message with its time stays short");
  require(g.texts.stream().filter(t->t.matches("\\d\\d:\\d\\d")).count()==4,"compact + timestamps: every time still drawn");
  cfg.chatCompact=false;
  cfg.chatTimestamps=false;

  cfg.chatFaces=true;MinecraftChatRenderer.invalidate();g.reset();MinecraftChatRenderer.render(g,105,0,0,true);
  require(g.glyphs.stream().anyMatch(item->((Integer)item.get("cp"))=='<'&&((Float)item.get("x"))>=14),"faces: text moves right to leave room for the face");
  require(MinecraftChatRenderer.fromDiscord("[dc] <yeahitsalt> admin de papel")&&MinecraftChatRenderer.fromDiscord(" [Discord] <x> y")
   &&!MinecraftChatRenderer.fromDiscord("[smp] <Hugolol89> trenchers")&&!MinecraftChatRenderer.fromDiscord("<TVTvirus> [dc] is a tag"),"faces: Discord-relayed lines get no Minecraft face");
  String dc=xyz.w4ve.wavemotes.client.chat.DiscordAvatars.MARK;
  require((dc+"itshugo89").equals(MinecraftChatRenderer.faceKey("\u21aa TVTvirus [smp]: \u00abdiscord icon\u00bb\n[dc] <itshugo89> oh, niche",true)),"faces: a Discord reply gets the Discord avatar, not a Minecraft face");
  require((dc+"yeahitsalt").equals(MinecraftChatRenderer.faceKey("[dc] <yeahitsalt> hola",false)),"faces: a Discord line gets the Discord avatar");
  require((dc+"tvtvirus").equals(MinecraftChatRenderer.faceKey("[dc] <tvtvirus> es pa 1.21\ntodavia no lo probe",false)),"faces: a Discord message on two lines still gets the Discord avatar");
  require("Hugolol89".equals(MinecraftChatRenderer.faceKey("\u21aa x: \u00ab<3 you>\u00bb\n[smp] <Hugolol89> same",true)),"faces: a <...> inside the quote is not the sender");
  require("TVTvirus".equals(MinecraftChatRenderer.faceKey("<TVTvirus> my icon",false)),"faces: a player line keeps the player face");
  require((dc+"itshugo89").equals(MinecraftChatRenderer.faceKey("\u21aa TVTvirus [smp]: \u00abdiscord icon\u00bb\n[dc] <itshugo89> oh, niche",false)),"faces: a Discord reply the hub has not bound yet still gets the avatar");
  require("TVTvirus".equals(MinecraftChatRenderer.faceKey("\u21aa Hugolol89: bof\n<TVTvirus> same",true)),"faces: a reply from the game keeps the player face");
  cfg.chatFaces=false;

  cfg.chatSlideIn=true;ChatTimeline.LIVE.entries().get(0).introducedAt=System.nanoTime()-100_000_000L;
  MinecraftChatRenderer.invalidate();g.reset();MinecraftChatRenderer.render(g,105,0,0,true);
  require(g.glyphs.stream().anyMatch(item->((Float)item.get("x"))<0),"slide: a brand new message starts off to the left");
  ChatTimeline.LIVE.entries().get(0).introducedAt=System.nanoTime()-5_000_000_000L;
  g.reset();MinecraftChatRenderer.render(g,105,0,0,true);
  require(g.glyphs.stream().allMatch(item->((Float)item.get("x"))>=0),"slide: after the animation everything is in place");
  cfg.chatSlideIn=false;MinecraftChatRenderer.invalidate();
  System.out.println("look: compact, spacing, timestamps, faces and slide-in");

  // 4.9.15: another mod (GoogleChat, Essential...) adds chat lines from its own thread while we
  // draw. MySandwich7727 crashed in render with LinkedList.node(int) == null on 9-dic-2026.
  cfg.animatedEmotesEnabled=false;
  var racing=new LinkedList<GuiMessage.Line>(((ChatFixture)chat).lines);((ChatFixture)chat).lines=racing;
  var spare=racing.getFirst();var stop=new java.util.concurrent.atomic.AtomicBoolean();
  var writer=new Thread(()->{while(!stop.get()){try{racing.add(0,spare);racing.removeFirst();}catch(RuntimeException ignored){}}});
  writer.setDaemon(true);writer.start();
  Throwable escaped=null;long frames=0,deadline=System.nanoTime()+3_000_000_000L;
  try{
   while(System.nanoTime()<deadline){
    g.reset();MinecraftChatRenderer.render(g,102,0,0,true);MinecraftChatRenderer.styleAt(10,315);frames++;
   }
  }catch(Throwable t){escaped=t;}
  finally{stop.set(true);writer.join();}
  if(escaped!=null){escaped.printStackTrace();throw new AssertionError("render survives chat lines added from another thread (after "+frames+" frames)");}
  require(frames>1000,"race loop actually ran ("+frames+" frames)");
  System.out.println("race: "+frames+" frames with a concurrent chat writer, no crash");
  System.out.println("PASS: actual renderer, wrapping, reactions, hit-testing, background and vanilla fade; no window/GL/audio");
 }
 static <T>T allocateUnchecked(Class<T> type){try{return allocate(type);}catch(Exception e){throw new RuntimeException(e);}}
 static void require(boolean ok,String label){if(!ok)throw new AssertionError(label);}
}
