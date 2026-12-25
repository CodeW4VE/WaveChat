package xyz.w4ve.wavemotes.client.chat;

import net.minecraft.ChatFormatting;
import net.minecraft.client.GuiMessage;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import xyz.w4ve.wavemotes.client.reply.ChatReply;
import xyz.w4ve.wavemotes.client.reply.ChatEdit;
import java.util.*;

/** Message history independent of vanilla's wrapped visual lines. Game-thread only. */
public final class ChatTimeline {
 public static final ChatTimeline LIVE = new ChatTimeline();
 public static final int LIMIT = 100;
 public static final class Entry {
  public final GuiMessage message;
  public final Component raw;
  public String id="", replyTo="";
  public Map<String,Integer> reactions=Map.of();
  public Set<String> ownReactions=Set.of();
  private final Set<String> reactionChoices=new LinkedHashSet<>();
  private final Set<String> reactionOrder=new LinkedHashSet<>();
  public Set<String> reactionKeys(){
   var keys=new LinkedHashSet<String>();
   for(var key:reactionOrder)if(reactionChoices.contains(key)||reactions.containsKey(key))keys.add(key);
   keys.addAll(reactions.keySet());keys.addAll(reactionChoices);return keys;
  }
  public long introducedAt=System.nanoTime();
  /** Wall clock of arrival, for the time in the corner. Kept across edits and reactions. */
  public long arrivedAt=System.currentTimeMillis();
  /** A reply drawn before the server sends it back (see pendingReply); null for real lines. */
  String pendingAuthor;String pendingBody;
  public boolean pending(){return pendingAuthor!=null;}
  public long reactionsChangedAt;
  public boolean privateMessage(){return raw.getStyle().getInsertion()!=null && raw.getStyle().getInsertion().startsWith("wc:private:");}
  Entry(GuiMessage message,Component raw){this.message=message;this.raw=raw;}
  public Component visible(){
   var out=Component.empty();
   message.content().visit((style,text)->{
    if(!replyTo.isEmpty() && text.startsWith(ChatReply.ARROW))style=style
     .withInsertion("wc:reply:"+replyTo)
     .withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND,"/wc chat jump "+replyTo));
    out.append(Component.literal(text).withStyle(style));return Optional.empty();
   },net.minecraft.network.chat.Style.EMPTY);
   if(!reactionKeys().isEmpty()){
    var counts=Component.empty();
    for(var key:reactionKeys()){
     var item=Map.entry(key,reactions.getOrDefault(key,0));
     if(!counts.getString().isEmpty())counts.append("  ");
     boolean internal=item.getKey().codePoints().anyMatch(cp->Character.getType(cp)==Character.PRIVATE_USE);
     var hover=new HoverEvent(HoverEvent.Action.SHOW_TEXT,Component.literal(item.getKey()+": "+item.getValue()));
     counts.append(Component.literal(item.getKey()).withStyle(s->s
      .withColor(internal?ChatFormatting.WHITE:ChatFormatting.GRAY).withHoverEvent(hover)));
     counts.append(Component.literal(" "+item.getValue()).withStyle(s->s
      .withColor(ChatFormatting.GRAY).withHoverEvent(hover)));
    }
    out.append("\n").append(counts);
   }
   return out;
  }
 }
 private final List<Entry> entries=new ArrayList<>();
 private final LinkedHashMap<String,Update> waiting=new LinkedHashMap<>();
 private long revision;
 private final Map<String,Set<String>> waitingOwn=new LinkedHashMap<>();
 private record Update(String id,String author,String body,String reply,Map<String,Integer> reactions,boolean edited){}
 public long revision(){return revision;}
 public List<Entry> entries(){return List.copyOf(entries);}
 public void clear(){entries.clear();waiting.clear();waitingOwn.clear();revision++;}
 /**
  * A reply goes out through the hub, which posts it to Discord and to the server, and only
  * then does it come back as a chat line: about two seconds in which the player saw nothing.
  * It is drawn right away and the real line takes its place when it arrives.
  */
 public Entry pendingReply(int ticks,String me,String targetAuthor,String quoted,String body){
  return pendingReply(ticks,me,null,targetAuthor,quoted,body);
 }
 /**
  * @param myName how the game shows this player (team colour and prefix), for when they
  *               have not written anything yet; null for a plain name
  */
 public Entry pendingReply(int ticks,String me,Component myName,String targetAuthor,String quoted,String body){
  return pendingReply(ticks,me,myName,targetAuthor,quoted,body,ChatReply::decorate);
 }
 /** @param look what a chat line gets on arrival (the game passes {@link EarlyLook#of}) */
 public Entry pendingReply(int ticks,String me,Component myName,String targetAuthor,String quoted,String body,
   java.util.function.UnaryOperator<Component> look){
  String text=ChatReply.compose(targetAuthor,quoted==null?"":quoted,body);
  // The prefix exactly as the server styled this player's last line (team colour, rank,
  // time...): the early copy must look like the line that is about to replace it, not
  // flash a white name for a second. Not from a reply, whose quote is part of its prefix.
  Component raw=null;
  for(var entry:entries){
   if(entry.pending())continue;
   String flat=entry.raw.getString();String who=ChatReply.authorOf(flat);
   if(who==null||!who.equalsIgnoreCase(me)||flat.contains(ChatReply.ARROW))continue;
   raw=ChatEdit.withBody(entry.raw,text);
   if(raw!=null)break;
  }
  if(raw==null)raw=Component.literal("<").append(myName==null?Component.literal(me):myName).append("> ").append(text);
  var entry=new Entry(new GuiMessage(ticks,look.apply(raw),null,null),raw);
  entry.pendingAuthor=me;entry.pendingBody=body;
  entries.add(0,entry);revision++;return entry;
 }
 /** The send failed: the draft goes back to the box, so the early copy goes away. */
 public void dropPending(Entry entry){if(entry!=null&&entries.remove(entry))revision++;}
 /** The real line of a pending reply arrived (same author, a reply, the body in it), or it is too old. */
 private void settlePending(Component raw){
  String flat=raw.getString();String who=ChatReply.authorOf(flat);
  boolean replyLine=flat.contains(ChatReply.ARROW);
  long now=System.currentTimeMillis();
  Entry oldest=null;Entry match=null;
  for(var entry:entries){
   if(!entry.pending())continue;
   if(now-entry.arrivedAt>20_000){oldest=null;match=null;break;}
   if(who==null||!replyLine||!who.equalsIgnoreCase(entry.pendingAuthor))continue;
   oldest=entry;
   if(ChatReply.wireBodyOf(flat).contains(entry.pendingBody))match=entry;
  }
  // Emotes may come back drawn differently from how they were typed: if no body matches,
  // the oldest reply still waiting from this person is the one that arrived.
  var settled=match!=null?match:oldest;
  if(settled!=null){entries.remove(settled);revision++;}
  if(entries.removeIf(entry->entry.pending()&&now-entry.arrivedAt>20_000))revision++;
 }
 public void add(GuiMessage message,Component raw){
  settlePending(raw);
  var notice=raw.getStyle().getInsertion()!=null&&raw.getStyle().getInsertion().startsWith("wc:private:")?null:ChatEdit.noticeOf(raw.getString());
  if(notice!=null)for(int i=0;i<entries.size();i++){
   var old=entries.get(i);
   String author=ChatReply.authorOf(old.raw.getString());
   if(author!=null&&author.equalsIgnoreCase(notice.author()) && (notice.fingerprint()==null ||
      notice.fingerprint().equals(ChatEdit.fingerprint(ChatReply.wireBodyOf(old.raw.getString()))))){
    var updated=new Entry(new GuiMessage(old.message.addedTime(),message.content(),message.signature(),message.tag()),
      styled(old.raw,"<"+author+"> ",notice.replacement()));
    updated.reactionChoices.addAll(old.reactionChoices);updated.reactionOrder.addAll(old.reactionOrder);updated.ownReactions=old.ownReactions;updated.id=old.id;updated.replyTo=old.replyTo;updated.reactions=old.reactions;
    entries.set(i,updated);revision++;return;
   }
  }
  entries.add(0,new Entry(message,raw));
  if(entries.size()>LIMIT)entries.remove(entries.size()-1);
  revision++;
  for(var update:List.copyOf(waiting.values()))bind(update);
 }
 /**
  * Native chat: Minecraft's own history is the truth, because the native projection edits
  * it in place (a server's line redrawn as the hub's, a hub-only line inserted, history
  * dropped). This keeps one entry per line in the same order so this renderer draws exactly
  * that. Entries are reused by identity; a line redrawn in its place (same addedTime) keeps
  * its arrival, so it does not slide in again. {@code createdAt} gives a hub message's real
  * time for the corner clock, or -1.
  */
 public void mirror(List<GuiMessage> all,java.util.function.ToLongFunction<GuiMessage> createdAt){
  var byMessage=new IdentityHashMap<GuiMessage,Entry>();
  for(var e:entries)byMessage.put(e.message,e);
  var dropped=new HashMap<Integer,Entry>();
  var kept=Collections.newSetFromMap(new IdentityHashMap<GuiMessage,Boolean>());kept.addAll(all);
  for(var e:entries)if(!kept.contains(e.message))dropped.putIfAbsent(e.message.addedTime(),e);
  var next=new ArrayList<Entry>(all.size());
  for(var gui:all){
   Entry e=byMessage.get(gui);
   if(e==null){
    e=new Entry(gui,gui.content());
    Entry before=dropped.remove(gui.addedTime());
    long created=createdAt.applyAsLong(gui);
    if(before!=null){e.introducedAt=before.introducedAt;e.arrivedAt=before.arrivedAt;}
    else if(created>0){e.arrivedAt=created;if(System.currentTimeMillis()-created>5000)e.introducedAt=System.nanoTime()-10_000_000_000L;}
   }
   next.add(e);
   if(next.size()>=LIMIT)break;
  }
  boolean same=next.size()==entries.size();
  for(int i=0;same&&i<next.size();i++)same=next.get(i)==entries.get(i);
  if(!same){entries.clear();entries.addAll(next);revision++;}
 }
 public void own(String id,Set<String> own){
  var entry=find(id);
  if(entry==null){waitingOwn.put(id,Set.copyOf(own));while(waitingOwn.size()>LIMIT)waitingOwn.remove(waitingOwn.keySet().iterator().next());return;}
  if(!entry.ownReactions.equals(own)){entry.ownReactions=Set.copyOf(own);revision++;}
 }
 public void reaction(String id,String emoji,boolean active){
  var entry=find(id);if(entry==null)return;
  boolean was=entry.ownReactions.contains(emoji);var own=new HashSet<>(entry.ownReactions);var counts=new TreeMap<>(entry.reactions);
  if(active)own.add(emoji);else own.remove(emoji);
  int count=Math.max(0,counts.getOrDefault(emoji,0)+(active?1:0)-(was?1:0));
  if(count>0)counts.put(emoji,count);else counts.remove(emoji);
  boolean offered=entry.reactionKeys().contains(emoji);
  if(entry.reactionOrder.size()<12)entry.reactionOrder.add(emoji);
  if(entry.reactionChoices.size()<12)entry.reactionChoices.add(emoji);
  if(was!=active){if(!offered)entry.reactionsChangedAt=System.nanoTime();entry.reactions=Map.copyOf(counts);entry.ownReactions=Set.copyOf(own);}
  revision++;
 }
 public Entry find(String id){return entries.stream().filter(e->id.equals(e.id)).findFirst().orElse(null);}
 public void update(String id,String author,String body,String reply,Map<String,Integer> reactions){update(id,author,body,reply,reactions,false);}
 public void update(String id,String author,String body,String reply,Map<String,Integer> reactions,boolean edited){
  if(!id.matches("[0-9]{1,20}"))return;
  var safe=new TreeMap<String,Integer>();
  for(var item:reactions.entrySet()){
   if(safe.size()>=12)break;
   if(item.getKey().length()<=64 && item.getValue()>0 && item.getValue()<=100000)
    safe.put(item.getKey(),item.getValue());
  }
  Update update=new Update(id,author,body,reply,Collections.unmodifiableMap(safe),edited);
  if(!bind(update)){
   waiting.put(id,update);
   while(waiting.size()>LIMIT)waiting.remove(waiting.keySet().iterator().next());
  }
 }
 private boolean bind(Update update){
  Entry entry=find(update.id);
  if(entry==null){
   // Bridge events arrive in message order. Bind repeated equal messages FIFO,
   // instead of picking whichever copy is nearest the bottom of the screen.
   for(int i=entries.size()-1;i>=0;i--){
    var candidate=entries.get(i);
    if(candidate.id.isEmpty() && matches(candidate,update)){entry=candidate;break;}
   }
  }
  if(entry==null)return false;
  if(update.edited && !entry.privateMessage() && !ChatReply.wireBodyOf(entry.raw.getString()).equals(update.body)){
   Component raw=styled(entry.raw,"<"+update.author+"> ",update.body);
   Component visible=xyz.w4ve.wavemotes.client.reply.ChatLinks.decorate(ChatReply.decorate(xyz.w4ve.wavemotes.client.reply.ChatRich.decorate(raw)));
   if(xyz.w4ve.wavemotes.client.WaveMotesConfig.get().chatMediaEnabled){
    var mc=net.minecraft.client.Minecraft.getInstance();var chat=mc.gui.getChat();
    visible=xyz.w4ve.wavemotes.client.media.ChatMedia.expand(visible,(int)(chat.getWidth()/chat.getScale()),((xyz.w4ve.wavemotes.client.mixin.ChatComponentAccessor)chat).wavemotes$getLineHeight(),xyz.w4ve.wavemotes.client.WaveMotesConfig.get().mediaScalePercent,xyz.w4ve.wavemotes.client.WaveMotesConfig.get().mediaMaxLines);
   }
   var replacement=new Entry(new GuiMessage(entry.message.addedTime(),visible,entry.message.signature(),entry.message.tag()),raw);
   replacement.reactionChoices.addAll(entry.reactionChoices);replacement.reactionOrder.addAll(entry.reactionOrder);replacement.ownReactions=entry.ownReactions;replacement.id=entry.id;replacement.replyTo=entry.replyTo;replacement.reactions=entry.reactions;
   replacement.introducedAt=entry.introducedAt;replacement.arrivedAt=entry.arrivedAt;replacement.reactionsChangedAt=entry.reactionsChangedAt;
   entries.set(entries.indexOf(entry),replacement);entry=replacement;revision++;
  }
  boolean changed=!entry.id.equals(update.id)||!entry.replyTo.equals(update.reply)||!entry.reactions.equals(update.reactions);
  if(!entry.reactions.equals(update.reactions))entry.reactionsChangedAt=System.nanoTime();
  entry.id=update.id;entry.replyTo=update.reply;entry.reactions=update.reactions;
  for(var key:update.reactions.keySet())if(entry.reactionOrder.size()<12)entry.reactionOrder.add(key);
  if(waitingOwn.containsKey(update.id))entry.ownReactions=waitingOwn.remove(update.id);
  waiting.remove(update.id);
  if(changed)revision++;
  return true;
 }
 /** `body` behind the line's own styled prefix (time, rank, team colour of the name);
  * `fallback` + body only when the line has no `<Nick>` to keep. */
 private static Component styled(Component previous,String fallback,String body){
  Component kept=ChatEdit.withBody(previous,body);
  return kept!=null?kept:Component.literal(fallback+body);
 }
 private static boolean matches(Entry e,Update u){
  if(e.privateMessage())return false;
  String author=ChatReply.authorOf(e.raw.getString());
  String body=ChatReply.bodyOf(e.raw.getString());
  return author!=null && author.equalsIgnoreCase(u.author) && norm(body).equals(norm(u.body));
 }
 private static String norm(String s){
  if(s==null)return "";
  s=xyz.w4ve.wavemotes.client.reply.ChatRich.decorate(Component.literal(s)).getString();
  // Server rendering is independent of this client's suggestion settings.
  // Metadata can carry :eyes: while the delivered message carries native eyes.
  s=xyz.w4ve.wavemotes.client.EmoteCatalog.expandShortcodes(s,true,true,java.util.Set.of());
  return s.replaceAll("\\s+"," ").trim();
 }
}
