package xyz.w4ve.wavemotes.client.update;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import xyz.w4ve.wavemotes.client.WaveChatPaths;
import xyz.w4ve.wavemotes.client.WaveChatScope;
import java.nio.file.*;
import java.util.*;

/** Release notes bundled with the installed jar, shown once after a successful join. */
public final class PatchNotes {
 private PatchNotes(){}
 private static final Path SEEN=WaveChatPaths.root().resolve("patch-notes-seen.txt");
 private static boolean pending;
 private static int joinedTicks;
 public static void onJoin(){
  joinedTicks=0;
  try{pending=!Files.exists(SEEN)||!Files.readString(SEEN).strip().equals(VersionCheck.installed());}
  catch(Exception e){pending=true;}
 }
 public static void tick(Minecraft mc){
  if(!pending||!WaveChatScope.active()||mc.player==null)return;
  if(++joinedTicks<40||mc.screen!=null)return;
  // Only closing the actual notes marks this version as read. A fading chat
  // summary during loading must never silently consume the first-use notice.
  pending=false;
  mc.setScreen(new NotesScreen(null));
 }
 public static List<String> lines(String json,String locale){
  var root=JsonParser.parseString(json).getAsJsonObject();
  var items=root.getAsJsonArray(locale.startsWith("es")?"es":"en");
  var out=new ArrayList<String>();for(var item:items){if(out.size()>=24)break;out.add(item.getAsString());}
  return List.copyOf(out);
 }
 public static void show(){Minecraft.getInstance().setScreen(new NotesScreen(Minecraft.getInstance().screen));}
 private static void remember(){
  try{Files.createDirectories(SEEN.getParent());Files.writeString(SEEN,VersionCheck.installed());}catch(Exception ignored){}
 }
 private static final class NotesScreen extends Screen {
  private final Screen parent;private List<net.minecraft.util.FormattedCharSequence> rows=List.of();private int scroll;
  NotesScreen(Screen parent){super(Component.literal("WaveChat "+VersionCheck.installed()));this.parent=parent;}
  protected void init(){
   try(var in=PatchNotes.class.getResourceAsStream("/assets/wavechat/patch-notes.json")){
    String json=new String(Objects.requireNonNull(in).readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
    var wrapped=new ArrayList<net.minecraft.util.FormattedCharSequence>();
    for(String line:lines(json,minecraft.getLanguageManager().getSelected())){
     wrapped.addAll(font.split(Component.literal("• "+line),Math.min(520,width-48)));wrapped.add(Component.literal("").getVisualOrderText());
    }rows=List.copyOf(wrapped);
   }catch(Exception e){rows=font.split(Component.literal("Release notes unavailable."),width-48);}
   scroll=Math.min(scroll,maxScroll());
   // These are the notes of the version already installed: offering to update only makes sense
   // when the check found a newer one. Otherwise "Done" stands alone in the middle.
   if(VersionCheck.updateAvailable()){
    addRenderableWidget(Button.builder(Component.translatable("wavechat.update.button"),button -> {VersionCheck.run();onClose();}).bounds(width/2-148,height-32,140,20).build());
    addRenderableWidget(Button.builder(Component.translatable("gui.done"),button -> onClose()).bounds(width/2+8,height-32,140,20).build());
   }else{
    addRenderableWidget(Button.builder(Component.translatable("gui.done"),button -> onClose()).bounds(width/2-70,height-32,140,20).build());
   }
  }
  private int maxScroll(){return Math.max(0,rows.size()-(height-108)/12);}
  public boolean mouseScrolled(double x,double y,double horizontal,double vertical){scroll=Math.max(0,Math.min(maxScroll(),scroll-(int)(vertical*3)));return true;}
  @Override public void renderBackground(GuiGraphics g,int x,int y,float partial){
   // Avoid post-processing the foreground when Screen renders its widgets.
   g.fill(0,0,width,height,0xE8181A1E);
  }
  public void render(GuiGraphics g,int x,int y,float partial){
   super.render(g,x,y,partial);g.drawCenteredString(font,title,width/2,20,0xFFFFFFFF);
   g.drawCenteredString(font,Component.translatable("wavechat.notes.title"),width/2,36,0xFFAAAAAA);
   int left=Math.max(24,(width-520)/2),visible=(height-108)/12;
   for(int i=0;i<visible&&i+scroll<rows.size();i++)g.drawString(font,rows.get(i+scroll),left,60+i*12,0xFFDDDDDD);
   if(maxScroll()>0){int track=height-108,top=60+(int)(track*(scroll/(float)(maxScroll()+visible)));g.fill(width-20,60,width-18,60+track,0x50555555);g.fill(width-20,top,width-18,top+Math.max(5,track*visible/(maxScroll()+visible)),0xFFAAAAAA);}
  }
  public void onClose(){
   remember();
   minecraft.setScreen(parent);
  }
 }
}
