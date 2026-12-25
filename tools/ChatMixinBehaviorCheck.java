import net.minecraft.client.*;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;
import xyz.w4ve.wavemotes.client.WaveChatScope;
import xyz.w4ve.wavemotes.client.chat.*;
import xyz.w4ve.wavemotes.client.mixin.ChatComponentAccessor;
import xyz.w4ve.wavemotes.client.reply.ChatEdit;
import java.util.*;

/** Invoked only inside Fabric's transformed classloader. */
public final class ChatMixinBehaviorCheck {
 public static void main(String[] args)throws Exception {
  ChatRendererCheck.main(new String[0]);
  Minecraft mc=Minecraft.getInstance();
  for(String name:List.of("chatWidth","chatHeightFocused","chatHeightUnfocused","chatScale"))
   ChatRendererCheck.option(mc.options,name,1.0);
  ChatRendererCheck.option(mc.options,"chatColors",true);
  var window=ChatRendererCheck.allocate(com.mojang.blaze3d.platform.Window.class);
  ChatRendererCheck.set(window,window.getClass(),"guiScaledHeight",360);
  ChatRendererCheck.set(window,window.getClass(),"guiScaledWidth",640);
  ChatRendererCheck.set(mc,Minecraft.class,"window",window);
  ChatRendererCheck.set(mc,Minecraft.class,"user",new User("Fixture",UUID.randomUUID(),"local-fixture",Optional.empty(),Optional.empty(),User.Type.MSA));
  var cfg=WaveMotesConfig.get();cfg.serverScope=WaveChatScope.SCOPE_EVERYWHERE;
  cfg.richTagsEnabled=false;cfg.chatMediaEnabled=false;cfg.animatedEmotesEnabled=false;
  ChatRendererCheck.set(mc,Minecraft.class,"commandHistory",new CommandHistory(java.nio.file.Files.createTempDirectory(java.nio.file.Path.of("..").toAbsolutePath().normalize(),"commands-check-")));
  ChatTimeline.LIVE.clear();MinecraftChatRenderer.invalidate();
  var chat=new ChatComponent(mc);ChatRendererCheck.chat=chat;
  var access=(ChatComponentAccessor)chat;
  chat.addMessage(Component.literal("<Alice> hi"));
  chat.addMessage(Component.literal("<Bob> ↪ Alice: hi | answer"));
  require(ChatTimeline.LIVE.entries().size()==2,"native addMessage injection captures history");
  ChatTimeline.LIVE.update("100","Alice","hi","",Map.of());
  ChatTimeline.LIVE.update("101","Bob","↪ Alice: hi | answer","100",Map.of("\uE000",2));
  var surface=new ChatRendererCheck.RecordingSurface(mc);
  chat.render(surface,1,0,0,true);
  require(surface.glyphs.stream().anyMatch(g->((Integer)g.get("cp"))==0xE000) && surface.texts.stream().anyMatch(s->s.contains("2")),"native render delegates to own renderer");
  require(surface.texts.stream().anyMatch(s->s.equals("<Bob> answer")),"native decorators put quote above body");
  var screen=new net.minecraft.client.gui.screens.ChatScreen("");
  ChatRendererCheck.set(mc,Minecraft.class,"screen",screen);
  // Four rows: reaction, body, quote, original. The quote is the third row
  // above the 320px chat bottom; 287 hits the original after compact reactions.
  var clicked=chat.getClickedComponentStyleAt(16,297);
  require(clicked!=null && "wc:reply:100".equals(clicked.getInsertion()),"native hit-test finds exact reply target");
  var input=new net.minecraft.client.gui.components.EditBox(mc.font,0,0,200,20,Component.literal("input"));
  input.setValue("saved draft");
  ChatRendererCheck.set(screen,screen.getClass(),"input",input);
  var draft=new xyz.w4ve.wavemotes.client.reply.ReplyBar("Alice","hi");draft.targetId("100");
  ((ChatDraftHost)screen).wavechat$restoreReply(draft);
  require(input.getValue().equals("saved draft"),"transformed screen restores reply without losing typed text");
  chat.addMessage(Component.literal("<Bob> [wce:"+ChatEdit.fingerprint("↪ Alice: hi | answer")+"] "+ChatEdit.MARK+"changed"));
  surface.reset();chat.render(surface,2,0,0,true);
  require(ChatTimeline.LIVE.entries().size()==2,"native edit replaces one history item");
  require(ChatTimeline.LIVE.find("101").message.content().getString().contains("<Bob> changed"),"edit keeps original author");
  require(ChatTimeline.LIVE.find("101").message.content().getString().startsWith("↪ Alice: hi\n"),"edit keeps reply quote");
  String quoted="↪ Alice: <Sword> | item answer";
  chat.addMessage(Component.literal("<Bob> "+quoted));
  ChatTimeline.LIVE.update("102","Bob",quoted,"100",Map.of());
  chat.render(surface,2,0,0,true);
  chat.addMessage(Component.literal("<Bob> [wce:"+ChatEdit.fingerprint(quoted)+"] "+ChatEdit.MARK+"item changed"));
  require(ChatTimeline.LIVE.find("102").message.content().getString().startsWith("↪ Alice: ‹Sword›\n"),"editing quote containing angle brackets preserves its reply");
  for(int i=0;i<30;i++)chat.addMessage(Component.literal("<Alice> message "+i));
  chat.render(surface,3,0,0,true);chat.scrollChat(10);
  require(surface.backgrounds.stream().anyMatch(rect->(rect[4]&0xFFFFFF)==0xAAAAAA),"own history draws its draggable gray scrollbar");
  int before=access.wavemotes$scrollbarPos();
  String anchor=flat(access.wavemotes$trimmedMessages().get(before).content());
  chat.addMessage(Component.literal("<Alice> newest"));chat.render(surface,4,0,0,true);
  require(flat(access.wavemotes$trimmedMessages().get(access.wavemotes$scrollbarPos()).content()).equals(anchor),"new message preserves scrolled anchor");
  cfg.chatMediaEnabled=true;
  chat.addMessage(Component.literal("<Alice> mira [img:abc123.gif:640x360]"));
  require(access.wavemotes$trimmedMessages().stream().anyMatch(line->xyz.w4ve.wavemotes.client.media.ChatMedia.markerOf(line.content())!=null),"native media injection expands GIF token into renderable image slices");
  // Shift+Up/Down picks what to answer from the keyboard, and never touches the draft.
  // (init() is what sets the screen's minecraft in the game; this fixture never runs it.)
  ChatRendererCheck.set(screen,net.minecraft.client.gui.screens.Screen.class,"minecraft",mc);
  input.setValue("half typed");
  chat.addMessage(Component.literal("<Carol> older"));
  chat.addMessage(Component.literal("Dave joined the game"));
  chat.addMessage(Component.literal("<Erin> newest"));
  require(screen.keyPressed(265,0,1)&&reply(screen).author().equals("Erin")&&input.getValue().equals("half typed"),"Shift+Up picks the newest message and keeps the draft");
  surface.reset();chat.render(surface,5,0,0,true);
  require(surface.backgrounds.stream().anyMatch(rect->rect[4]==0x22FFFFFF),"the picked message is highlighted");
  screen.keyPressed(265,0,1);
  require(reply(screen).author().equals("Carol"),"Shift+Up skips lines with nobody to answer");
  screen.keyPressed(264,0,1);
  require(reply(screen).author().equals("Erin"),"Shift+Down walks back to newer");
  screen.keyPressed(264,0,1);
  require(reply(screen)==null&&input.getValue().equals("half typed"),"Shift+Down past the newest lets the reply go");
  surface.reset();chat.render(surface,6,0,0,true);
  require(surface.backgrounds.stream().noneMatch(rect->rect[4]==0x22FFFFFF),"letting go removes the highlight");
  // A whisper is answered in private: the bar knows who, and it is not a public reply.
  String mine=xyz.w4ve.wavemotes.client.dm.DirectMessages.selfUuid();
  var dm=new xyz.w4ve.wavemotes.client.dm.DirectMessages.Message(9001,"0000000000000000000000000000f00d","Frank",mine,"Fixture","psst",System.currentTimeMillis());
  var store=xyz.w4ve.wavemotes.client.dm.DirectMessages.class.getDeclaredField("MESSAGES");store.setAccessible(true);
  ((Map<Long,Object>)store.get(null)).put(9001L,dm);
  chat.addMessage(xyz.w4ve.wavemotes.client.dm.WhisperCommands.displayed(dm,mine));
  screen.keyPressed(265,0,1);
  var bar=reply(screen);
  require(bar!=null&&bar.isPrivate()&&bar.privateTo().name().equals("Frank")&&bar.targetId().isEmpty(),"a whisper is answered in private, to the other side");
  require(xyz.w4ve.wavemotes.client.dm.DirectMessages.lastPartner().name().equals("Frank"),"/r knows the last private conversation");
  screen.keyPressed(264,0,1);
  // The vanilla renderer (own chat off) walks its own messages the same way.
  cfg.ownChatEnabled=false;
  chat.addMessage(Component.literal("<Gina> vanilla"));
  screen.keyPressed(265,0,1);
  require(reply(screen)!=null&&reply(screen).author().equals("Gina"),"Shift+Up also works with the vanilla renderer");
  screen.keyPressed(264,0,1);cfg.ownChatEnabled=true;
  chat.clearMessages(true);require(ChatTimeline.LIVE.entries().isEmpty(),"native clear empties own history");
  System.out.println("PASS: transformed native addMessage/render/edit/scroll/clear with internal reactions; no game window/GL/audio");
 }
 static void require(boolean ok,String label){if(!ok)throw new AssertionError(label);}
 static xyz.w4ve.wavemotes.client.reply.ReplyBar reply(Object screen)throws Exception{
  var field=screen.getClass().getDeclaredField("wavemotes$reply");field.setAccessible(true);
  return (xyz.w4ve.wavemotes.client.reply.ReplyBar)field.get(screen);
 }
 static String flat(net.minecraft.util.FormattedCharSequence line){var text=new StringBuilder();line.accept((i,s,cp)->{text.appendCodePoint(cp);return true;});return text.toString();}
}
