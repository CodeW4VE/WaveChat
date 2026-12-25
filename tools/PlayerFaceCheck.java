import xyz.w4ve.wavemotes.client.dm.PlayerFaces;

import java.util.UUID;

/**
 * The UUID of a face, in the two shapes it really travels in.
 *
 * <p>The DM code keeps UUIDs without dashes and the face asked for them with
 * dashes, so every face fell back to the grey square without a word in the log.
 * This is the check that would have caught it.
 */
public class PlayerFaceCheck {
	static int fails = 0;

	static void check(String what, Object got, Object expected) {
		boolean ok = String.valueOf(got).equals(String.valueOf(expected));
		if (!ok) fails++;
		System.out.println((ok ? "  OK    " : "  FALLA ") + what + ": " + got
				+ (ok ? "" : " (esperaba " + expected + ")"));
	}

	public static void main(String[] args) throws Exception {
		// TVTvirus, which is the UUID this project uses as its example.
		UUID mine = UUID.fromString("466a0fbd-7b87-431c-ab58-c1887f577deb");

		check("con guiones", PlayerFaces.parse("466a0fbd-7b87-431c-ab58-c1887f577deb"), mine);
		var remember=PlayerFaces.class.getDeclaredMethod("cacheSkin",UUID.class,net.minecraft.resources.ResourceLocation.class);
		remember.setAccessible(true);
		var field=PlayerFaces.class.getDeclaredField("CACHE");field.setAccessible(true);
		var cache=(java.util.Map<?,?>)field.get(null);
		remember.invoke(null,mine,net.minecraft.resources.ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png"));
		check("skin provisional no queda cacheada",cache.containsKey(mine),false);
		var loaded=net.minecraft.resources.ResourceLocation.withDefaultNamespace("skins/fixture-real-skin");
		remember.invoke(null,mine,loaded);
		check("skin cargada reemplaza provisional",cache.get(mine),loaded);
		check("SIN guiones, que es como los guarda el DM",
				PlayerFaces.parse("466a0fbd7b87431cab58c1887f577deb"), mine);
		check("en mayusculas", PlayerFaces.parse("466A0FBD7B87431CAB58C1887F577DEB"), mine);
		check("con espacios de sobra", PlayerFaces.parse("  466a0fbd7b87431cab58c1887f577deb "), mine);

		check("null no revienta", PlayerFaces.parse(null), null);
		check("vacio", PlayerFaces.parse(""), null);
		check("un nombre no es un uuid", PlayerFaces.parse("TVTvirus"), null);
		check("le falta un digito", PlayerFaces.parse("466a0fbd7b87431cab58c1887f577de"), null);
		check("le sobra", PlayerFaces.parse("466a0fbd7b87431cab58c1887f577debf"), null);
		check("hexadecimal no es", PlayerFaces.parse("zzza0fbd7b87431cab58c1887f577deb"), null);

		// A UUID whose halves have the high bit set: with signed parsing this one
		// throws, which is the classic way of getting this wrong.
		UUID high = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
		check("el bit alto no lo tumba", PlayerFaces.parse("ffffffffffffffffffffffffffffffff"), high);

		System.out.println(fails == 0 ? "TODO OK" : fails + " FALLAN");
		if (fails > 0) System.exit(1);
	}
}
