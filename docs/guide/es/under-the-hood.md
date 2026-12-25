# Por dentro: cada mecánica y la trampa que escondía

[Cómo funciona](how-it-works.md) explica la idea general. Esta página baja un
piso: cómo hace WaveChat cada cosa, y sobre todo **por qué está hecha así**.
Casi cada detalle raro es la cicatriz de un problema real. Algunos parecen
tontos ("¿por qué los emotes no se escriben en los carteles?") y fueron de
los más difíciles.

Cada sección tiene tres partes: **lo que ves**, **cómo lo hace** y **la
trampa**: lo que salió mal y por qué la solución quedó así.

---

## 1. Dónde se prende WaveChat

**Lo que ves:** en MineWave todo funciona. En tu mundo de un jugador o en otro
server, el chat parece Minecraft normal.

**Cómo lo hace:** cada línea de chat pasa por una sola pregunta, "¿WaveChat
está activo aquí?". La respuesta es sí si el server anunció un hub, si está en
tu lista (`/wc` > Servers, que ya trae MineWave), o si elegiste "en todos
lados". Una sola puerta, no una por función: si cada pieza decidiera por su
cuenta, siempre habría una que se olvida y el mod se vería "medio apagado".

**La trampa:** hasta la 3.7 estaba prendido en todos lados, y kades, que usa el
mismo cliente para un server de pruebas, lo tenía metido donde no servía de
nada. Al limitarlo apareció otro problema: gente que tiene MineWave guardado
**por IP** o con un dominio propio que apunta al mismo lugar se quedaba sin el
mod, y habría pensado que se rompió. Por eso, si el nombre no está en la
lista, WaveChat resuelve la dirección **en segundo plano** (una consulta DNS en
el hilo del dibujo congela el juego) y se prende si lleva a la misma máquina.

---

## 2. Encontrar el hub del server

**Lo que ves:** nada. Entras y las fotos, los mensajes y la música funcionan.

**Cómo lo hace:** al entrar, el mod busca el hub en este orden: lo que diga el
jar del server, un registro DNS `_wavechat.<tu server>`, o lo que guardaste
con `/wc hub`. Después le pregunta `/hello`: "¿qué sabes hacer?", y **esconde
lo que ese hub no tenga** en vez de mostrar un botón que no hace nada.

**La trampa (1):** al principio las cinco direcciones (emotes, fotos, subidas,
música, actualizaciones) venían escritas dentro del mod, apuntando a MineWave.
Eso sirve para un solo server en el mundo. Lo que es "de una comunidad" ahora
vive en un solo archivo (`Preset.java`) y es solo el valor por defecto.

**La trampa (2):** media internet contesta "200 OK" a todo: los portales
cautivos de los hoteles, los dominios estacionados, los proxys de los
antivirus. Si el mod creyera cualquier 200, se "conectaría" a la página de
login de un wifi. Por eso un hub tiene que decir **qué software es**, y cada
uno de esos impostores tiene su prueba que lo rechaza.

**La trampa (3):** cada server numera sus emotes desde el mismo carácter
(`U+E000`). Con un solo caché, entrar a un server después de otro dejaba los
nombres del primero encima de los dibujos del segundo: escribías `:monke:` y
salía el emote de otra comunidad. Ahora cada server tiene su propio caché, y
al llegar a otro se sueltan los nombres del anterior.

---

## 3. Emotes

**Lo que ves:** escribes `:mon`, sale una lista, eliges, y en el chat aparece
el dibujo.

**Cómo lo hace:** un emote es **un solo carácter** del *área de uso privado* de
Unicode (desde `U+E000`), que las fuentes dejan vacío a propósito. WaveChat le
agrega a la fuente de Minecraft una imagen para cada uno de esos caracteres,
más grande que el texto para que se lea como emote. La lista que aparece es la
misma de los comandos `/` de vanilla, reutilizada: por eso se siente nativa.

Los emotes nuevos llegan solos: al entrar, el mod pide la lista al hub (un
*manifiesto* con nombre, carácter y huella de cada imagen), baja solo lo que
no tiene, y lo guarda en disco.

**La trampa (1): la recarga de recursos.** La primera versión de los emotes
vivos (2.0) armaba un resource pack y **recargaba los recursos del juego**,
ese congelón de varios segundos. Ahora cada emote nuevo se mete directo como
un carácter más de la fuente, en vivo: **nunca hay recarga**. Una prueba
automática cuenta las recargas y falla si hay una sola.

**La trampa (2): los resource packs tapaban emotes.** Los packs también usan
`U+E000` en adelante para sus íconos, y un pack que instalas gana sobre el mod.
Redstone Tweaks dibuja sus guías de contenedores en `U+E001`-`U+E015`, así que
21 emotes (`:flyingstone:` entre ellos) salían como una tabla de tiempos
gigante. Ahora, en el chat de MineWave, WaveChat mira primero sus propios
emotes; en el resto del juego (títulos de cofres, tooltips) el pack sigue
ganando, y en otros servers nada cambia.

**La trampa (3): mayúsculas.** Discord guarda el nombre con las mayúsculas que
tenía cuando se agregó, así que seis emotes venían en el jar escritos de una
forma y publicados de otra (`LieMeter` y `liemeter`), y salían **dos veces** en
la lista. Los nombres se comparan sin mayúsculas, y las dos formas funcionan.

**La trampa (4): choques con emojis.** `:EyEs:` es el emote de MineWave y
`:eyes:` es el 👀. Hay seis parejas así (`:monkey:` entre ellas). Regla: la
escritura exacta siempre gana, y el arranque del juego anota en el log las
parejas que chocan, para que agregar un emote que choca sea algo que sabes, no
algo que descubres cuando alguien escribe mal.

---

## 4. Emotes animados

**Lo que ves:** los GIFs se mueven en el chat, pero también en carteles,
libros, nombres y scoreboards.

**Cómo lo hace:** una fuente solo conoce **una** imagen por carácter. En vez
de dibujar el GIF encima, WaveChat **escribe el cuadro que toca directo en la
textura de la fuente**, varias veces por segundo. Así cualquier cosa que dibuje
ese carácter (un cartel, un libro, otro mod) lo dibuja moviéndose sin saberlo.
Solo lo ven moverse los que tienen el mod y solo en servers donde WaveChat está
activo; los demás ven el emote quieto.

**La trampa:** en la 4.9.8 se reconocía un emote solo por su carácter. Un pack
con un dibujo propio en el mismo carácter recibía uno de nuestros GIFs pintado
encima, estirado a su tamaño: un pack de redstone mostraba el logo de MineWave
y una cara sonriendo al lado de los cofres. Ahora solo se anima lo que de
verdad es un emote nuestro, y cualquier otra fuente queda intacta.

---

## 5. Emojis de Discord

**Lo que ves:** `:fire:` se vuelve 🔥, a color, como en Discord.

**Cómo lo hace:** trae 1900+ dibujos de Twemoji (los de Discord) en **su propia
fuente**, `wavechat:emoji`, que solo usa el texto de WaveChat: chat, mensajes
privados, reacciones, la lista y la caja del chat. Las banderas (🇨🇷 son dos
letras especiales juntas) vienen de Noto Color Emoji.

**La trampa:** al principio esos dibujos vivían en la fuente normal de
Minecraft, que es la fuente de **todo**. Resultado: ▶, ⬆, ❤, ✔ y © se volvían
emojis a color en carteles, scoreboards y mensajes de otros mods, para
cualquiera con WaveChat. Separarlos en su propia fuente hizo que el resto del
juego se viera exactamente como vanilla.

Otra parecida: de 1913 emojis del catálogo, el mod trae dibujo para unos 1410.
Los otros salían como filas de cuadritos con un número adentro. Ahora la
lista le **pregunta a la fuente que de verdad estás usando** si puede dibujar
cada uno, y solo ofrece esos.

---

## 6. Emotes en carteles

**Lo que ves:** un botoncito al lado de Listo abre la lista. Escribir
`:monke:` en un cartel se queda como texto.

**Cómo lo hace:** el botón mete el carácter del emote donde está el cursor.
Solo ofrece emotes de MineWave, porque un cartel lo leen personas sin el mod,
y lo que les dibuja el emote es el resource pack del server.

**La trampa (parece tonta):** antes, escribir `:nombre:` en un cartel se
convertía al apretar Listo. Así un cartel no decía lo que escribiste, y no
había forma de escribir `:algo:` literal. Además, Minecraft **tiñe cada
carácter con el color del texto del cartel**, negro por defecto, así que el
emote salía como una silueta negra. Con el mod se dibuja con sus colores; sin
el mod, teñir el cartel de blanco le muestra los colores a todos.

---

## 7. Fotos en el chat

**Lo que ves:** Ctrl+V, Enter, y todos ven la foto.

**Cómo lo hace:** la foto se achica, se sube al hub por HTTPS, y el hub
contesta con una etiqueta `[img:id:anchoxalto]`. Por el chat solo pasa esa
etiqueta; cada cliente con WaveChat la ve, pide la imagen y la dibuja.
Llevar las medidas en la etiqueta permite reservar el espacio exacto **antes**
de que llegue la imagen, así el chat no salta cuando carga. Los GIFs se
arman como una tira de cuadros en una sola textura, con un presupuesto de
megapíxeles para que diez GIFs gigantes no se coman la memoria de la tarjeta.

**¿Cómo sabe el hub que eres tú?** Al principio el cliente inventaba una
sesión y el hub se la confirmaba a Mojang, o sea que cada subida dependía de
que Mojang respondiera. Ahora el server donde juegas (que ya sabe quién eres)
**firma una notita**: "este es Steve, vale dos minutos, una vez". Sin el jar
en el server, se vuelve al camino viejo y nada se rompe.

**La trampa (1): la foto doble.** PyraLeft mandó una foto y salió dos veces.
Apretar Ctrl+V dos veces apilaba dos ventanas de "mandar imagen"; al mandar la
de arriba, volvía la de abajo sin texto y Enter la mandaba otra vez. Ahora la
misma imagen nunca se abre dos veces, y además el hub ignora la misma imagen
del mismo jugador al mismo canal durante 30 segundos.

**La trampa (2): la red de kades.** Su proveedor contestaba cada conexión al
server de fotos con una página de bloqueo, mientras su navegador abría la
misma dirección sin problema. Tres capas salieron de ahí:

- Java negocia HTTP/2 durante el saludo cifrado, y antivirus, firewalls y VPNs
  se atragantan con eso. Si muere ahí, se reintenta una vez con HTTP/1.1.
- Si sigue muerto, la misma descarga se pide por un **espejo** en
  `workers.dev`, y el resto de la sesión ya va por ahí.
- El informe de red completa el saludo TLS a mano y dice **quién firmó el
  certificado** (un antivirus que inspecciona HTTPS firma con su propio
  nombre), y si hay un filtro, nombra la página de bloqueo como culpable.

**La trampa (3):** una imagen que no se podía bajar dejaba un hueco en blanco.
Ahora el marco dice "Image failed. Click to open it" y abre la foto en el
navegador.

---

## 8. Videos

**Lo que ves:** un video de Discord muestra sus primeros segundos moviéndose,
con "▶ 0:25", y con un clic se abre entero en el navegador.

**La trampa:** el .mov de 17,6 MB de PyraLeft llegó como un link pelado. El
puente bajaba el video **entero** con un tope de 12 MB. Ahora lee solo los
primeros segundos, pese lo que pese, y el "▶ 0:25" está para que no se
confunda con un GIF.

---

## 9. Capturas, galería y álbum

**Lo que ves:** después de F2 aparece una repisa con la captura; en Capturas
puedes buscar, marcar favoritas, recortar, dibujar, mandar, borrar y subir al
álbum.

**Cómo lo hace:** lee la carpeta `screenshots/` del juego. Nada se mueve: lo
que borras en la galería se borra del disco (con doble clic, porque no hay
papelera), y lo que subes al álbum queda en el hub con un nombre hecho de su
contenido, así la misma foto subida dos veces se guarda una vez.

**La trampa (1):** el editor mostraba solo la esquina de arriba a la izquierda
de la foto. La función de dibujo recibía un solo tamaño para el origen y el
destino, así que cualquier captura más grande que el marco (o sea, todas) se
recortaba en vez de achicarse.

**La trampa (2):** Essential trae su propia interfaz de capturas. Si están las
dos, pelean. WaveChat se hace a un lado solo cuando ve la de Essential, con una
opción para elegir a mano.

**La trampa (3):** tres tarjetas de 160x90 tapaban media pantalla con la GUI
grande, y la única salida era apagar todo. Ahora cada tarjeta tiene su ✕ y la
repisa tiene su opción (chat y pausa, solo pausa, apagada).

---

## 10. El chat dibujado por WaveChat

**Lo que ves:** caras, la hora en la esquina, espacio entre personas, fondo
compacto, mensajes que entran deslizando.

**Cómo lo hace:** WaveChat dibuja el chat él mismo, con su propio historial,
en vez de dejar que lo dibuje Minecraft. Por eso puede saber qué filas son del
mismo mensaje (y meter el espacio solo cuando cambia la persona), poner la
cara una vez por mensaje, o hacer que el fondo abrace el texto.

**La trampa (1): el crash de los hilos.** Otros mods (traductores, Essential)
agregan líneas al chat **desde su propio hilo**, justo mientras se dibuja. Eso
tiraba el juego. Ahora el chat se dibuja **desde una copia**, y si la copia
choca, se salta un cuadro en vez de caerse.

**La trampa (2): el `>` que desaparecía.** `<lucasdr88> hola` se veía
`<lucasdr88hola`. Las citas de Discord se pintaban quitando su marca `> `, y
como el nombre en una línea de chat lleva su propio color, el texto justo
después empieza exactamente con eso. No hay forma de distinguir una cita de un
nombre solo por el texto, y en once días de canal real nadie había usado una
cita: se dejaron de pintar.

**La trampa (3): Chat Heads y Tweakeroo.** Como WaveChat dibuja el chat, Chat
Heads no puede; por eso WaveChat dibuja las caras él mismo y respeta la de
Chat Heads si está. Tweakeroo pone `[13:43:06]` delante de cada línea; con
"Hora en la esquina" prendida, ese prefijo se esconde en el chat (el log lo
conserva) para no ver la hora dos veces.

**La trampa (4): links.** Vanilla solo vuelve clickeable lo que el server
marca como link, así que lo que llegaba de Discord era texto muerto. WaveChat
detecta los links, **pero** como el que los vuelve clickeables es él, cada uno
pide confirmación mostrando la URL completa, y nunca vuelve clickeable un link
con `usuario@` o con un dominio de letras raras (el truco de los dominios que
se parecen a otro).

**Lo de Discord:** negritas, cursivas, tachado, código y spoilers llegan
pintados. Los `||spoilers||` llegan revueltos y se revelan con un clic (antes
cruzaban el puente a la vista, que es justo lo contrario de un spoiler). Y
desde Discord nadie puede escribir a colores: los códigos de formato se borran
antes de llegar al juego.

---

## 11. Respuestas, reacciones y ediciones

**Lo que ves:** Shift + clic derecho responde; la respuesta sale al instante.

**Cómo lo hace:** una respuesta viaja como texto normal con una cita, para que
la lean hasta los que no tienen el mod. Tu respuesta **se dibuja de una vez**,
con tu color de equipo y tus emotes, y cuando vuelve la línea de verdad (del
server y de Discord, unos dos segundos después) toma su lugar. Si falla, se
quita y tu texto vuelve a la caja.

**La trampa (1): citas inventadas.** Como la cita es texto, cualquiera podía
escribirla a mano y hacer parecer que alguien dijo algo que nunca dijo. El
único que sabe qué se dijo de verdad es el server, así que el jar del server
puede revisarlo: una cita que no encuentra **conserva sus palabras pero pierde
la flechita**, así se lee como algo que alguien dice, no como cita. Nunca se
borra nada, y a quien cita algo que ya salió de la memoria no se le trata de
mentiroso.

**La trampa (2):** al editar una respuesta, el puente rearmaba la línea y el
nombre perdía su color de equipo. Ahora el prefijo se conserva con su estilo.

**La trampa (3):** una respuesta a un susurro tenía que seguir siendo susurro.
Responder en público algo que te dijeron en privado es el peor error posible
de un chat.

---

## 12. Cambiar de server con /server

**Lo que ves (5.1):** pasas de un server a otro de la red y el chat sigue ahí.

**Cómo lo hace:** Velocity, al cambiarte de server, hace que el juego pase por
"limpiar el nivel", y de ahí Minecraft llama a "borrar mensajes". WaveChat
marca el principio y el fin de esa limpieza y cancela el borrado del chat
**solo mientras dura**.

**La trampa:** se probó con el comando de depuración de vanilla, que recorre
exactamente el mismo camino que Velocity. La 5.0.5 dejaba el chat vacío; el
culpable resultó ser el historial propio de WaveChat, que se vaciaba aparte,
aunque vanilla ya guardaba el suyo.

---

## 13. Mensajes privados

**Lo que ves:** mensajes que esperan a quien está desconectado y te siguen
entre servers; amigos con su estado y su server.

**Cómo lo hace:** cada mensaje va dirigido al **UUID** de la cuenta, no al
nombre (los nombres cambian). El hub los guarda; cuando la otra persona entra,
su mod pregunta "¿hay algo para mí?".

**Las trampas (las dos parecen tontas):**

- Todas las caras salían con el mismo skin por defecto. El skin se pedía con
  un perfil sin la propiedad de texturas, y Mojang contesta eso **con el skin
  por defecto en vez de un error**. Todas las caras, el mismo gris café.
- Las caras de los mensajes privados nunca salían. Esa parte guardaba los
  UUID sin guiones y la de las caras los pedía con guiones: tiraba un error,
  el error se tragaba, y cada cara caía a un cuadro gris sin que nadie se
  enterara.

---

## 14. Música

**Lo que ves:** buscas una canción, le das play, suena.

**Cómo lo hace:**

1. La búsqueda le pregunta a YouTube Music (no a YouTube normal), así
   "smells like teen spirit" da Nirvana y no un cover. Los álbumes vienen de
   MusicBrainz, así "in rainbows" dice Radiohead, 2007, con sus diez canciones
   en orden.
2. La canción la baja **tu computadora**, con yt-dlp. No el server: YouTube
   rechaza las direcciones de datacenter, y desde una conexión de casa la
   misma petición simplemente funciona, sin cuenta.
3. El audio suena en un reproductor propio de WaveChat, **fuera** del mezclador
   de Minecraft, por eso el volumen sigue al deslizador General del juego (si
   no, silenciar el juego dejaría la música sonando).
4. Los links de Spotify dan el título, el artista y el orden; el audio sale de
   donde de verdad se puede sacar. Lo mismo que hacen los bots de música de
   Discord.

**Las trampas (una lista larga, porque la música es difícil):**

- **El primer segundo se perdía.** Abrir la tarjeta de sonido tarda un
  segundo, y el reproductor perseguía un reloj, así que la aguja caía donde
  la tarjeta terminaba de abrir. Perseguir el reloj solo tiene sentido al
  unirse a algo que ya suena.
- **El hueco entre canciones.** Una canción esperaba a que la tarjeta de
  sonido se vaciara para decir "terminé", y la siguiente arrancaba desde el
  silencio. Los álbumes están hechos con canciones que se pegan. Ahora la
  tarjeta queda abierta entre canciones: la siguiente empieza a escribirse 11
  ms después de que termina la anterior.
- **El álbum que se tocaba solo en desorden.** La marca de "buscando la
  siguiente" se bajaba en el mismo instante en que se subía, y buscar no es
  instantáneo: una vigésima de segundo después, la misma canción terminada
  pedía otra, y otra. Un disco de catorce canciones vaciaba su cola en menos
  de un segundo, catorce descargas corrían a la vez, y sonaba la que ganara.
  Por eso los discos salían revueltos. Más tarde volvió de otra forma (una
  marca la puede bajar cualquiera), y la solución final fue atarlo a la
  canción misma, que no se puede pisar.
- **El 404 que duraba horas.** Preguntar "¿el server tiene esta canción?"
  dejaba un "no" guardado en el caché de la red por cuatro horas. Diez
  segundos después, con la canción completa en el server, la respuesta seguía
  siendo "no". Los errores ya no se guardan en caché.
- **La página de error guardada como canción.** La descarga no revisaba que
  llegara audio, así que una página 404 se guardaba como la canción y esa
  canción ya nunca sonaba. Ahora se revisa antes de escribir nada.
- **La calidad.** La conversión estaba por debajo de lo que entrega YouTube
  (119 kbps de una fuente de 134): comprimir algo ya comprimido. Ahora es 171
  kbps, el límite es la fuente y no nosotros.

---

## 15. Jams: escuchar juntos

**Lo que ves:** te unes a lo que alguien escucha y oyes lo mismo desde el
mismo segundo. Pausa, saltos y aguja son de todos.

**Cómo lo hace:** la sala no transmite audio. Solo guarda **qué canción** y
**el instante en que empezó**. Cada cliente calcula dónde debería ir ("empezó
a las 19:02:10, son las 19:05:40, voy en el segundo 210") y busca ese punto
en su propia copia. Mover la aguja es local y cuesta entre 78 y 355 ms; el
movimiento de uno mueve a todos porque todos recalculan desde el mismo
instante.

**Las trampas:**

- **La sala arrastrada hacia atrás.** Seguir una canción significa bajarla, y
  durante esos segundos ese cliente sigue sonando la anterior aunque ya cuenta
  como "al día". Su siguiente latido se leía como "elijo la canción vieja", y la
  sala retrocedía. Ahora cada cliente dice **hacia dónde va**, así nadie
  deshace un cambio que está en medio de aceptar.
- **Cada uno avanzando su cola.** Cuando una canción terminaba, todos
  avanzaban su propia cola, que no es la misma lista: la jam se partía en
  tantas canciones como personas había. Ahora solo uno mueve la sala.
- **La canción que se repetía para siempre.** La sala seguía anunciando una
  canción ya terminada; un cliente se volvía a unir en un punto después de la
  última nota, terminaba al instante, y se volvía a unir. El disco parpadeaba
  en la esquina una vez por segundo, para siempre.
- **La pausa de uno.** Al principio pausar era solo tuyo. Pero en una jam
  todos oyen lo mismo, así que parar tiene que parar la música, no tu copia.
- **Salas que desaparecían.** Una sala que quedaba vacía un momento se
  borraba, y quien todavía la nombraba recibía otra o ninguna. Ahora una sala
  que alguien todavía nombra vuelve con la misma llave.
- **YouTube no le sirve a tu compu.** YouTube decide conexión por conexión. El
  rechazado podía oír lo que otros agregaban pero nunca agregar nada. Ahora el
  pedido queda en el server, el siguiente jugador que sí puede lo toma de
  pasada, y la canción aparece unos segundos después. Antes, yt-dlp se
  actualiza solo una vez (casi siempre el problema es una copia vieja). En la
  5.1 el "403 Forbidden" también cuenta como rechazo: antes cortaba la canción.

¿Y el que ayuda? Solo ayudan quienes dijeron que sí: la pantalla de música lo
pregunta una vez, y hasta entonces el hub ni se entera de que esa compu podría.
Solo corre yt-dlp con una dirección
`youtube.com/watch?v=<id>`, con un id de letras y números revisado en el
server y en el cliente. El texto libre del pedido nunca se usa. Lo peor que
alguien puede hacer es subir otro audio con ese id (una broma, no un virus).

---

## 16. Actualizaciones

**Lo que ves:** "hay una versión nueva", un clic, y la próxima vez que abres
el juego ya está.

**Cómo lo hace:** el sitio de WaveChat (nunca el server donde juegas: una
actualización es un programa, y un server no debería elegir qué corre en tu
computadora) publica un manifiesto con la versión, el link y la
huella SHA-256 del jar de **cada versión de Minecraft**. El mod baja el jar,
revisa la huella, lo escribe como `.part`, lo renombra cuando está completo,
y solo entonces borra el viejo. Si la huella no coincide, no instala nada.

**La trampa (1): "No hay actualizaciones" mintiendo.** kades estaba en la 3.5
con la 3.8 publicada, y `/wc update` le decía que estaba al día. El comando
solo instalaba lo que había encontrado la revisión al entrar, y si esa
revisión fallaba (y solo corría una vez por sesión), el comando decía "al
día" en vez de admitir que nunca miró. Ahora pregunta cada vez y dice cuál de
tres cosas pasó, con la razón real si falló.

**La trampa (2): la pila de jars.** Hasta la 5.0.5, actualizar renombraba el
jar viejo a `.disabled`: un archivo más por actualización (PyraLeft contó
cuatro WaveChats en su carpeta). Ahora se borra; en Windows, como el juego lo
tiene bloqueado, se anota su nombre y se borra en el siguiente inicio. Y al
arrancar, se barren los `.disabled` viejos, pero solo
los que de verdad son WaveChat (abre cada uno y mira su id) y de tu versión o
más viejos: nada más de `mods/` se abre nunca.

---

## 17. Los errores con código

**Lo que ves:** "You should not be seeing this. Tell virus what you were
doing, and this: JOIN-BA9F".

**Cómo lo hace:** solo los errores que son **bugs** llevan código. El mismo
código queda en el log al lado del detalle completo, así una captura de
pantalla y un log calzan sin que nadie tenga que reproducir nada. Clic copia
el código; `/wc oops` lo vuelve a mostrar.

**La trampa:** si las situaciones normales ("nadie agregó esa canción",
"YouTube no quiso") también pidieran reportarse, la gente aprendería a
ignorar los reportes. Por eso esas siguen diciendo lo que dicen, sin código.

---

## 18. Los sonidos de aviso

**Lo que ves:** un sonido cuando te mencionan, te responden o te llega un
mensaje privado, aunque tengas el juego en silencio.

**Cómo lo hace:** eliges cualquier sonido cargado (vanilla, mods, resource
packs), con su volumen y su tono en semitonos. La opción "siempre audible" lo
toca aunque el volumen General de Minecraft esté en cero, sin volver a prender
los demás sonidos del juego.

**El detalle tonto que sí está:** el 1 de abril, los avisos suenan como un
creeper a punto de explotar.

---

## 19. El mismo jar en el server

**Lo que ves:** nada. Los jugadores encuentran el hub solos.

**Cómo lo hace:** en el server, el jar no dibuja nada. Le dice a cada jugador
con WaveChat dónde está el hub, firma las notitas de identidad, y si lo
prendes, convierte `:shortcode:` en el emote para todos y revisa las citas.

**La trampa:** que sea **el mismo jar** es a propósito: un archivo para bajar,
no dos. Y un server que lo instala y no cambia nada se comporta exactamente
como uno sin él. La conversión de emotes para todos viene apagada porque lo
que viaja es un carácter, y ese carácter solo se vuelve dibujo si al jugador
le llegó la fuente: prenderla sin resource pack cambiaría un `:monke:` legible
por un cuadrito vacío.
