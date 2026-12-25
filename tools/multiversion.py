#!/usr/bin/env python3
"""Builds WaveChat for every Minecraft version we ship, from the one source tree.

The source tree is the 1.21 one, because that is what MineWave and everyone in it plays. Other
versions are built by copying the tree, applying that version's substitutions, and compiling.

Why a table and not a second folder: the two trees only ever differed in six files, and every
difference was a rename or a two line shim. A copy of the whole mod beside it drifts the first
week (it did: the copy was still on 3.4.0 while the repo was on 3.4.1) and nothing tells you.

    python3 tools/multiversion.py            # build every shipped version
    python3 tools/multiversion.py 1.21.4     # just one
    python3 tools/multiversion.py 1.21.4 --errors   # compile only, list every error
    python3 tools/multiversion.py 1.21.4 --selfcheck  # boot the client, apply every mixin

`--errors` skips the jar and prints the compiler output, which is what you want while a port is
still red.

A rule is a pair of strings. If the left side starts with `re:` the rest is a regular expression
(DOTALL, so `.` crosses lines) and the right side is its replacement, backreferences included.
Plain pairs are literal text, which is what almost every rename wants: a regex that matches more
than you meant is harder to notice than one that matches nothing.
"""
import json
import os

# On Windows the wrapper is the .bat; the bare script is for sh.
GRADLEW = "gradlew.bat" if os.name == "nt" else "gradlew"
import pathlib
import re
import shutil
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
WORK = ROOT / "build" / "multiversion"
VARIANTS = ROOT / "variants"
JDK = pathlib.Path(os.environ.get("JAVA_HOME") or pathlib.Path.home() / ".local/opt/jdk-21")

# Minecraft version -> (Fabric API build, Loom, Mod Menu). Anything not listed is not shipped.
TARGETS = {
    "1.21": ("0.102.0+1.21", "1.17-SNAPSHOT", "11.0.3"),
    "1.21.4": ("0.119.4+1.21.4", "1.17.19", "13.0.4"),
    # Pedida por ziwko (14-ago-2026), que se paso el cliente entero a 1.21.10.
    "1.21.10": ("0.138.4+1.21.10", "1.17.19", "16.0.1"),
    # Pedida por OmaOma03 (8-dic-2026). Corre en 1.21.6, 1.21.7 y 1.21.8 (ver RANGES).
    "1.21.6": ("0.128.2+1.21.6", "1.17.19", "15.0.0"),
    # Solo para comprobar que el jar de 1.21.6 sirve en 1.21.8: mismo arbol, y el
    # refmap que sale tiene que ser identico al de 1.21.6. No se publica.
    "1.21.8": ("0.136.1+1.21.8", "1.17.19", "15.0.0"),
    # Pedida por ditdus (8-dic-2026). La 1.21.10 con los renames de 1.21.11 encima.
    "1.21.11": ("0.141.6+1.21.11", "1.17.19", "17.0.0"),
}

# Lo que cada variante acepta en el `depends`, que es mas ancho que la version con la que se
# compila cuando el parche no cambio nada: el jar de 1.21 corre en 1.21.1 y hasta que esto
# existio Fabric lo rechazaba con "requires version 1.21 ... but only 1.21.1 is present".
# Sin entrada aqui, una variante pide su version exacta.
RANGES = {
    "1.21": ">=1.21 <1.21.2",
    "1.21.6": ">=1.21.6 <1.21.9",
}

# Measured but not shippable yet: listed here so a plain run does not try to build them.
UNSHIPPED = {"1.21.8"}

# The source tree's own version: built as it is, with no substitutions.
SOURCE = "1.21"

# What changed between 1.21 and 1.21.4. Renames that are safe anywhere in the tree go here;
# anything narrower goes in FILES_1_21_4 below.
SINCE_1_21_4 = [
    # Toasts: ToastComponent was renamed and the getter with it.
    ("import net.minecraft.client.gui.components.toasts.ToastComponent;",
     "import net.minecraft.client.gui.components.toasts.ToastManager;"),
    ("getToasts()", "getToastManager()"),
    ("ToastComponent", "ToastManager"),
    # NativeImage dropped the RGBA suffix. The byte order it flipped at the same time is not a
    # rename, so those two sites are down in FILES_1_21_4, next to the file they belong to.
    (".setPixelRGBA(", ".setPixel("),
    (".getPixelRGBA(", ".getPixel("),
]

# Substitutions that are only right inside one file. Anything touching a common name, and
# ResourceLocation is the worst of them, has to live here: run over the whole tree it would
# rewrite the sound picker's imports too, which is exactly what it did the first time.
FILES_1_21_4 = {
    "media/MediaDecoder.java": [
        # STB hands us RGBA, which read little endian is ABGR. From 1.21.4 the atlas wants ARGB,
        # so without this the reds and blues come out swapped in every image and GIF.
        ("\t\t\t\tatlas.setPixel(ox + x, oy + y, argb);",
         "\t\t\t\tatlas.setPixel(ox + x, oy + y, abgrToArgb(argb));"),
        ("\tprivate static int boxSampleBuffer(",
         "\t/** Desde 1.21.4 NativeImage guarda ARGB y STB entrega ABGR. */\n"
         "\tprivate static int abgrToArgb(int abgr) {\n"
         "\t\treturn (abgr & 0xFF00FF00) | ((abgr & 0xFF) << 16) | ((abgr >>> 16) & 0xFF);\n"
         "\t}\n\n"
         "\tprivate static int boxSampleBuffer("),
    ],
    # Toda caratula del mod se dibuja aqui, precisamente para que portar el blit
    # sea UN sitio y no cinco: el HUD, la lista de albumes, el disco abierto y la
    # lista de jams pasan todos por AlbumArt.draw.
    "music/AlbumArt.java": [
        ('\t\tgraphics.blit(texture, x, y, width, height, 0F, 0F, SIZE, SIZE, SIZE, SIZE);',
         "\t\tgraphics.blit(RenderType::guiTextured, texture, x, y, 0F, 0F,\n"
         "\t\t\t\twidth, height, SIZE, SIZE, SIZE, SIZE);"),
        ("import net.minecraft.resources.ResourceLocation;",
         "import net.minecraft.resources.ResourceLocation;\n"
         "import net.minecraft.client.renderer.RenderType;"),
    ],
    "upload/ScreenshotEditorScreen.java": [
        # The palette is written ARGB, so from 1.21.4 it goes in untouched.
        ("image.setPixel(x, y, argbToAbgr(COLORS[colorIndex]));",
         "image.setPixel(x, y, COLORS[colorIndex]);"),
        # Same call, but 1.21.4 takes the render type first and puts the destination
        # size after the UV offsets instead of before them.
        ("graphics.blit(textureId, viewX, viewY, viewW, viewH, 0.0F, 0.0F,\n"
         "\t\t\t\timage.getWidth(), image.getHeight(), image.getWidth(), image.getHeight());",
         "graphics.blit(RenderType::guiTextured, textureId, viewX, viewY, 0.0F, 0.0F,\n"
         "\t\t\t\tviewW, viewH, image.getWidth(), image.getHeight(),\n"
         "\t\t\t\timage.getWidth(), image.getHeight());"),
        ("import net.minecraft.client.gui.GuiGraphics;",
         "import net.minecraft.client.gui.GuiGraphics;\nimport net.minecraft.client.renderer.RenderType;"),
    ],
    "media/ChatMediaRenderer.java": [
        ("import net.minecraft.client.renderer.GameRenderer;",
         "import net.minecraft.client.renderer.RenderType;"),
        ("\t\tRenderSystem.setShader(GameRenderer::getPositionTexColorShader);\n",
         "\t\tRenderType.guiTextured(texture).setupRenderState();\n"),
        ("\t\tBufferUploader.drawWithShader(buffer.buildOrThrow());\n\t\tRenderSystem.disableBlend();",
         "\t\tBufferUploader.drawWithShader(buffer.buildOrThrow());\n"
         "\t\tRenderType.guiTextured(texture).clearRenderState();\n\t\tRenderSystem.disableBlend();"),
    ],
    "dm/PlayerFaces.java": [
        ("import net.minecraft.resources.ResourceLocation;",
         "import net.minecraft.resources.ResourceLocation;\nimport net.minecraft.client.resources.PlayerSkin;"),
        ("Map<UUID, ResourceLocation> CACHE", "Map<UUID, PlayerSkin> CACHE"),
        ("ResourceLocation skin = skin(", "PlayerSkin skin = skin("),
        ("private static ResourceLocation skin(", "private static PlayerSkin skin("),
        ("ResourceLocation known = CACHE.get(id);", "PlayerSkin known = CACHE.get(id);"),
        ("ResourceLocation texture = info.getSkin().texture();", "PlayerSkin texture = info.getSkin();"),
        (".thenAccept(playerSkin -> cacheSkin(id, playerSkin.texture()))",
         ".thenAccept(playerSkin -> playerSkin.ifPresent(s -> cacheSkin(id, s)))"),
        ("private static void cacheSkin(UUID id, ResourceLocation texture)", "private static void cacheSkin(UUID id, PlayerSkin texture)"),
        ("if (!defaultSkin(texture))", "if (!defaultSkin(texture.texture()))"),
    ],
    "mixin/InventoryScreenMixin.java": [
        # keyPressed moved up to the recipe book screen, so the mixin targets that and checks.
        ("import net.minecraft.client.gui.screens.inventory.InventoryScreen;",
         "import net.minecraft.client.gui.screens.inventory.AbstractRecipeBookScreen;\n"
         "import net.minecraft.client.gui.screens.inventory.InventoryScreen;"),
        ("@Mixin(InventoryScreen.class)", "@Mixin(AbstractRecipeBookScreen.class)"),
        ("\t\tif (!WaveMotesConfig.get().chatFromInventory || this.minecraft == null) {",
         "\t\tif (!((Object) this instanceof InventoryScreen)\n"
         "\t\t\t\t|| !WaveMotesConfig.get().chatFromInventory || this.minecraft == null) {"),
    ],
}

# Renames that arrived after 1.21.4. A later version needs its predecessors' tables too, so the
# lists are stacked and not replaced: 1.21.10 is 1.21 -> 1.21.4 -> here, in that order.
SINCE_1_21_10 = [
    # ---------------------------------------------------------------- entrada
    # 1.21.9 metio las coordenadas, la tecla y los modificadores en un objeto por
    # evento. En vez de reescribir cada cuerpo, la firma se cambia y el evento se
    # desempaqueta en las MISMAS variables que el metodo ya usaba: el resto del
    # archivo (que es casi todo) sigue igual y no hay que mantener dos versiones.
    # El tipo va con paquete y todo para no tener que tocar los imports.
    ("re:(\\w+)\\(double (\\w+), double (\\w+), int (\\w+),(\\s+)CallbackInfoReturnable<Boolean> (\\w+)\\) \\{",
     "\\1(net.minecraft.client.input.MouseButtonEvent wcMouse, boolean wcDouble,"
     "\\5CallbackInfoReturnable<Boolean> \\6) {\n"
     "\t\tdouble \\2 = wcMouse.x();\n\t\tdouble \\3 = wcMouse.y();\n\t\tint \\4 = wcMouse.button();"),
    ("re:(\\w+)\\(int (\\w+), int (\\w+), int (\\w+),(\\s+)CallbackInfoReturnable<Boolean> (\\w+)\\) \\{",
     "\\1(net.minecraft.client.input.KeyEvent wcKey,"
     "\\5CallbackInfoReturnable<Boolean> \\6) {\n"
     "\t\tint \\2 = wcKey.key();\n\t\tint \\3 = wcKey.scancode();\n\t\tint \\4 = wcKey.modifiers();"),
    ("re:boolean mouseClicked\\(double (\\w+), double (\\w+), int (\\w+)\\) \\{",
     "boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent wcMouse, boolean wcDouble) {\n"
     "\t\tdouble \\1 = wcMouse.x();\n\t\tdouble \\2 = wcMouse.y();\n\t\tint \\3 = wcMouse.button();"),
    ("re:boolean mouseReleased\\(double (\\w+), double (\\w+), int (\\w+)\\) \\{",
     "boolean mouseReleased(net.minecraft.client.input.MouseButtonEvent wcMouse) {\n"
     "\t\tdouble \\1 = wcMouse.x();\n\t\tdouble \\2 = wcMouse.y();\n\t\tint \\3 = wcMouse.button();"),
    ("re:boolean mouseDragged\\(double (\\w+), double (\\w+), int (\\w+),\\s+double (\\w+), double (\\w+)\\) \\{",
     "boolean mouseDragged(net.minecraft.client.input.MouseButtonEvent wcMouse,\n"
     "\t\t\tdouble \\4, double \\5) {\n"
     "\t\tdouble \\1 = wcMouse.x();\n\t\tdouble \\2 = wcMouse.y();\n\t\tint \\3 = wcMouse.button();"),
    ("re:boolean keyPressed\\(int (\\w+), int (\\w+), int (\\w+)\\) \\{",
     "boolean keyPressed(net.minecraft.client.input.KeyEvent wcKey) {\n"
     "\t\tint \\1 = wcKey.key();\n\t\tint \\2 = wcKey.scancode();\n\t\tint \\3 = wcKey.modifiers();"),
    ("re:boolean charTyped\\(char (\\w+), int (\\w+)\\) \\{",
     "boolean charTyped(net.minecraft.client.input.CharacterEvent wcChar) {\n"
     "\t\tchar \\1 = (char) wcChar.codepoint();\n\t\tint \\2 = wcChar.modifiers();"),
    # Las llamadas (a super o a un widget) vuelven a pasar el evento entero.
    ("re:\\.mouseClicked\\(\\w+, \\w+, \\w+\\)", ".mouseClicked(wcMouse, wcDouble)"),
    ("re:\\.mouseReleased\\(\\w+, \\w+, \\w+\\)", ".mouseReleased(wcMouse)"),
    ("re:\\.mouseDragged\\(\\w+, \\w+, \\w+, (\\w+), (\\w+)\\)", ".mouseDragged(wcMouse, \\1, \\2)"),
    ("re:\\.keyPressed\\(\\w+, \\w+, \\w+\\)", ".keyPressed(wcKey)"),
    ("re:\\.charTyped\\(\\w+, \\w+\\)", ".charTyped(wcChar)"),
    # Los helpers estaticos de teclado se fueron a la interfaz del evento.
    ("Screen.hasShiftDown()", "wcMouse.hasShiftDown()"),
    ("Screen.isPaste(key)", "wcKey.isPaste()"),
    # Suelto (sin Screen delante) solo aparece dentro de un keyPressed.
    ("re:(?<![.\\w])hasShiftDown\\(\\)", "wcKey.hasShiftDown()"),
    # ---------------------------------------------------------------- dibujo
    # El tooltip ya no se le pide a la Screen sino al GuiGraphics del frame, y
    # ahora quiere saber donde esta el raton. Los cuatro sitios que lo usan estan
    # dentro de un render que ya tiene graphics, mouseX y mouseY a mano.
    ("re:(?:screen\\.)?setTooltipForNextRenderPass\\((.*?)\\);",
     "graphics.setTooltipForNextFrame(\\1, mouseX, mouseY);"),
    # Ya no hay Z: el orden lo da el estrato, y "esto va encima de lo de antes"
    # se pide una vez. El pushPose/popPose que lo envolvia queda inofensivo.
    ("re:(\\w+)\\.pose\\(\\)\\.translate\\(0\\.0F, 0\\.0F, [0-9.]+F\\);", "\\1.nextStratum();"),
    (".pose().pushPose()", ".pose().pushMatrix()"),
    (".pose().popPose()", ".pose().popMatrix()"),
    ("re:\\.pose\\(\\)\\.translate\\(([^;]+), 0\\.0F\\)", ".pose().translate(\\1)"),
    ("re:\\.pose\\(\\)\\.scale\\(([^;]+), 1\\.0F\\)", ".pose().scale(\\1)"),
    # El GUI entero se dibuja en diferido, asi que no hay cola que vaciar.
    ("re:\\n\\t+(?:g|graphics)\\.flush\\(\\);", ""),
    # drawString ya no devuelve la X final, asi que los tres @Redirect que lo
    # envuelven pasan a void: el descriptor del objetivo cambia con ellos.
    ("re:(drawString\\(Lnet/minecraft/client/gui/Font;L[^;]+;III\\))I\"", "\\1V\""),
    # ---------------------------------------------------------------- chat
    # ClickEvent y HoverEvent son familias de records desde 1.21.5.
    ("re:new ClickEvent\\(\\s*ClickEvent\\.Action\\.RUN_COMMAND,(\\s*)", "new ClickEvent.RunCommand(\\1"),
    ("re:new ClickEvent\\(\\s*ClickEvent\\.Action\\.OPEN_URL, (\\w+)\\)",
     "new ClickEvent.OpenUrl(java.net.URI.create(\\1))"),
    ("re:new ClickEvent\\(\\s*ClickEvent\\.Action\\.COPY_TO_CLIPBOARD,(\\s*)",
     "new ClickEvent.CopyToClipboard(\\1"),
    ("re:new HoverEvent\\(\\s*HoverEvent\\.Action\\.SHOW_TEXT,(\\s*)", "new HoverEvent.ShowText(\\1"),
    # Las teclas configuradas se comparan contra el evento entero.
    ("re:\\.matches\\(\\w+, \\w+\\)", ".matches(wcKey)"),
    # La categoria de un keybind es un objeto registrado, no una clave suelta: la
    # de idioma pasa a ser key.category.<namespace>.<path> (esta en los lang).
    ("re:\"key\\.categories\\.wavechat\"",
     "net.minecraft.client.KeyMapping.Category.register(\n"
     "\t\t\t\t\t\tnet.minecraft.resources.ResourceLocation.fromNamespaceAndPath(\n"
     "\t\t\t\t\t\t\t\txyz.w4ve.wavemotes.WaveMotes.MOD_ID, \"wavechat\"))"),
    # ChatScreen guarda si el texto es un borrador.
    ("re:new ChatScreen\\((\"[^\"]*\")\\)", "new ChatScreen(\\1, false)"),
    # La misma llamada con una variable, y con el paquete por delante: asi la
    # hace el reproductor al dejar una invitacion en la barra de chat.
    ("re:new (?:net\\.minecraft\\.client\\.gui\\.screens\\.)?ChatScreen\\((\\w+)\\)",
     "new net.minecraft.client.gui.screens.ChatScreen(\\1, false)"),
    # ---------------------------------------------------------------- perfiles
    # GameProfile es un record, y la sesion de Mojang cuelga de los servicios.
    (".getMinecraftSessionService()", ".services().sessionService()"),
    (".getProfile().getName()", ".getProfile().name()"),
    (".getProfile().getId()", ".getProfile().id()"),
    (".getGameProfile().getName()", ".getGameProfile().name()"),
    (".getGameProfile().getId()", ".getGameProfile().id()"),
    # ---------------------------------------------------------------- varios
    ("getWindow().getWindow()", "getWindow().handle()"),
]

FILES_1_21_10 = {
    "mixin/NativeChatScreenMixin.java": [
        ("@Shadow @Final protected EditBox input;", "@Shadow protected EditBox input;"),
    ],
    "chat/NativeProfileScreen.java": [
        ('new MultiLineEditBox(font,x,118,size,Math.max(30,height-210),Component.literal(net.minecraft.client.resources.language.I18n.get("wavechat.native.bio_hint")),Component.literal(net.minecraft.client.resources.language.I18n.get("wavechat.native.bio")))',
         'MultiLineEditBox.builder().setX(x).setY(118).setPlaceholder(Component.literal(net.minecraft.client.resources.language.I18n.get("wavechat.native.bio_hint")))'
         '.build(font,size,Math.max(30,height-210),Component.literal(net.minecraft.client.resources.language.I18n.get("wavechat.native.bio")))'),
    ],
    "chat/NativeChatProjection.java": [
        (".getNarrator().sayChat(", ".getNarrator().sayChatQueued("),
    ],
    # La caja del chat dejo de ser final (ahora se reasigna al restaurar la
    # pantalla), y un @Shadow @Final sobre un campo que no lo es no arranca.
    "mixin/ChatScreenMixin.java": [
        ("@Shadow @Final protected EditBox input;", "@Shadow protected EditBox input;"),
    ],
    # El libro guarda sin decir si es para firmar: saveChanges se quedo sin
    # parametro, y el handler tiene que tener la misma firma o no arranca.
    "mixin/BookEditScreenMixin.java": [
        ("private void wavemotes$expandEmotes(boolean signing, CallbackInfo ci) {",
         "private void wavemotes$expandEmotes(CallbackInfo ci) {"),
    ],
    # Los tres @Redirect que envuelven drawString devuelven void ahora. El
    # descriptor lo arregla la tabla de arriba; aca cambia lo que hacian con la X
    # que devolvia, que era pasarsela al chat.
    "mixin/ChatComponentMixin.java": [
        ("\tprivate int wavemotes$drawLine(", "\tprivate void wavemotes$drawLine("),
        ("\t\tint drawn = AnimatedEmotes.draw(graphics, font, text, x, y, color);\n"
         "\t\tif (drawn >= 0) {\n\t\t\treturn drawn;\n\t\t}",
         "\t\tif (AnimatedEmotes.draw(graphics, font, text, x, y, color) >= 0) {\n\t\t\treturn;\n\t\t}"),
        ("\t\t\t\tChatMediaRenderer.draw(graphics, marker, x, sliceTop, lineHeight, alpha);\n"
         "\t\t\t\treturn x;",
         "\t\t\t\tChatMediaRenderer.draw(graphics, marker, x, sliceTop, lineHeight, alpha);\n"
         "\t\t\t\treturn;"),
        ("\t\treturn graphics.drawString(font, text, x, y, color);",
         "\t\tgraphics.drawString(font, text, x, y, color);"),
        # El chat dibuja cada linea desde un lambda de render, no desde render.
        # El nombre sintetico es el mismo en dev y en produccion (intermediary).
        ("\t\t\tmethod = \"render\",\n\t\t\tat = @At(value = \"INVOKE\",\n"
         "\t\t\t\t\ttarget = \"Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;III)V\"))",
         "\t\t\tmethod = \"method_71991\",\n\t\t\tat = @At(value = \"INVOKE\",\n"
         "\t\t\t\t\ttarget = \"Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;III)V\"))"),
    ],
    # La caja de texto dibuja con la sobrecarga que ademas dice si lleva sombra,
    # asi que el redirect gana ese parametro y se lo devuelve tal cual.
    "mixin/EditBoxMixin.java": [
        # charTyped takes the event object; same shim as the sign's picker.
        ("\tprivate void wavemotes$pickerChars(char character, int modifiers,\n",
         "\tprivate void wavemotes$pickerChars(net.minecraft.client.input.CharacterEvent wcChar,\n"),
        ("\t\tif (Minecraft.getInstance().screen instanceof xyz.w4ve.wavemotes.client.reply.PickerTyping host\n",
         "\t\tchar character = (char) wcChar.codepoint();\n"
         "\t\tif (Minecraft.getInstance().screen instanceof xyz.w4ve.wavemotes.client.reply.PickerTyping host\n"),
        ("Lnet/minecraft/util/FormattedCharSequence;III)V\"))",
         "Lnet/minecraft/util/FormattedCharSequence;IIIZ)V\"))"),
        ("\tprivate int wavemotes$drawExternalPreview(GuiGraphics graphics, Font font,\n"
         "\t\t\tFormattedCharSequence text, int x, int y, int color) {",
         "\tprivate void wavemotes$drawExternalPreview(GuiGraphics graphics, Font font,\n"
         "\t\t\tFormattedCharSequence text, int x, int y, int color, boolean shadow) {"),
        ("        int drawn = AnimatedEmotes.drawIntroduced(graphics, font, text, x, y, color,progress);\n"
         "\t\treturn drawn >= 0 ? drawn : graphics.drawString(font, text, x, y, color);",
         "\t\tif (AnimatedEmotes.drawIntroduced(graphics, font, text, x, y, color,progress) < 0) {\n"
         "\t\t\tgraphics.drawString(font, text, x, y, color, shadow);\n\t\t}"),
        # 1.21.9 measures the cursor with font.width(applyFormat(...)) instead of
        # taking the x that drawString returned, so the emoji font has to be in
        # the formatted text itself or the caret lands inside the emoji.
        ("\t/** Paints the emote marks prepared by the chat box formatter. */",
         "\t@Inject(method = \"applyFormat\", at = @At(\"RETURN\"), cancellable = true)\n"
         "\tprivate void wavemotes$emojiFormat(String text, int offset,\n"
         "\t\t\torg.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<FormattedCharSequence> cir) {\n"
         "\t\tcir.setReturnValue(wavemotes$emoji(cir.getReturnValue()));\n\t}\n\n"
         "\t/** Paints the emote marks prepared by the chat box formatter. */"),
    ],
    "mixin/SuggestionsListMixin.java": [
        ("\tprivate int wavemotes$drawExternalSuggestion(", "\tprivate void wavemotes$drawExternalSuggestion("),
        ("\t\t\treturn graphics.drawString(font, \":\" + external.name() + \":\", x + 12, y, color);\n"
         "\t\t}\n\t\treturn graphics.drawString(font, text, x, y, color);",
         "\t\t\tgraphics.drawString(font, \":\" + external.name() + \":\", x + 12, y, color);\n"
         "\t\t\treturn;\n\t\t}\n\t\tgraphics.drawString(font, text, x, y, color);"),
    ],
    # El ClickEvent que vanilla esconde en "Saved screenshot as ..." ahora es un
    # record propio, asi que se pregunta por el tipo y se pide el archivo.
    "mixin/ScreenshotMixin.java": [
        # `_grab` desaparecio: la sobrecarga larga de `grab` es la que hace el
        # trabajo y por la que pasa tambien la corta (comprobado en el bytecode).
        ("@ModifyVariable(method = \"_grab\", at = @At(\"HEAD\"), argsOnly = true, index = 3)",
         "@ModifyVariable(method = \"grab(Ljava/io/File;Ljava/lang/String;\"\n"
         "\t\t\t+ \"Lcom/mojang/blaze3d/pipeline/RenderTarget;ILjava/util/function/Consumer;)V\",\n"
         "\t\t\tat = @At(\"HEAD\"), argsOnly = true, index = 4)"),
        ("\t\t\tif (found[0] == null && click != null\n"
         "\t\t\t\t\t&& click.getAction() == ClickEvent.Action.OPEN_FILE) {\n"
         "\t\t\t\tfound[0] = click.getValue();",
         "\t\t\tif (found[0] == null && click instanceof ClickEvent.OpenFile open) {\n"
         "\t\t\t\tfound[0] = open.file().getPath();"),
    ],
    # El evento de click de Fabric tambien viaja en un objeto.
    "upload/ScreenshotShelf.java": [
        ("(s, mouseX, mouseY, button) -> !click(s, mouseX, mouseY, button));",
         "(s, wcMouse) -> !click(s, wcMouse.x(), wcMouse.y(), wcMouse.button()));"),
    ],
    # CommandSuggestions no recibe el doble click.
    "dm/DirectMessagesScreen.java": [
        ("suggestions.mouseClicked(wcMouse, wcDouble)", "suggestions.mouseClicked(wcMouse)"),
    ],
    # Lo mismo dentro de la linea: el ancho ya lo tenia medido cada trozo, que es
    # de donde salia la X que devolvia drawString.
    "media/AnimatedEmotes.java": [
        ("\t\t\t\tcx = graphics.drawString(font, p.text(), cx, y, color);",
         "\t\t\t\tgraphics.drawString(font, p.text(), cx, y, color);\n\t\t\t\tcx += p.width();"),
        # El comentario del flush se va con el flush: aca ya no hay dos caminos de
        # dibujo, todo pasa por la misma cola.
        ("\t\t\t\t// GuiGraphics text is queued, while the bitmap is drawn immediately with\n"
         "\t\t\t\t// BufferUploader. Flushing first stops both paths from sharing an open\n"
         "\t\t\t\t// buffer (and the GL_INVALID_OPERATION that made saved external emotes\n"
         "\t\t\t\t// disappear).\n", ""),
    ],
    # El nombre de la textura ya no es opcional: sirve para el volcado de
    # depuracion. Y con los pixeles ya soltados, close() libera el id de GL solo,
    # asi que el releaseId a mano de 1.21 sobra (y no existe).
    "media/MediaAsset.java": [
        ("new DynamicTexture(media.atlas())",
         "new DynamicTexture(() -> \"wavechat/media\", media.atlas())"),
        ("\t\t\t// With the pixels already dropped, DynamicTexture.close() goes down the\n"
         "\t\t\t// branch that does NOT free the GL id: it has to be released by hand or\n"
         "\t\t\t// the texture leaks.\n"
         "\t\t\ttexture.releaseId();\n",
         "\t\t\ttexture.close();\n"),
    ],
    # El giro del disco: la GUI de 1.21.10 transforma en 2D, asi que no hay eje
    # que pasarle, y la mezcla la lleva ahora la propia tuberia de render.
    "music/MusicHud.java": [
        ("graphics.pose().mulPose(Axis.ZP.rotationDegrees((float) angle));",
         "graphics.pose().rotate((float) Math.toRadians(angle));"),
        ("\t\tRenderSystem.enableBlend();\n", ""),
        ("\t\tRenderSystem.disableBlend();\n", ""),
        ("import com.mojang.blaze3d.systems.RenderSystem;\n", ""),
        ("import com.mojang.math.Axis;\n", ""),
    ],
    "music/AlbumArt.java": [
        ('\t\tgraphics.blit(texture, x, y, width, height, 0F, 0F, SIZE, SIZE, SIZE, SIZE);',
         "\t\tgraphics.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED,\n"
         "\t\t\t\ttexture, x, y, 0F, 0F, width, height, SIZE, SIZE, SIZE, SIZE);"),
        ("new DynamicTexture(round)",
         "new DynamicTexture(() -> \"wavechat/album\", round)"),
    ],
    "upload/ScreenshotEditorScreen.java": [
        ("image.setPixel(x, y, argbToAbgr(COLORS[colorIndex]));",
         "image.setPixel(x, y, COLORS[colorIndex]);"),
        ("new DynamicTexture(image)", "new DynamicTexture(() -> \"wavechat/editor\", image)"),
        # La imagen se muestrea entera y se dibuja al tamano de la vista: la
        # sobrecarga sin region es la que NO escala (ver el fix de 3.7.1).
        ("graphics.blit(textureId, viewX, viewY, viewW, viewH, 0.0F, 0.0F,\n"
         "\t\t\t\timage.getWidth(), image.getHeight(), image.getWidth(), image.getHeight());",
         "graphics.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, textureId,\n"
         "\t\t\t\tviewX, viewY, 0.0F, 0.0F, viewW, viewH,\n"
         "\t\t\t\timage.getWidth(), image.getHeight(), image.getWidth(), image.getHeight());"),
    ],
    # PlayerSkin cambio de paquete otra vez, y pedir la skin de un perfil pasa a
    # llamarse get: devuelve el mismo Optional dentro de un CompletableFuture.
    "dm/PlayerFaces.java": [
        ("import net.minecraft.resources.ResourceLocation;",
         "import net.minecraft.resources.ResourceLocation;\nimport net.minecraft.world.entity.player.PlayerSkin;"),
        ("Map<UUID, ResourceLocation> CACHE", "Map<UUID, PlayerSkin> CACHE"),
        ("ResourceLocation skin = skin(", "PlayerSkin skin = skin("),
        ("private static ResourceLocation skin(", "private static PlayerSkin skin("),
        ("ResourceLocation known = CACHE.get(id);", "PlayerSkin known = CACHE.get(id);"),
        ("ResourceLocation texture = info.getSkin().texture();", "PlayerSkin texture = info.getSkin();"),
        (".getSkinManager().getOrLoad(", ".getSkinManager().get("),
        (".thenAccept(playerSkin -> cacheSkin(id, playerSkin.texture()))",
         ".thenAccept(playerSkin -> playerSkin.ifPresent(s -> cacheSkin(id, s)))"),
        ("private static void cacheSkin(UUID id, ResourceLocation texture)", "private static void cacheSkin(UUID id, PlayerSkin texture)"),
        ("if (!defaultSkin(texture))", "if (!defaultSkin(texture.body().texturePath()))"),
        # 5.0: GameProfile es un record con un PropertyMap inmutable.
        ('profile.getProperties().get("textures")', 'profile.properties().get("textures")'),
        ('GameProfile profile = new GameProfile(id, name); profile.getProperties().put("textures", new com.mojang.authlib.properties.Property("textures", value, signature)); return profile;',
         'return new GameProfile(id, name, new com.mojang.authlib.properties.PropertyMap(com.google.common.collect.ImmutableMultimap.of("textures", new com.mojang.authlib.properties.Property("textures", value, signature))));'),
    ],
}

# New editor and compact chat code also uses integer Z/scale arguments and
# compact method signatures. Keep these conversions limited to GUI APIs.
SINCE_1_21_10.extend([
    (r"re:(\w+)\(double (\w+),double (\w+),int (\w+),CallbackInfoReturnable<Boolean> (\w+)\)\{",
     r"\1(net.minecraft.client.input.MouseButtonEvent wcMouse,boolean wcDouble,CallbackInfoReturnable<Boolean> \5){"
     r"double \2=wcMouse.x();double \3=wcMouse.y();int \4=wcMouse.button();"),
    (r"re:\.pose\(\)\.translate\(([^;\n]*?),\s*0\)", r".pose().translate(\1)"),
    (r"re:\.pose\(\)\.scale\(([^;\n]*?),\s*1\)", r".pose().scale(\1)"),
    ("g.pose().translate(4,0,50);", "g.nextStratum();g.pose().translate(4,0);"),
    (r"re:boolean mouseClicked\(double (\w+),double (\w+),int (\w+)\)\{",
     "boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent wcMouse, boolean wcDouble) {\n"
     r"double \1=wcMouse.x();double \2=wcMouse.y();int \3=wcMouse.button();"),
    (r"re:boolean mouseReleased\(double (\w+),double (\w+),int (\w+)\)\{",
     "boolean mouseReleased(net.minecraft.client.input.MouseButtonEvent wcMouse) {\n"
     r"double \1=wcMouse.x();double \2=wcMouse.y();int \3=wcMouse.button();"),
    (r"re:boolean mouseDragged\(double (\w+),double (\w+),int (\w+),double (\w+),double (\w+)\)\{",
     "boolean mouseDragged(net.minecraft.client.input.MouseButtonEvent wcMouse,double "
     r"\4,double \5) { double \1=wcMouse.x();double \2=wcMouse.y();int \3=wcMouse.button();"),
    (r"re:boolean keyPressed\(int (\w+),int (\w+),int (\w+)\)\{",
     "boolean keyPressed(net.minecraft.client.input.KeyEvent wcKey) {\n"
     r"int \1=wcKey.key();int \2=wcKey.scancode();int \3=wcKey.modifiers();"),
    ("hasControlDown()", "wcKey.hasControlDown()"),
    ("new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND,",
     "new net.minecraft.network.chat.ClickEvent.RunCommand("),
])

# NativeImage no longer exposes PNG bytes. Encode losslessly on the existing
# sharing worker, and clean the temporary file even when encoding fails.
png_bytes = ("byte[] data;java.nio.file.Path png=java.nio.file.Files.createTempFile(\"wavechat-share-\",\".png\");"
             "try{output.writeToFile(png);data=java.nio.file.Files.readAllBytes(png);}"
             "finally{java.nio.file.Files.deleteIfExists(png);}")
FILES_1_21_4["upload/ScreenshotEditorScreen.java"].extend([
    ("viewScale<1,false,false,false);", "false);"),
    ("byte[] data=output.asByteArray();", png_bytes),
])
FILES_1_21_10["upload/ScreenshotEditorScreen.java"].extend([
    ("texture.bind();\n        image.upload(0,dirtyX0,dirtyY0,dirtyX0,dirtyY0,dirtyX1-dirtyX0+1,dirtyY1-dirtyY0+1,viewScale<1,false,false,false);",
     "com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture.getTexture(),image,0,0,dirtyX0,dirtyY0,dirtyX1-dirtyX0+1,dirtyY1-dirtyY0+1,dirtyX0,dirtyY0);"),
    ("byte[] data=output.asByteArray();", png_bytes),
])
FILES_1_21_10['reply/ChatReply.java'] = [
    ('.withFont(net.minecraft.resources.ResourceLocation.withDefaultNamespace("uniform"))',
     '.withFont(new net.minecraft.network.chat.FontDescription.Resource(net.minecraft.resources.ResourceLocation.withDefaultNamespace("uniform")))'),
]

# The sign screen still declares charTyped, now with the event object; the
# generic rules only rewrite the (int, int, int) and (double, double, int) handlers.
FILES_1_21_10['mixin/SignEditScreenMixin.java'] = [
    ('drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)I"))',
     'drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)V"))'),
    ('private int wavemotes$previewInColour(', 'private void wavemotes$previewInColour('),
    ('\t\t\treturn graphics.drawString(font, text, x, y, color, shadow);\n\t\t}\n'
     '\t\treturn graphics.drawString(font, xyz.w4ve.wavemotes.client.SignEmotes.colour(text), x, y, color, shadow);',
     '\t\t\tgraphics.drawString(font, text, x, y, color, shadow);\n\t\t\treturn;\n\t\t}\n'
     '\t\tgraphics.drawString(font, xyz.w4ve.wavemotes.client.SignEmotes.colour(text), x, y, color, shadow);'),
    ('private void wavemotes$pickerChars(char character, int modifiers, CallbackInfoReturnable<Boolean> cir) {',
     'private void wavemotes$pickerChars(net.minecraft.client.input.CharacterEvent wcChar, CallbackInfoReturnable<Boolean> cir) {\n'
     '\t\tchar character = (char) wcChar.codepoint();'),
]
FILES_1_21_10['EmojiFont.java'] = [
    ('return Style.DEFAULT_FONT.equals(style.getFont());',
     'return net.minecraft.network.chat.FontDescription.DEFAULT.equals(style.getFont());'),
    ('return id.equals(style.getFont());',
     'return new net.minecraft.network.chat.FontDescription.Resource(id).equals(style.getFont());'),
    ('return style.withFont(onMineWave() ? MINEWAVE_ID : ID);',
     'return style.withFont(new net.minecraft.network.chat.FontDescription.Resource(onMineWave() ? MINEWAVE_ID : ID));'),
]

# 1.21.4 dropped one of the two booleans of NativeImage.upload.
FILES_1_21_4["media/GlyphTextureWriter.java"] = [
    ("frames.upload(0, dstX, dstY, srcX, srcY, width, height, false, false);",
     "frames.upload(0, dstX, dstY, srcX, srcY, width, height, false);"),
]

# 1.21.9: a bitmap glyph's upload also receives the GPU texture it goes into.
FILES_1_21_10['mixin/BitmapGlyphUploadMixin.java'] = [
    ("wavemotes$noteSlot(int x, int y, CallbackInfo ci)",
     "wavemotes$noteSlot(int x, int y, com.mojang.blaze3d.textures.GpuTexture texture, CallbackInfo ci)"),
]

# 1.21.6 rehizo el dibujo de la GUI (estratos, matrices 2D, dibujo en diferido), pero la
# entrada por eventos, las categorias de keybind, GameProfile como record y la ventana
# con handle() llegaron en 1.21.9. La 1.21.6 usa las reglas de 1.21.10 menos esas.
NEEDS_1_21_9 = ("wcMouse", "wcKey", "wcChar", "KeyMapping.Category", ".services()",
                "getProfile()", "getGameProfile()", ".handle()",
                # El borrador del chat (el segundo argumento de ChatScreen) tambien es de 1.21.9.
                "ChatScreen(\\1, false)",
                # El cursor medido con applyFormat (EditBox) no existe antes de 1.21.9.
                '"applyFormat"')
# Archivos cuyo cambio entero es de 1.21.9: FontDescription y PlayerSkin en su paquete nuevo.
# reply/ChatReply.java (5.0): su unica regla es la de FontDescription.
FILES_ONLY_1_21_9 = {"EmojiFont.java", "dm/PlayerFaces.java", "reply/ChatReply.java"}


def before_1_21_9(rules):
    return [rule for rule in rules if not any(mark in rule[0] + rule[1] for mark in NEEDS_1_21_9)]


SINCE_1_21_6 = before_1_21_9(SINCE_1_21_10)
FILES_1_21_6 = {name: before_1_21_9(pairs) for name, pairs in FILES_1_21_10.items()
                if name not in FILES_ONLY_1_21_9}
FILES_1_21_6 = {name: pairs for name, pairs in FILES_1_21_6.items() if pairs}
# 5.0: emotes vivos de la comunidad. En 1.21.6-1.21.8 BakedGlyph sigue siendo una clase, pero
# su constructor pide la vista de la textura (desde 1.21.9 es una interfaz: variants/1.21.10).
FILES_1_21_6["LiveGlyphAdapter.java"] = [
    ("return new BakedGlyph(GlyphRenderTypes.createForColorTexture(asset.textureId()),\n",
     "return new BakedGlyph(GlyphRenderTypes.createForColorTexture(asset.textureId()),\n"
     "                net.minecraft.client.Minecraft.getInstance().getTextureManager().getTexture(asset.textureId()).getTextureView(),\n"),
]

RULES = {
    "1.21.4": SINCE_1_21_4,
    "1.21.6": SINCE_1_21_4 + SINCE_1_21_6,
    "1.21.8": SINCE_1_21_4 + SINCE_1_21_6,
    "1.21.10": SINCE_1_21_4 + SINCE_1_21_10,
    "1.21.11": SINCE_1_21_4 + SINCE_1_21_10,
}
FILE_RULES = {
    "1.21.4": FILES_1_21_4,
    "1.21.6": {**FILES_1_21_4, **FILES_1_21_6},
    "1.21.8": {**FILES_1_21_4, **FILES_1_21_6},
    "1.21.10": {**FILES_1_21_4, **FILES_1_21_10},
    "1.21.11": {**FILES_1_21_4, **FILES_1_21_10},
}

# 1.21.11 es la 1.21.10 con renames de Mojang por encima. Estas reglas se pasan DESPUES de
# copiar los variants y tambien sobre ellos, porque los archivos de variants/1.21.10 usan
# los nombres viejos igual que el resto del arbol.
LATE_RULES = {
    "1.21.11": [
        ("ResourceLocation", "Identifier"),
        # Util se mudo al paquete util.
        ("import net.minecraft.Util;", "import net.minecraft.util.Util;"),
        # ChatComponent ya no dice donde cae el puntero: lo calcula chat/ChatHit
        # (variants/1.21.11) con la misma cuenta que tenia 1.21.10.
        (r"re:\b\w+\.wavemotes\$screenToChatX\(", "xyz.w4ve.wavemotes.client.chat.ChatHit.chatX("),
        (r"re:\b\w+\.wavemotes\$screenToChatY\(", "xyz.w4ve.wavemotes.client.chat.ChatHit.chatY("),
        (r"re:\b\w+\.wavemotes\$getMessageLineIndexAt\(", "xyz.w4ve.wavemotes.client.chat.ChatHit.lineAt("),
        ("this.minecraft.gui.getChat().getClickedComponentStyleAt(", "xyz.w4ve.wavemotes.client.chat.ChatHit.styleAt("),
        ("this.minecraft.gui.getChat().getScale()", "xyz.w4ve.wavemotes.client.chat.ChatHit.scale()"),
        ("this.minecraft.gui.getChat().getWidth()", "xyz.w4ve.wavemotes.client.chat.ChatHit.width()"),
        # Los permisos pasaron de un nivel entero a PermissionSet (server/HubNotice.java).
        ("return player.hasPermissions(OP_LEVEL);",
         "return player.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER);"),
    ],
}

# Lo mismo pero por archivo, y como en FILE_RULES cada regla tiene que encontrar su texto.
SAMPLER = ("com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().getSampler("
           "com.mojang.blaze3d.textures.AddressMode.REPEAT, com.mojang.blaze3d.textures.AddressMode.REPEAT, "
           "{f}, {f}, false)")
FILTER = "{b} ? com.mojang.blaze3d.textures.FilterMode.LINEAR : com.mojang.blaze3d.textures.FilterMode.NEAREST"
LATE_FILE_RULES = {
    "1.21.11": {
        "mixin/ChatComponentAccessor.java": [
            ("\t@Invoker(\"screenToChatX\")\n\tdouble wavemotes$screenToChatX(double x);\n\n"
             "\t@Invoker(\"screenToChatY\")\n\tdouble wavemotes$screenToChatY(double y);\n\n"
             "\t@Invoker(\"getMessageLineIndexAt\")\n"
             "\tint wavemotes$getMessageLineIndexAt(double chatX, double chatY);\n\n", ""),
        ],
        "mixin/ChatComponentMixin.java": [
            ("int chatWidth = Mth.floor(self.getWidth() / self.getScale());",
             "int chatWidth = Mth.floor(xyz.w4ve.wavemotes.client.chat.ChatHit.width() / xyz.w4ve.wavemotes.client.chat.ChatHit.scale());"),
            # El click del chat ahora lo busca un ClickableStyleFinder: se le da la respuesta
            # de WaveChat (cualquier estilo, como getClickedComponentStyleAt) y vanilla sigue.
            ("    @Inject(method=\"getClickedComponentStyleAt\",at=@At(\"HEAD\"),cancellable=true)\n"
             "    private void wavemotes$ownStyle(double x,double y,org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.network.chat.Style> cir){\n"
             "        if(xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.active())cir.setReturnValue(xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.styleAt(x,y));\n"
             "    }\n",
             "\t@Inject(method = \"captureClickableText\", at = @At(\"HEAD\"), cancellable = true)\n"
             "\tprivate void wavemotes$ownStyle(net.minecraft.client.gui.ActiveTextCollector out, int guiHeight,\n"
             "\t\t\tint ticks, boolean focused, CallbackInfo ci) {\n"
             "\t\tif (!(out instanceof net.minecraft.client.gui.ActiveTextCollector.ClickableStyleFinder)) return;\n"
             "\t\tvar finder = (xyz.w4ve.wavemotes.client.mixin.ClickableStyleFinderAccessor) out;\n"
             "\t\tnet.minecraft.network.chat.Style style = xyz.w4ve.wavemotes.client.chat.ChatHit.styleAt(finder.wavemotes$testX(), finder.wavemotes$testY());\n"
             "\t\tif (style == null) return;\n"
             "\t\tfinder.wavemotes$setResult(style);\n"
             "\t\tci.cancel();\n"
             "\t}\n"),
            # render gano la fuente delante y el cambio de cursor detras.
            ("@Inject(method = \"render\", at = @At(\"HEAD\"), cancellable = true)\n"
             "\tprivate void wavemotes$pumpUploads(GuiGraphics graphics, int tickCount, int mouseX, int mouseY,\n"
             "\t\t\tboolean focused, CallbackInfo ci) {",
             "@Inject(method = \"render(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/gui/Font;IIIZZ)V\",\n"
             "\t\t\tat = @At(\"HEAD\"), cancellable = true)\n"
             "\tprivate void wavemotes$pumpUploads(GuiGraphics graphics, Font font, int tickCount, int mouseX, int mouseY,\n"
             "\t\t\tboolean focused, boolean changeCursor, CallbackInfo ci) {"),
            # En 1.21.11 el tooltip y la mano salen al DIBUJAR el texto con un colector, y el
            # chat propio dibuja con drawString: se piden a mano con el estilo bajo el puntero,
            # como hacia ChatScreen hasta 1.21.10.
            ("xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.render(graphics, tickCount, mouseX, mouseY, focused);",
             "xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.render(graphics, tickCount, mouseX, mouseY, focused);\n"
             "\t\t\tif (focused) {\n"
             "\t\t\t\tnet.minecraft.network.chat.Style hovered = xyz.w4ve.wavemotes.client.chat.ChatHit.styleAt(mouseX, mouseY);\n"
             "\t\t\t\tif (hovered != null) {\n"
             "\t\t\t\t\tgraphics.renderComponentHoverEffect(font, hovered, mouseX, mouseY);\n"
             "\t\t\t\t\tif (hovered.getClickEvent() != null || ChatLinks.urlOf(hovered) != null)\n"
             "\t\t\t\t\t\tgraphics.requestCursor(com.mojang.blaze3d.platform.cursor.CursorTypes.POINTING_HAND);\n"
             "\t\t\t\t}\n"
             "\t\t\t}"),
            # Cada linea se dibuja ahora en mixin/ChatLineDrawMixin (variants/1.21.11).
            (r"re:\n\t@Redirect\(\s*method = \"method_71991\".*\n\}\s*$", "\n}\n"),
        ],
        "chat/MinecraftChatRenderer.java": [
            ("double scale=nativeChat.getScale();", "double scale=xyz.w4ve.wavemotes.client.chat.ChatHit.scale();"),
            ("nativeChat.getWidth()", "xyz.w4ve.wavemotes.client.chat.ChatHit.width()"),
            ("mc.font.getSplitter().componentStyleAtWidth(", "xyz.w4ve.wavemotes.client.chat.ChatHit.styleAtWidth("),
            # 5.0: la fila bajo el puntero con huecos de 3 px (ChatHit.lineAt la llama).
            ("Mth.floor(chat.getWidth()/chat.getScale())", "Mth.floor(xyz.w4ve.wavemotes.client.chat.ChatHit.width()/xyz.w4ve.wavemotes.client.chat.ChatHit.scale())"),
        ],
        "chat/ChatTimeline.java": [
            ("(chat.getWidth()/chat.getScale())", "(xyz.w4ve.wavemotes.client.chat.ChatHit.width()/xyz.w4ve.wavemotes.client.chat.ChatHit.scale())"),
        ],
        # 5.0: el chat nativo (NativeChatProjection/NativeChatInput) pregunta lo mismo que el
        # renderer de la 4.9, y en 1.21.11 ChatComponent ya no lo dice: lo calcula ChatHit.
        "chat/NativeChatProjection.java": [
            ("Minecraft.getInstance().gui.getChat().getWidth()", "xyz.w4ve.wavemotes.client.chat.ChatHit.width()"),
            ("(nativeChat.getWidth()/nativeChat.getScale())", "(xyz.w4ve.wavemotes.client.chat.ChatHit.width()/xyz.w4ve.wavemotes.client.chat.ChatHit.scale())"),
            ("Minecraft.getInstance().gui.getChat().getClickedComponentStyleAt(", "xyz.w4ve.wavemotes.client.chat.ChatHit.styleAt("),
        ],
        "chat/NativeChatInput.java": [
            ("Minecraft.getInstance().gui.getChat().getClickedComponentStyleAt(", "xyz.w4ve.wavemotes.client.chat.ChatHit.styleAt("),
        ],
        # BakedGlyph.createGlyph devuelve TextRenderable.Styled desde 1.21.11.
        "LiveGlyphAdapter.java": [
            ("public TextRenderable createGlyph(", "public TextRenderable.Styled createGlyph("),
        ],
        # Los clicks del chat los resuelve ChatScreen.handleComponentClicked(Style, boolean).
        "mixin/ScreenLinkMixin.java": [
            ("@Mixin(Screen.class)", "@Mixin(net.minecraft.client.gui.screens.ChatScreen.class)"),
            ("wavemotes$confirmModLink(Style style, CallbackInfoReturnable<Boolean> cir)",
             "wavemotes$confirmModLink(Style style, boolean insertion, CallbackInfoReturnable<Boolean> cir)"),
        ],
        "wavechat.client.mixins.json": [
            ('\t\t"ChatComponentMixin",\n',
             '\t\t"ChatComponentMixin",\n\t\t"ChatLineDrawMixin",\n\t\t"ChatLineDrawFocusedMixin",\n\t\t"ClickableStyleFinderAccessor",\n'
             # 12-dic (79ad590, rama port/26x; traido aqui el 14-dic): desde 1.21.11 MediaAsset y
             # el editor de capturas castean la textura a AbstractTextureAccessor (setSampler).
             # Sin registrar: ClassCastException al dibujar una imagen achicada.
             '\t\t"AbstractTextureAccessor",\n'),
        ],
        # El filtro ya no es un estado de la textura: es el sampler con el que se dibuja.
        "mixin/AbstractTextureAccessor.java": [
            ("\tGpuTexture wavemotes$texture();\n",
             "\tGpuTexture wavemotes$texture();\n\n"
             "\t@Accessor(\"sampler\")\n"
             "\tvoid wavemotes$setSampler(com.mojang.blaze3d.textures.GpuSampler sampler);\n"),
        ],
        "media/MediaAsset.java": [
            ("texture.setFilter(blur, false);",
             "((xyz.w4ve.wavemotes.client.mixin.AbstractTextureAccessor) texture).wavemotes$setSampler("
             + SAMPLER.format(f="(" + FILTER.format(b="blur") + ")") + ");"),
        ],
        "upload/ScreenshotEditorScreen.java": [
            ("import net.minecraft.client.renderer.RenderType;\n", ""),
            ("texture.setFilter(viewScale<1,false);",
             "((xyz.w4ve.wavemotes.client.mixin.AbstractTextureAccessor) texture).wavemotes$setSampler("
             + SAMPLER.format(f="(" + FILTER.format(b="viewScale<1") + ")") + ");"),
        ],
        # submitBlit pide tambien el sampler.
        "mixin/GuiGraphicsInvoker.java": [
            ("void wavemotes$submitBlit(RenderPipeline pipeline, GpuTextureView texture,",
             "void wavemotes$submitBlit(RenderPipeline pipeline, GpuTextureView texture,\n"
             "\t\t\tcom.mojang.blaze3d.textures.GpuSampler sampler,"),
        ],
        "media/ChatMediaRenderer.java": [
            ("RenderPipelines.GUI_TEXTURED, tex.getTextureView(),",
             "RenderPipelines.GUI_TEXTURED, tex.getTextureView(), tex.getSampler(),"),
        ],
        # El valor inicial va en builder(); withInitialValue ya no existe.
        "ConfigScreen.java": [
            (r"re:(CycleButton\.<\w+>builder\(.*?)\)(\s*\.withValues\([^\n]*\))\s*\.withInitialValue\(([^\n]*)\)\n",
             r"\1, \3)\2\n"),
        ],
        # Button es abstracto: el boton pinta su fondo y su icono en renderContents.
        "music/MusicControlButton.java": [
            ("\t@Override\n\tpublic void renderString(GuiGraphics graphics, Font font, int color) {",
             "\t@Override\n"
             "\tprotected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float delta) {\n"
             "\t\trenderDefaultSprite(graphics);\n"
             "\t\trenderString(graphics, net.minecraft.client.Minecraft.getInstance().font,\n"
             "\t\t\t\tnet.minecraft.util.ARGB.color(this.alpha, this.active ? -1 : -6250336));\n"
             "\t}\n\n"
             "\tprivate void renderString(GuiGraphics graphics, Font font, int color) {"),
        ],
    },
}

# Files a version rewrites whole, because the difference is a different shape and not a rename.
# ScreenshotToast is the only one: in 1.21 a toast draws and decides its visibility in one call,
# and from 1.21.2 those are three separate methods.
def variant_dir(version):
    # 1.21.8 es la 1.21.6 compilada contra otra version: mismos archivos.
    # 1.21.11 parte de los de 1.21.10 (ver variant_dirs).
    return VARIANTS / {"1.21.8": "1.21.6", "1.21.11": "1.21.10"}.get(version, version)


def variant_dirs(version):
    """Las carpetas a copiar, en orden: la heredada y luego la propia, si existe."""
    dirs = [variant_dir(version)]
    own = VARIANTS / version
    if own not in dirs:
        dirs.append(own)
    return [d for d in dirs if d.is_dir()]


def apply_rule(text, old, new):
    """Una regla, literal o `re:` (ver la cabecera del archivo)."""
    if old.startswith("re:"):
        return re.sub(old[3:], new, text, flags=re.DOTALL)
    return text.replace(old, new)


def properties_for(version):
    api, loom, modmenu = TARGETS[version]
    text = (ROOT / "gradle.properties").read_text(encoding="utf-8")
    source_api, source_loom, source_modmenu = TARGETS[SOURCE]
    text = text.replace(f"minecraft_version={SOURCE}\n", f"minecraft_version={version}\n")
    text = text.replace(f"minecraft_range={RANGES[SOURCE]}\n",
                        f"minecraft_range={RANGES.get(version, version)}\n")
    text = re.sub(r"^loom_version=.*$", f"loom_version={loom}", text, flags=re.MULTILINE)
    text = text.replace(f"fabric_api_version={source_api}", f"fabric_api_version={api}")
    text = text.replace(f"modmenu_version={source_modmenu}", f"modmenu_version={modmenu}")
    return text


def mod_version():
    text = (ROOT / "gradle.properties").read_text(encoding="utf-8")
    return text.split("mod_version=")[1].splitlines()[0].strip()


def prepare(version):
    """Copy the tree, drop the variant files on top, then run the table over the rest."""
    target = WORK / version
    shutil.rmtree(target, ignore_errors=True)
    target.mkdir(parents=True)

    for name in ("src", "gradle", "gradlew", "gradlew.bat", "build.gradle", "settings.gradle", "LICENSE"):
        source = ROOT / name
        if source.is_dir():
            shutil.copytree(source, target / name)
        elif source.is_file():
            shutil.copy2(source, target / name)

    (target / "gradle.properties").write_text(properties_for(version), encoding="utf-8")

    overridden = set()
    for directory in variant_dirs(version):
        for source in directory.rglob("*"):
            if source.is_file():
                destination = target / source.relative_to(directory)
                destination.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(source, destination)
                overridden.add(destination.resolve())

    rules = RULES.get(version, [])
    per_file = FILE_RULES.get(version, {})
    for path in (target / "src").rglob("*.java"):
        if path.resolve() in overridden:
            continue
        text = original = path.read_text(encoding="utf-8")
        for old, new in rules:
            text = apply_rule(text, old, new)
        for suffix, pairs in per_file.items():
            if not path.as_posix().endswith(suffix):
                continue
            for old, new in pairs:
                changed = apply_rule(text, old, new)
                if changed == text:
                    raise SystemExit(f"{version}: no encontre en {suffix}: {old[:60]}")
                text = changed
        if text != original:
            path.write_text(text, encoding="utf-8")

    late = LATE_RULES.get(version, [])
    late_files = LATE_FILE_RULES.get(version, {})
    if late or late_files:
        for path in (target / "src").rglob("*"):
            if path.suffix not in (".java", ".json") or not path.is_file():
                continue
            text = original = path.read_text(encoding="utf-8")
            if path.suffix == ".java":
                for old, new in late:
                    text = apply_rule(text, old, new)
            for suffix, pairs in late_files.items():
                if not path.as_posix().endswith(suffix):
                    continue
                for old, new in pairs:
                    changed = apply_rule(text, old, new)
                    if changed == text:
                        raise SystemExit(f"{version}: no encontre en {suffix}: {old[:60]}")
                    text = changed
            if text != original:
                path.write_text(text, encoding="utf-8")

    return target


# Las clases que tocan los mixins. Cargarlas es lo que hace que Mixin los aplique:
# hasta ese momento un objetivo que se movio (un metodo renombrado, un lambda que
# cambio de nombre, un parametro de mas) compila en verde y revienta en el juego.
MIXIN_TARGETS = [
    "net.minecraft.client.gui.components.ChatComponent",
    "net.minecraft.client.gui.screens.ChatScreen",
    "net.minecraft.client.gui.components.EditBox",
    "net.minecraft.client.gui.components.CommandSuggestions",
    "net.minecraft.client.gui.components.CommandSuggestions$SuggestionsList",
    "net.minecraft.client.gui.screens.inventory.BookEditScreen",
    "net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen",
    "net.minecraft.world.level.block.entity.SignText",
    # El chat desde el inventario cuelga de una clase u otra segun la version, asi
    # que la que no exista se anota y no cuenta como fallo.
    "net.minecraft.client.gui.screens.inventory.InventoryScreen",
    "net.minecraft.client.gui.screens.inventory.AbstractRecipeBookScreen",
    "net.minecraft.client.gui.screens.PauseScreen",
    "net.minecraft.client.Screenshot",
    "net.minecraft.client.gui.screens.Screen",
    "net.minecraft.server.packs.repository.PackRepository",
    "net.minecraft.client.gui.GuiGraphics",
    # Ojo: esta lista se escribe A MANO. Si añades un mixin y no lo añades aqui,
    # el selfcheck sigue diciendo que todo va bien sin haberlo mirado.
    "net.minecraft.client.gui.components.AbstractWidget",
    # Chat nativo y emotes en vivo (22-oct).
    "net.minecraft.client.multiplayer.chat.ChatListener",
    "net.minecraft.server.network.ServerGamePacketListenerImpl",
    "net.minecraft.client.multiplayer.ClientPacketListener",
    "net.minecraft.client.gui.font.FontSet",
    "xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer",
    # Emotes animados en la fuente (AnimatedGlyphs).
    "net.minecraft.client.renderer.texture.AbstractTexture",
    "net.minecraft.client.gui.font.FontTexture",
    "net.minecraft.client.gui.font.providers.BitmapProvider",
    "net.minecraft.client.gui.font.providers.BitmapProvider$Definition",
    "net.minecraft.client.gui.font.providers.BitmapProvider$Glyph",
    "net.minecraft.client.gui.font.providers.BitmapProvider$Glyph$1",
    "net.minecraft.client.renderer.GameRenderer",
    # 1.21.11: el chat se dibuja y se clica por estas (ChatLineDrawMixin y el accesor del
    # buscador de clicks). En las versiones de antes no existen.
    "net.minecraft.client.gui.components.ChatComponent$DrawingBackgroundGraphicsAccess",
    "net.minecraft.client.gui.components.ChatComponent$DrawingFocusedGraphicsAccess",
    "net.minecraft.client.gui.ActiveTextCollector$ClickableStyleFinder",
    # ServerSwitchChatMixin (5.1): el chat que sobrevive a /server.
    "net.minecraft.client.Minecraft",
]


def inject_selfcheck(target):
    """Deja el arbol de trabajo cargando los objetivos de los mixins al arrancar.

    Solo se toca la copia, nunca el repo: es una prueba, no una funcion del mod.
    """
    path = target / "src/client/java/xyz/w4ve/wavemotes/client/WaveMotesClient.java"
    text = path.read_text(encoding="utf-8")
    anchor = "\tpublic void onInitializeClient() {\n"
    if anchor not in text:
        raise SystemExit("selfcheck: no encontre onInitializeClient")
    text = text.replace(anchor, anchor + "\t\twavemotes$selfCheck();\n", 1)
    names = "".join(f"\t\t\t\"{name}\",\n" for name in MIXIN_TARGETS)
    method = (
        "\n\tprivate static void wavemotes$selfCheck() {\n"
        "\t\tString[] targets = {\n" + names + "\t\t};\n"
        "\t\tint ok = 0;\n"
        "\t\tint absent = 0;\n"
        "\t\tfor (String name : targets) {\n"
        "\t\t\ttry {\n"
        "\t\t\t\tClass.forName(name);\n"
        "\t\t\t\tok++;\n"
        "\t\t\t} catch (ClassNotFoundException e) {\n"
        "\t\t\t\tabsent++;\n"
        "\t\t\t\tWaveMotes.LOGGER.info(\"[SELFCHECK] {} no existe en esta version\", name);\n"
        "\t\t\t} catch (Throwable e) {\n"
        "\t\t\t\tWaveMotes.LOGGER.error(\"[SELFCHECK] {} -> {}\", name, e.toString());\n"
        "\t\t\t}\n"
        "\t\t}\n"
        "\t\tWaveMotes.LOGGER.info(\"[SELFCHECK] {} de {} objetivos ({} no existen aqui)\",\n"
        "\t\t\t\tok, targets.length, absent);\n"
        "\t}\n"
    )
    path.write_text(text.rstrip()[:-1] + method + "}\n", encoding="utf-8")


def stop_tree(process):
    """Para gradle Y el cliente que lanzo. En Windows terminate() solo mata el
    gradlew.bat y el juego se queda abierto (y con los archivos bloqueados)."""
    if os.name == "nt":
        subprocess.run(["taskkill", "/T", "/F", "/PID", str(process.pid)],
                       capture_output=True)
    else:
        process.terminate()
    try:
        process.wait(timeout=30)
    except subprocess.TimeoutExpired:
        process.kill()


def selfcheck(version, online=False):
    """Arranca el cliente y mira si los 14 mixins encuentran donde engancharse."""
    target = prepare(version)
    if not check_mixin_list(version, target):
        return False
    inject_selfcheck(target)
    flags = [] if online else ["--offline"]
    process = subprocess.Popen([str(target / GRADLEW), "runClient", *flags],
                               cwd=target, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                               text=True, env={**os.environ, "JAVA_HOME": str(JDK)})
    failures = []
    done = False
    try:
        for line in process.stdout:
            if "Mixin apply for mod" in line or "InvalidInjectionException" in line:
                failures.append(line.strip())
            if "[SELFCHECK]" in line:
                if " -> " in line: failures.append(line.strip())
                print(line.rstrip())
                if "objetivos" in line:
                    done = True
                    break
    finally:
        stop_tree(process)
    for failure in failures:
        print(failure)
    if not done:
        print(f"--- {version}: el cliente no llego a arrancar")
    return done and not failures


# Mixins del json principal que una version deja fuera A PROPOSITO. Cualquier otro que falte
# en el json YA GENERADO rompe el build y el selfcheck: el 14-dic la 1.21.6 salio sin
# LiveEmoteFontMixin (y 5 mas) porque su json era una copia de la 4.9 que nadie actualizo, y
# la 1.21.11 sin AbstractTextureAccessor. El selfcheck no lo ve: mira las clases objetivo,
# no si cada mixin esta registrado.
# AbstractTextureAccessor: en 1.21.6-1.21.10 nadie lo castea (el sampler llega en 1.21.11).
MIXIN_LEFT_OUT = {
    "1.21.6": {"AbstractTextureAccessor"},
    "1.21.8": {"AbstractTextureAccessor"},
    "1.21.10": {"AbstractTextureAccessor"},
}
MIXINS_JSON = "src/client/resources/wavechat.client.mixins.json"


def check_mixin_list(version, target):
    listed = lambda path: set(json.loads(path.read_text(encoding="utf-8"))["client"])
    missing = listed(ROOT / MIXINS_JSON) - listed(target / MIXINS_JSON) - MIXIN_LEFT_OUT.get(version, set())
    if missing:
        print(f"--- {version}: su wavechat.client.mixins.json no registra {sorted(missing)}"
              " (anadelos en su variante, o en MIXIN_LEFT_OUT si es a proposito)")
        return False
    return True


def build(version, errors_only, online=False):
    target = prepare(version)
    if not check_mixin_list(version, target):
        return False
    task = "compileClientJava" if errors_only else "build"
    # Offline by default: it is faster and keeps a build reproducible. A version
    # being added for the first time has nothing cached, so it needs --online once.
    flags = [] if online else ["--offline"]
    result = subprocess.run([str(target / GRADLEW), task, *flags, "-q"],
                            cwd=target, capture_output=True, text=True,
                            env={**os.environ, "JAVA_HOME": str(JDK)})
    if result.returncode != 0:
        print(f"--- {version}: NO compila")
        print(result.stdout or result.stderr)
        return False

    if errors_only:
        print(f"--- {version}: compila")
        return True

    jar = target / "build" / "libs" / f"wavechat-{mod_version()}+{version}.jar"
    if not jar.is_file():
        print(f"--- {version}: compilo pero no encuentro {jar.name}")
        return False
    output = ROOT / "build" / "libs" / jar.name
    output.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(jar, output)
    print(f"--- {version}: {output}")
    return True


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    errors_only = "--errors" in sys.argv
    online = "--online" in sys.argv
    check = "--selfcheck" in sys.argv
    versions = args or [v for v in TARGETS if v not in UNSHIPPED]
    for version in versions:
        if version not in TARGETS:
            print(f"{version} no esta en TARGETS")
            return 2
    ok = True
    for version in versions:
        if version == SOURCE and not args:
            continue
        ok = (selfcheck(version, online) if check else build(version, errors_only, online)) and ok
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
