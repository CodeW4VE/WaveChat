import xyz.w4ve.wavemotes.client.WaveChatScope;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Per-server scope, without Minecraft. It matters more than average: if this
 * gets it wrong, the mod turns off exactly where people use it.
 */
public final class ScopeCheck {
	private static int failures;

	public static void main(String[] args) {
		Set<String> defaults = WaveChatScope.defaultServers();

		// The five servers plus the root domain, verified by DNS on 2026-08-13.
		expect(defaults.size() == 6, "hay 6 servidores por defecto, hay " + defaults.size());
		for (String host : new String[] {"mine.w4ve.xyz", "smp.mine.w4ve.xyz", "cmp.mine.w4ve.xyz",
				"cmp2.mine.w4ve.xyz", "mirror.mine.w4ve.xyz", "plugins.mine.w4ve.xyz"}) {
			expect(WaveChatScope.matches(defaults, host), host + " tiene que estar encendido");
		}

		// With port and in capitals: that is how it arrives from the server list.
		expect(WaveChatScope.matches(defaults, WaveChatScope.normalize("SMP.MINE.W4VE.XYZ:25565")),
				"host con puerto y mayusculas");

		// What must NOT slip through. api.w4ve.xyz is the trap: a bare .w4ve.xyz suffix
		// would catch it, and it is not a game server.
		for (String host : new String[] {"api.w4ve.xyz", "w4ve.xyz", "mine.w4ve.xyz.evil.com",
				"notmine.w4ve.xyz", "hypixel.net", ""}) {
			expect(!WaveChatScope.matches(defaults, host), host + " NO puede activarlo");
		}

		// A hand-added server counts for its subdomains: whoever writes
		// "mydomain.com" expects "mc.mydomain.com" to count too.
		Set<String> custom = new LinkedHashSet<>(defaults);
		custom.add("midominio.com");
		expect(WaveChatScope.matches(custom, "midominio.com"), "el propio dominio");
		expect(WaveChatScope.matches(custom, "mc.midominio.com"), "subdominio del agregado");
		expect(!WaveChatScope.matches(custom, "otromidominio.com"), "no vale por parecerse");

		// Nulls and rubbish cannot blow up the whole chat.
		expect(!WaveChatScope.matches(null, "smp.mine.w4ve.xyz"), "lista nula");
		expect(!WaveChatScope.matches(defaults, null), "host nulo");

		expect("smp.mine.w4ve.xyz".equals(WaveChatScope.normalize("  SMP.Mine.W4ve.XYZ:25565  ")),
				"normalize recorta, baja y quita puerto");

		if (failures > 0) {
			System.out.println(failures + " fallos");
			System.exit(1);
		}
		System.out.println("ScopeCheck OK");
	}

	private static void expect(boolean condition, String what) {
		if (!condition) {
			failures++;
			System.out.println("FALLA: " + what);
		}
	}
}
