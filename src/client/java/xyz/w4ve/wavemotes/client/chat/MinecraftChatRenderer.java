package xyz.w4ve.wavemotes.client.chat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.ChatVisiblity;
import xyz.w4ve.wavemotes.client.WaveChatScope;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;
import xyz.w4ve.wavemotes.client.mixin.ChatComponentAccessor;
import xyz.w4ve.wavemotes.client.media.*;
import xyz.w4ve.wavemotes.client.reply.ChatRich;
import java.util.*;

/** Vanilla-sized viewport, backed by WaveChat message objects rather than chat lines. */
public final class MinecraftChatRenderer {
 private MinecraftChatRenderer(){}
 private static long revision=-1;
 private static int width=-1;
 private static List<ChatTimeline.Entry> owners=List.of();
 private static ChatTimeline.Entry anchor;
 private record RowStyle(boolean quote,boolean reply,boolean reaction,List<String> keys,int lead,boolean top,boolean spacer){
  RowStyle(boolean quote,boolean reply,boolean reaction){this(quote,reply,reaction,List.of(),0,false,false);}
  RowStyle(boolean quote,boolean reply,boolean reaction,List<String> keys){this(quote,reply,reaction,keys,0,false,false);}
  RowStyle at(int lead,boolean top){return new RowStyle(quote,reply,reaction,keys,lead,top,spacer);}
  int inset(){return lead+(reply?quote?9:7:0);}
 }
 private static final RowStyle SPACER=new RowStyle(false,false,false,List.of(),0,false,true);
 /** Who wrote each entry, its face and when it arrived (wall clock, for the corner time). */
 private static List<String> rowAuthors=List.of();
 static final int FACE=8,FACE_LEAD=10;
 static final java.util.regex.Pattern TWEAKEROO_TIME=java.util.regex.Pattern.compile("^\\[\\d{1,2}:\\d{2}(:\\d{2})?\\] ?");
 // Not turned off for Chat Heads: WaveChat draws the chat itself, so with Chat Heads
 // installed nobody drew a face at all (9-dec, reported in the mirror test).
 /** Height of the gap between messages: a sliver, not a whole empty chat line. */
 public static final int GAP=3;
 private static int rowHeight(int index,int lineHeight){return index<rowStyles.size()&&rowStyles.get(index).spacer()?Math.min(GAP,lineHeight):lineHeight;}
 /**
  * Row under a point, in the native chat units (chatY counts lines up from the bottom).
  * Gaps are shorter than a line, so the native "floor(chatY)+scroll" would land on the
  * wrong row; every hover, click, reply and reaction asks through here instead.
  */
 public static int lineIndexAt(double chatX,double chatY){
  var mc=Minecraft.getInstance();ChatComponent chat=mc.gui.getChat();var access=(ChatComponentAccessor)chat;
  if(!(mc.screen instanceof net.minecraft.client.gui.screens.ChatScreen))return -1;
  if(chatX<-4||chatX>Mth.floor(chat.getWidth()/chat.getScale())||chatY<0)return -1;
  int lineHeight=access.wavemotes$getLineHeight();double y=chatY*lineHeight;
  int size=Math.min(access.wavemotes$trimmedMessages().size(),rowStyles.size());
  int page=chat.getLinesPerPage()*lineHeight;int used=0;
  for(int index=access.wavemotes$scrollbarPos();index<size&&used<page;index++){
   int h=rowHeight(index,lineHeight);
   if(y<used+h)return index;
   used+=h;
  }
  return -1;
 }
 /** Lines relayed from Discord carry a Discord name: looking it up as a Minecraft account could show a stranger.
  *  (?s): a Discord message written on several lines arrives as one line with "\n" inside. */
 public static boolean fromDiscord(String line){return line.stripLeading().toLowerCase(Locale.ROOT).matches("(?s)\\[(dc|discord)\\].*");}
 /** A reply starts with the quoted line; the sender's own "[dc] <name> text" is the line below. */
 static String ownLine(String flat,boolean reply){
  int q=flat.indexOf('\n');
  // A drawn reply always has its quote line first (ChatReply.decorate), even before the hub
  // has bound the message as a reply; the sender's own line is the one after it.
  boolean quoted=reply||flat.startsWith(xyz.w4ve.wavemotes.client.reply.ChatReply.ARROW+" ");
  return quoted&&q>=0?flat.substring(q+1):flat;
 }
 /** What goes beside a message: a player's name for their face, DiscordAvatars.MARK+name for a
  *  line relayed from Discord, or null. Looked up on the sender's own line, not the quote, so a
  *  Discord reply gets its avatar and a "<...>" inside the quoted text is never taken for the sender. */
 public static String faceKey(String flat,boolean reply){
  String own=ownLine(flat,reply);String who=xyz.w4ve.wavemotes.client.reply.ChatReply.authorOf(own);
  if(who==null)return null;
  return fromDiscord(own)?DiscordAvatars.MARK+who:who;
 }
 static boolean facesOn(){return WaveMotesConfig.get().chatFaces;}
 /** Eased 0..1 over 350 ms since the entry appeared; 1 when sliding is off. */
 public static float slide(long introducedAt,long now){
  if(!WaveMotesConfig.get().chatSlideIn||introducedAt==0)return 1;
  float t=Math.max(0,Math.min(1,(now-introducedAt)/350_000_000F));
  return 1-(1-t)*(1-t)*(1-t);
 }
 private static String clock(ChatTimeline.Entry entry){
  return java.time.LocalTime.ofInstant(java.time.Instant.ofEpochMilli(entry.arrivedAt),java.time.ZoneId.systemDefault())
   .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
 }
 private static List<RowStyle> rowStyles=List.of();
 private record ReactionHit(double x,double y,double w,double h,String id,String emoji){}
 private static final List<ReactionHit> reactionHits=new ArrayList<>();
 public static boolean clickReaction(double x,double y){
  if(!active())return false;
  for(var hit:reactionHits)if(x>=hit.x&&x<hit.x+hit.w&&y>=hit.y&&y<hit.y+hit.h){ChatSync.react(hit.id,hit.emoji);return true;}
  return false;
 }
 public static float entrance(long started,long now){
  if(started==0)return 1;
  float t=Math.max(0,Math.min(1,(now-started)/240_000_000F));
  return 1-(1-t)*(1-t)*(1-t);
 }
 private static net.minecraft.network.chat.Component slice(net.minecraft.network.chat.Component in,int from,int to){
  var out=net.minecraft.network.chat.Component.empty();int[] at={0};
  in.visit((style,text)->{int start=Math.max(0,from-at[0]),end=Math.min(text.length(),to-at[0]);
   if(end>start)out.append(net.minecraft.network.chat.Component.literal(text.substring(start,end)).withStyle(style));
   at[0]+=text.length();return Optional.empty();},net.minecraft.network.chat.Style.EMPTY);return out;
 }
 public static void anchorScroll(){
  var access=(ChatComponentAccessor)Minecraft.getInstance().gui.getChat();
  int scroll=access.wavemotes$scrollbarPos();
  if(scroll>0&&scroll<owners.size()&&anchor==null)anchor=owners.get(scroll);
 }
 /** Scrolls to the row of this exact line (native chat, which has no timeline ids). */
 public static boolean jumpTo(net.minecraft.client.GuiMessage message){
  for(int row=0;row<owners.size();row++)if(owners.get(row).message==message){
   ((ChatComponentAccessor)Minecraft.getInstance().gui.getChat()).wavemotes$setScrollbarPos(row);return true;}
  return false;
 }
 public static boolean jump(String id){
  var entry=ChatTimeline.LIVE.find(id);
  if(entry==null)return false;
  int row=owners.indexOf(entry);
  if(row<0)return false;
  ((ChatComponentAccessor)Minecraft.getInstance().gui.getChat()).wavemotes$setScrollbarPos(row);
  return true;
 }
 /** The message being answered, painted with a soft background so a reply picked
  *  from the keyboard can be seen. Game thread only; null when none. */
 private static ChatTimeline.Entry highlighted;
 public static void highlight(Object entry){highlighted=entry instanceof ChatTimeline.Entry e?e:null;}
 public static ChatTimeline.Entry entryAt(double x,double y){
  var chat=(ChatComponentAccessor)Minecraft.getInstance().gui.getChat();
  int i=chat.wavemotes$getMessageLineIndexAt(chat.wavemotes$screenToChatX(x),chat.wavemotes$screenToChatY(y));
  return i>=0&&i<owners.size()?owners.get(i):null;
 }
 /** Scrolls just enough for every row of {@code entry} to be on screen. Applied on
  *  the next render, after the rows are rebuilt: a message that arrived since the
  *  last frame has no rows yet. */
 private static ChatTimeline.Entry revealing;
 public static void reveal(Object entry){revealing=entry instanceof ChatTimeline.Entry e?e:null;}
 /** Rows are counted from the bottom; [bottom, top] is the message. Pure, for the checks. */
 public static int scrollToShow(int scroll,int perPage,int bottom,int top,int rows){
  if(top-bottom+1>=perPage)return Math.max(0,Math.min(bottom,Math.max(0,rows-perPage)));
  if(bottom<scroll)scroll=bottom;
  else if(top>=scroll+perPage)scroll=top-perPage+1;
  return Math.max(0,Math.min(scroll,Math.max(0,rows-perPage)));
 }
 public static boolean active(){return WaveMotesConfig.get().ownChatEnabled && WaveChatScope.active();}
 public static void invalidate(){revision=-1;}
 public static String messageAt(double x,double y){
  var chat=(ChatComponentAccessor)Minecraft.getInstance().gui.getChat();
  int i=chat.wavemotes$getMessageLineIndexAt(chat.wavemotes$screenToChatX(x),chat.wavemotes$screenToChatY(y));
  return i>=0&&i<owners.size()?owners.get(i).raw.getString():null;
 }
 public static boolean privateAt(double x,double y){
  var chat=(ChatComponentAccessor)Minecraft.getInstance().gui.getChat();
  int i=chat.wavemotes$getMessageLineIndexAt(chat.wavemotes$screenToChatX(x),chat.wavemotes$screenToChatY(y));
  return i>=0&&i<owners.size()&&owners.get(i).privateMessage();
 }
 public static String idAt(double x,double y){
  var chat=(ChatComponentAccessor)Minecraft.getInstance().gui.getChat();
  int i=chat.wavemotes$getMessageLineIndexAt(chat.wavemotes$screenToChatX(x),chat.wavemotes$screenToChatY(y));
  return i>=0&&i<owners.size()?owners.get(i).id:"";
 }
 public static net.minecraft.network.chat.Style styleAt(double x,double y){
  var mc=Minecraft.getInstance();var chat=(ChatComponentAccessor)mc.gui.getChat();
  double chatX=chat.wavemotes$screenToChatX(x);
  int i=chat.wavemotes$getMessageLineIndexAt(chatX,chat.wavemotes$screenToChatY(y));
  if(i<0||i>=rowStyles.size()||i>=chat.wavemotes$trimmedMessages().size())return null;
  var style=rowStyles.get(i);if(style.spacer())return null;int inset=style.inset();
  if(chatX<inset)return null;
  GuiMessage.Line line;
  try{line=chat.wavemotes$trimmedMessages().get(i);}catch(RuntimeException race){return null;}
  if(line==null)return null;
  return mc.font.getSplitter().componentStyleAtWidth(line.content(),(int)((chatX-inset)/(style.quote()?0.78:1)));
 }
 public static void render(GuiGraphics g,int ticks,int mouseX,int mouseY,boolean focused){
  Minecraft mc=Minecraft.getInstance();
  if(mc.options.chatVisibility().get()==ChatVisiblity.HIDDEN)return;
  ChatComponent nativeChat=mc.gui.getChat();
  var access=(ChatComponentAccessor)nativeChat;
  double scale=nativeChat.getScale();
  int wrap=Math.max(1,Mth.floor(nativeChat.getWidth()/scale));
  if(revision!=ChatTimeline.LIVE.revision()||width!=wrap){
   var rows=new ArrayList<GuiMessage.Line>();
   var rowOwners=new ArrayList<ChatTimeline.Entry>();
   var styles=new ArrayList<RowStyle>();
   var projection=new ArrayList<GuiMessage>();
   var authors=new ArrayList<String>();
   var cfg=WaveMotesConfig.get();boolean faces=facesOn();
   int reserve=cfg.chatTimestamps?Mth.ceil(mc.font.width("00:00")*0.6F)+4:0;
   String previousAuthor=null;boolean first=true;
   var timeline=ChatTimeline.LIVE.entries();
   for(int n=0;n<timeline.size();n++){
    var entry=timeline.get(n);
    var visible=entry.visible();
    var message=entry.message;
    projection.add(message);
    if(cfg.chatTimestamps){
     var prefix=TWEAKEROO_TIME.matcher(visible.getString());
     if(prefix.find())visible=slice(visible,prefix.end(),visible.getString().length());
    }
    String flat=visible.getString();
    int quoteEnd=flat.indexOf('\n');
    boolean reply=quoteEnd>=0&&flat.substring(0,quoteEnd).contains(xyz.w4ve.wavemotes.client.reply.ChatReply.ARROW+" ")&&(!entry.replyTo.isEmpty()||xyz.w4ve.wavemotes.client.reply.ChatReply.wireBodyOf(entry.raw.getString()).startsWith(xyz.w4ve.wavemotes.client.reply.ChatReply.ARROW+" "));
    String author=xyz.w4ve.wavemotes.client.reply.ChatReply.authorOf(ownLine(flat,reply));
    if(!first&&(cfg.chatSpaceAll||cfg.chatGroupSpacing&&!Objects.equals(lower(author),lower(previousAuthor)))){
     rows.add(new GuiMessage.Line(-1,FormattedCharSequence.EMPTY,null,true));rowOwners.add(entry);styles.add(SPACER);authors.add(null);
    }
    first=false;previousAuthor=author;
    int lead=faces&&author!=null?FACE_LEAD:0;
    // A face on every message, also inside a run from the same person (asked 12-dec:
    // with one face per run, a burst of lines looked like nobody had written them).
    boolean showFace=lead>0;
    var entryLines=new ArrayList<FormattedCharSequence>();var entryStyles=new ArrayList<RowStyle>();
    int start=0;int paragraph=0;
    while(start<=flat.length()){
     int end=flat.indexOf('\n',start);if(end<0)end=flat.length();
     boolean quote=reply&&paragraph==0;
     boolean reaction=!entry.reactionKeys().isEmpty()&&start>0&&end==flat.length();
     // Quote uses 78% of the native font and has its own wrapping budget.
     var part=slice(visible,start,end);
     int inset=lead+(reply&&!quote?7:quote?9:0);
     if(reaction){
      var keys=new ArrayList<String>();int used=0;
      for(var reactionKey:entry.reactionKeys()){
       var item=Map.entry(reactionKey,entry.reactions.getOrDefault(reactionKey,0));
       int chipWidth=reactionWidth(mc.font,item.getKey(),item.getValue())+3;
       if(!keys.isEmpty()&&used+chipWidth>wrap-inset){addReactionRow(entryLines,entryStyles,keys,reply);keys=new ArrayList<>();used=0;}
       keys.add(item.getKey());used+=chipWidth;
      }
      if(!keys.isEmpty())addReactionRow(entryLines,entryStyles,keys,reply);
     }else for(var line:mc.font.split(part,Math.max(1,(int)((wrap-inset-reserve)/(quote?0.78F:1F))))){
      entryLines.add(line);entryStyles.add(new RowStyle(quote,reply,false));
     }
     if(end==flat.length())break;start=end+1;paragraph++;
    }
    // The face goes beside the name, not beside the quoted line of a reply.
    String face=faceKey(flat,reply);
    int faceRow=0;while(faceRow<entryStyles.size()-1&&entryStyles.get(faceRow).quote())faceRow++;
    for(int i=entryLines.size()-1;i>=0;i--){
     rows.add(new GuiMessage.Line(message.addedTime(),entryLines.get(i),message.tag(),i==entryLines.size()-1));
     rowOwners.add(entry);styles.add(entryStyles.get(i).at(lead,i==0));authors.add(i==faceRow&&showFace?face:null);
    }
   }
   // Compatibility projection for native hit tests, reporting, and existing image controls.
   // Another mod may be writing these same lists from its own thread (see snapshot below):
   // if the write races, skip this frame and rebuild on the next one instead of crashing.
   try{
    access.wavemotes$allMessages().clear();access.wavemotes$allMessages().addAll(projection);
    access.wavemotes$trimmedMessages().clear();access.wavemotes$trimmedMessages().addAll(rows);
   }catch(RuntimeException race){revision=-1;return;}
   owners=List.copyOf(rowOwners);rowStyles=List.copyOf(styles);rowAuthors=Collections.unmodifiableList(authors);
   if(anchor!=null){
    int row=owners.indexOf(anchor);
    if(row<0&&!anchor.id.isEmpty())row=owners.indexOf(ChatTimeline.LIVE.find(anchor.id));
    if(row>=0)access.wavemotes$setScrollbarPos(row);anchor=null;
   }
   width=wrap;revision=ChatTimeline.LIVE.revision();
   access.wavemotes$setScrollbarPos(Math.min(access.wavemotes$scrollbarPos(),Math.max(0,rows.size()-nativeChat.getLinesPerPage())));
   ChatImageControls.reapply(access.wavemotes$trimmedMessages(),access.wavemotes$getLineHeight());
  }
  if(revealing!=null){
   int low=owners.indexOf(revealing),high=owners.lastIndexOf(revealing);
   if(low>=0)access.wavemotes$setScrollbarPos(scrollToShow(access.wavemotes$scrollbarPos(),nativeChat.getLinesPerPage(),low,high,owners.size()));
   revealing=null;
  }
  reactionHits.clear();
  MediaStore.pumpUploads();
  // Other mods (translators, Essential...) can add chat lines from their own thread while we
  // draw. Read a copy so a half-linked list cannot crash the frame; if even the copy races,
  // skip this frame and draw the next one.
  List<GuiMessage.Line> lines=snapshot(access.wavemotes$trimmedMessages());
  if(lines==null)return;
  int limit=Math.min(lines.size(),Math.min(owners.size(),rowStyles.size()));
  int lineHeight=access.wavemotes$getLineHeight();
  double spacing=mc.options.chatLineSpacing().get();
  int offset=(int)Math.round(-8*(spacing+1)+4*spacing);
  int bottom=Mth.floor((g.guiHeight()-40)/scale);
  double opacity=mc.options.chatOpacity().get()*0.9+0.1;
  double background=mc.options.textBackgroundOpacity().get();
  boolean compact=WaveMotesConfig.get().chatCompact;boolean stamps=WaveMotesConfig.get().chatTimestamps;
  long now=System.nanoTime();
  g.pose().pushPose();
  g.pose().scale((float)scale,(float)scale,1);
  g.pose().translate(4,0,50);
  try{
   // Paint all native row backgrounds before any glyphs. A reaction spans two
   // rows; painting the next row afterwards would darken its upper half.
   // Rows are not all one height (gaps are slivers): stack them up from the bottom.
   var window=new ArrayList<int[]>();
   for(int index=access.wavemotes$scrollbarPos(),used=0,page=nativeChat.getLinesPerPage()*lineHeight;index<limit&&used<page;index++){
    window.add(new int[]{index,bottom-used});used+=rowHeight(index,lineHeight);
   }
   for(int[] slot:window){
    int index=slot[0];int rowH=rowHeight(index,lineHeight);
    RowStyle rowStyle=rowStyles.get(index);
    // A gap row has no time of its own (addedTime -1), so with chat closed it counted
    // as long gone and left a see-through hole in the dark background. It takes the
    // age of the message above it: dark while that one shows, fading with it.
    int aged=rowStyle.spacer()&&index+1<limit?index+1:index;
    int age=ticks-lines.get(aged).addedTime();if(!focused&&age>=200)continue;
    double fade=focused?1:fade(age);if((int)(255*opacity*fade)<=3)continue;
    int baseline=slot[1];
    if(rowStyle.spacer()&&compact)continue;
    float in=slide(owners.get(index).introducedAt,now);
    int shift=Math.round((1-in)*-(wrap+12));fade*=in;
    int right=compact?Math.min(Mth.ceil(nativeChat.getWidth()/scale)+8,rowRight(mc,lines.get(index),rowStyle,owners.get(index),wrap)+4):Mth.ceil(nativeChat.getWidth()/scale)+8;
    g.fill(-4+shift,baseline-rowH,right+shift,baseline,(int)(255*background*fade)<<24);
    if(compact)g.fill(-4+shift,baseline-rowH,-3+shift,baseline,((int)(140*opacity*fade)<<24)|0x9A9A9A);
    if(focused&&highlighted!=null&&owners.get(index)==highlighted)
     g.fill(-4+shift,baseline-rowH,right+shift,baseline,0x22FFFFFF);
   }
   for(int[] slot:window){
    int index=slot[0];
    var line=lines.get(index);
    int age=ticks-line.addedTime();
    if(!focused&&age>=200)continue;
    double fade=focused?1:fade(age);
    if(rowStyles.get(index).spacer())continue;
    float in=slide(owners.get(index).introducedAt,now);fade*=in;
    int alpha=(int)(255*opacity*fade);
    if(alpha<=3)continue;
    int baseline=slot[1];
    int shift=Math.round((1-in)*-(wrap+12));
    g.pose().pushPose();
    try{
    g.pose().translate(shift,0,0);
    drawExtras(g,mc,index,baseline,lineHeight,wrap,alpha,stamps,textRight(mc,line,rowStyles.get(index),owners.get(index),wrap));
    if(line.tag()!=null){
     g.fill(-4,baseline-lineHeight,-2,baseline,(alpha<<24)|line.tag().indicatorColor());
     int hovered=access.wavemotes$getMessageLineIndexAt(access.wavemotes$screenToChatX(mouseX),access.wavemotes$screenToChatY(mouseY));
     if(focused&&index==hovered&&line.tag().icon()!=null)
      line.tag().icon().draw(g,mc.font.width(line.content())+4,baseline+offset+9-line.tag().icon().height);
    }
    var text=ChatRich.mask(line.content());
    RowStyle style=rowStyles.get(index);
    ChatTimeline.Entry owner=owners.get(index);
    int inset=style.inset();
    if(style.reply())g.fill(style.lead()+1,baseline-lineHeight,style.lead()+3,baseline,(alpha<<24)|0x686868);
    float progress=entrance(style.reaction()?owner.reactionsChangedAt:owner.introducedAt,System.nanoTime());
    float textScale=style.quote()?0.78F:1;
    int drawAlpha=style.reaction()?(int)(alpha*(0.35F+0.65F*progress)):alpha;
    int color=(drawAlpha<<24)|(style.quote()?0xAAAAAA:0xFFFFFF);
    if(style.reaction()){
     int chipX=inset;int chipY=baseline-lineHeight;
     for(var key:style.keys()){
      int count=owner.reactions.getOrDefault(key,0);
      var icon=reactionIcon(key);String counter=count>0?Integer.toString(count):"+";
      int iconW=Mth.ceil(mc.font.width(icon)*0.55F);
      int chipW=reactionWidth(mc.font,key,count);
      boolean hover=focused&&mouseX>=(chipX+4)*scale&&mouseX<(chipX+4+chipW)*scale&&mouseY>=chipY*scale&&mouseY<baseline*scale;
      boolean chosen=owner.ownReactions.contains(key);
      int chipAlpha=(int)(alpha*(0.55F+0.45F*progress));
      // No persistent button box: this is a small annotation beneath its message.
      if(hover||chosen)g.fill(chipX,chipY,chipX+chipW,baseline,((int)((hover?28:18)*fade)<<24)|0xFFFFFF);
      if(chosen)g.fill(chipX+2,baseline-1,chipX+chipW-2,baseline,(chipAlpha<<24)|0x999999);
      g.pose().pushPose();
      try{
       g.pose().translate(chipX+2,chipY+lineHeight/2F-2.75F,0);g.pose().scale(0.55F,0.55F,1);
       if(AnimatedEmotes.drawIntroduced(g,mc.font,icon,0,0,(chipAlpha<<24)|0xFFFFFF,progress)<0)g.drawString(mc.font,icon,0,0,(chipAlpha<<24)|0xFFFFFF);
      }finally{g.pose().popPose();}
      g.pose().pushPose();
      try{
       g.pose().translate(chipX+3+iconW,chipY+2,0);g.pose().scale(0.80F,0.80F,1);
       g.drawString(mc.font,net.minecraft.network.chat.Component.literal(counter).getVisualOrderText(),0,0,(chipAlpha<<24)|(chosen?0xEEEEEE:0xAAAAAA));
      }finally{g.pose().popPose();}
      if(focused&&!owner.id.isEmpty())reactionHits.add(new ReactionHit((chipX+3)*scale,chipY*scale,(chipW+2)*scale,lineHeight*scale,owner.id,key));
      chipX+=chipW+3;
     }
     continue;
    }
    if(focused&&!owner.id.isEmpty()&&!owner.privateMessage()&&!style.quote()){
     final int[] glyphX={inset};final int hitY=baseline+offset;
     line.content().accept((position,glyphStyle,cp)->{
      int glyphW=mc.font.width(new String(Character.toChars(cp)));
      if(Character.getType(cp)==Character.PRIVATE_USE)reactionHits.add(new ReactionHit((glyphX[0]+4)*scale,hitY*scale,glyphW*scale,Math.max(9,lineHeight)*scale,owner.id,new String(Character.toChars(cp))));
      glyphX[0]+=glyphW;return true;
     });
    }
    var marker=ChatMedia.markerOf(text);
    if(marker!=null && WaveMotesConfig.get().chatMediaEnabled)
     ChatMediaRenderer.draw(g,marker,inset,baseline-lineHeight,lineHeight,alpha/255F);
    else {
     g.pose().pushPose();
     try{
      float reactionScale=style.reaction()?0.90F+0.10F*progress:1;
      g.pose().translate(inset,baseline+offset+(style.quote()?1:0),0);
      g.pose().scale(textScale*reactionScale,textScale*reactionScale,1);
      if(AnimatedEmotes.drawIntroduced(g,mc.font,text,0,0,color,progress)<0)
       g.drawString(mc.font,text,0,0,color);
     }finally{g.pose().popPose();}
    }
    }finally{g.pose().popPose();}
   }
   long queued=mc.getChatListener().queueSize();
   if(queued>0){
    g.fill(-2,bottom,wrap+4,bottom+9,(int)(255*background)<<24);
    g.drawString(mc.font,net.minecraft.network.chat.Component.translatable("chat.queue",queued),0,bottom+1,
     ((int)(255*opacity)<<24)|0xFFFFFF);
   }
   int visible=Math.min(lines.size(),nativeChat.getLinesPerPage());
   if(focused&&lines.size()>visible&&visible>0){
    double height=visible*lineHeight;
    double thumb=Math.max(4,height*visible/lines.size());
    double travel=height-thumb;
    double lower=bottom-travel*access.wavemotes$scrollbarPos()/(lines.size()-visible);
    int x=wrap+3;
    g.fill(x,bottom-(int)height,x+2,bottom,0x60555555);
    g.fill(x,(int)Math.floor(lower-thumb),x+2,(int)Math.ceil(lower),0xA0AAAAAA);
   }
  }finally{g.pose().popPose();}
 }
 /** Copy of a list another thread may be changing; null if the copy itself hit the race. */
 static <T> List<T> snapshot(List<T> source){
  try{
   var copy=new ArrayList<T>(source);
   for(T item:copy)if(item==null)return null;
   return copy;
  }catch(RuntimeException race){return null;}
 }

 private static String lower(String name){return name==null?null:name.toLowerCase(Locale.ROOT);}
 /** Right edge of what a row shows: text, reaction chips or media (media keeps the full width). */
 private static int rowRight(Minecraft mc,GuiMessage.Line line,RowStyle style,ChatTimeline.Entry owner,int wrap){
  int right=textRight(mc,line,style,owner,wrap);
  if(style.top()&&WaveMotesConfig.get().chatTimestamps&&!style.reaction())
   // Compact keeps hugging the text: the time sits right after it, not in the far corner.
   right=WaveMotesConfig.get().chatCompact?Math.min(wrap,stampX(mc,owner,right,wrap)+stampWidth(mc,owner)+2):wrap;
  return right;
 }
 private static int stampWidth(Minecraft mc,ChatTimeline.Entry owner){return Mth.ceil(mc.font.width(clock(owner))*0.6F);}
 private static int stampX(Minecraft mc,ChatTimeline.Entry owner,int textRight,int wrap){
  int w=stampWidth(mc,owner);
  return WaveMotesConfig.get().chatCompact?Math.min(textRight+4,wrap-w):wrap-w;
 }
 private static int textRight(Minecraft mc,GuiMessage.Line line,RowStyle style,ChatTimeline.Entry owner,int wrap){
  int inset=style.inset();
  if(style.reaction()){
   int x=inset;for(var key:style.keys())x+=reactionWidth(mc.font,key,owner.reactions.getOrDefault(key,0))+3;return x;
  }
  if(ChatMedia.markerOf(ChatRich.mask(line.content()))!=null)return wrap;
  return inset+Mth.ceil(mc.font.width(line.content())*(style.quote()?0.78F:1F));
 }
 /** Face before the first row of a message and the time in its top right corner. */
 private static void drawExtras(GuiGraphics g,Minecraft mc,int index,int baseline,int lineHeight,int wrap,int alpha,boolean stamps,int textRight){
  if(index>=rowStyles.size())return;
  RowStyle style=rowStyles.get(index);
  String author=index<rowAuthors.size()?rowAuthors.get(index):null;
  if(author!=null&&author.startsWith(DiscordAvatars.MARK))
   DiscordAvatars.draw(g,author.substring(DiscordAvatars.MARK.length()),0,baseline-lineHeight+(lineHeight-FACE)/2,FACE,alpha/255F);
  else if(author!=null&&mc.getConnection()!=null)
   xyz.w4ve.wavemotes.client.dm.PlayerFaces.drawByName(g,author,0,baseline-lineHeight+(lineHeight-FACE)/2,FACE);
  if(!style.top())return;
  if(stamps&&index<owners.size()){
   String time=clock(owners.get(index));
   g.pose().pushPose();
   try{
    g.pose().translate(stampX(mc,owners.get(index),textRight,wrap),baseline-lineHeight+3,0);
    g.pose().scale(0.6F,0.6F,1);
    g.drawString(mc.font,net.minecraft.network.chat.Component.literal(time).getVisualOrderText(),0,0,((int)(alpha*0.7F)<<24)|0xAAAAAA);
   }finally{g.pose().popPose();}
  }
 }
 private static int reactionWidth(net.minecraft.client.gui.Font font,String emoji,int count){
  return Math.max(16,Mth.ceil(font.width(reactionIcon(emoji))*0.55F)+Mth.ceil(font.width(count>0?Integer.toString(count):"+")*0.80F)+5);
 }
 private static FormattedCharSequence reactionIcon(String emoji){
  emoji = xyz.w4ve.wavemotes.client.EmojiArt.flagGlyph(emoji);
  var match=java.util.regex.Pattern.compile("<(a?):[A-Za-z0-9_]+:([0-9]{1,20})>").matcher(emoji);
  if(match.matches())emoji="[dmo:"+match.group(2)+(match.group(1).isEmpty()?".png]":".gif]");
  return xyz.w4ve.wavemotes.client.EmojiFont.apply(ChatMedia.expandEmotes(net.minecraft.network.chat.Component.literal(emoji))).getVisualOrderText();
 }
 public static FormattedCharSequence reactionLabel(String emoji,int count){
  var out=net.minecraft.network.chat.Component.empty();
  reactionIcon(emoji).accept((index,style,cp)->{out.append(net.minecraft.network.chat.Component.literal(new String(Character.toChars(cp))).withStyle(style));return true;});
  return out.append(" "+(count>0?count:"+")).getVisualOrderText();
 }
 private static void addReactionRow(List<FormattedCharSequence> lines,List<RowStyle> styles,List<String> keys,boolean reply){
  lines.add(FormattedCharSequence.EMPTY);styles.add(new RowStyle(false,reply,true,List.copyOf(keys)));
 }
 public static double fade(int age){double v=Mth.clamp((1-age/200.0)*10,0,1);return v*v;}
}
