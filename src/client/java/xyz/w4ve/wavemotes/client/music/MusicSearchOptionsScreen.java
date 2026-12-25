package xyz.w4ve.wavemotes.client.music;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.function.Consumer;

/** Search options stay behind the small button next to the query field. */
public final class MusicSearchOptionsScreen extends Screen {
 private final Screen parent;private final CatalogSearch.Engine selected;private final boolean albums;private final Consumer<CatalogSearch.Engine> choose;
 public MusicSearchOptionsScreen(Screen parent,CatalogSearch.Engine selected,boolean albums,Consumer<CatalogSearch.Engine> choose){super(Component.translatable("wavechat.music.engine.title"));this.parent=parent;this.selected=selected;this.albums=albums;this.choose=choose;}
 public static Component label(CatalogSearch.Engine engine){return Component.translatable("wavechat.music.engine."+engine.name());}
 protected void init(){
  int w=Math.min(180,(width-36)/2),left=width/2-w-4,top=Math.max(65,(height-96)/2);
  var choices=CatalogSearch.Engine.values();
  for(int i=0;i<choices.length;i++){
   var engine=choices[i];Component text=Component.literal(engine==selected?"> ":"").append(label(engine));
   var button=addRenderableWidget(Button.builder(text,b->{choose.accept(engine);onClose();}).bounds(left+(i%2)*(w+8),top+(i/2)*24,w,20).build());
   button.active=engine!=selected&&(!albums||engine.albums)&&(engine!=CatalogSearch.Engine.SOUNDCLOUD||LocalFetch.available());
  }
  int wide=Math.min(368,width-28);
  addRenderableWidget(net.minecraft.client.gui.components.CycleButton.onOffBuilder(FetchRelay.helps()).create(width/2-wide/2,height-54,wide,20,
   Component.translatable("wavechat.music.help_others"),(button,on)->FetchRelay.answer(on)))
   .setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("wavechat.music.help_others.text")));
  addRenderableWidget(Button.builder(Component.translatable("gui.done"),b->onClose()).bounds(width/2-60,height-28,120,20).build());
 }
 @Override public void renderBackground(GuiGraphics g,int x,int y,float partial){
  // Avoid post-processing the foreground when Screen renders its widgets.
  g.fill(0,0,width,height,0xE8181A1E);
 }
 public void render(GuiGraphics g,int x,int y,float partial){
  super.render(g,x,y,partial);g.drawCenteredString(font,title,width/2,20,0xFFFFFFFF);
  var help=font.split(Component.translatable("wavechat.music.engine.help"),Math.min(420,width-32));int left=Math.max(16,(width-420)/2);
  for(int i=0;i<Math.min(2,help.size());i++)g.drawString(font,help.get(i),left,38+i*10,0xFFAAAAAA);
 }
 public void onClose(){minecraft.setScreen(parent);}
}
