package xyz.w4ve.wavemotes.client.dm;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import xyz.w4ve.wavemotes.client.WaveChatScope;
import xyz.w4ve.wavemotes.client.hub.Hubs;

/** Intercepts whispers only where WaveChat is enabled. Never publishes chat text. */
public final class WhisperCommands {
 private WhisperCommands() {}
 public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
  for(String alias : new String[]{"w", "tell", "msg"}) {
   dispatcher.register(ClientCommandManager.literal(alias)
    .requires(source -> WaveChatScope.active() && Hubs.can("dm"))
    .then(ClientCommandManager.argument("player", StringArgumentType.word())
     .suggests((ctx,builder) -> {
      var mc=Minecraft.getInstance();
      if(mc.getConnection()!=null)for(var info:mc.getConnection().getOnlinePlayers()) {
       String name=info.getProfile().getName();
       if(name.toLowerCase(java.util.Locale.ROOT).startsWith(builder.getRemainingLowerCase()))builder.suggest(name);
      }
      return builder.buildFuture();
     })
     .then(ClientCommandManager.argument("message",StringArgumentType.greedyString())
      .executes(ctx -> send(ctx.getSource(),StringArgumentType.getString(ctx,"player"),StringArgumentType.getString(ctx,"message"))))));
  }
  // /r answers whoever this player last talked to in private, in either direction.
  dispatcher.register(ClientCommandManager.literal("r")
   .requires(source -> WaveChatScope.active() && Hubs.can("dm"))
   .then(ClientCommandManager.argument("message",StringArgumentType.greedyString())
    .executes(ctx -> reply(ctx.getSource(),StringArgumentType.getString(ctx,"message")))));
 }
 private static int reply(FabricClientCommandSource source,String body) {
  var partner=DirectMessages.lastPartner();
  if(partner==null){source.sendError(Component.translatable("wavechat.dm.no_last"));return 0;}
  if(body.isBlank()||body.length()>500){source.sendError(Component.translatable("wavechat.dm.invalid_body"));return 0;}
  var mc=Minecraft.getInstance();Object connection=mc.getConnection();
  // By UUID, not by name: the conversation goes on even if they left this server.
  DirectMessages.send(partner.uuid(),partner.name(),body)
   .thenAccept(ok -> mc.execute(() -> {
    if(!ok && mc.getConnection()==connection)source.sendError(DirectMessages.status());
   }));
  return 1;
 }
 private static int send(FabricClientCommandSource source,String name,String body) {
  var mc=Minecraft.getInstance();
  var info=mc.getConnection()==null?null:mc.getConnection().getPlayerInfo(name);
  if(info==null){source.sendError(Component.translatable("wavechat.dm.player_missing",name));return 0;}
  if(body.isBlank()||body.length()>500){source.sendError(Component.translatable("wavechat.dm.invalid_body"));return 0;}
  if(info.getProfile().getId().equals(mc.getUser().getProfileId())){
   source.sendError(Component.translatable("wavechat.dm.self"));return 0;
  }
  Object connection=mc.getConnection();
  DirectMessages.send(info.getProfile().getId().toString(),info.getProfile().getName(),body)
   .thenAccept(ok -> mc.execute(() -> {
    if(!ok && mc.getConnection()==connection)source.sendError(DirectMessages.status());
   }));
  return 1;
 }
 public static Component displayed(DirectMessages.Message message,String self) {
  boolean outgoing=message.senderUuid().equals(self);
  return Component.translatable(outgoing?"commands.message.display.outgoing":"commands.message.display.incoming",
    Component.literal(outgoing?message.recipientName():message.senderName()),Component.literal(message.body()))
   .withStyle(style -> style.withColor(ChatFormatting.GRAY).withItalic(true).withInsertion("wc:private:"+message.id()));
 }
}
