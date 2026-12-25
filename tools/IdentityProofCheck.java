import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import xyz.w4ve.wavemotes.server.IdentityBinding;
import xyz.w4ve.wavemotes.server.IdentityProof;

/** Cross-language fixture driver: credentials go into private files, never stdout. */
public final class IdentityProofCheck {
    public static void main(String[] args) throws Exception {
        IdentityBinding binding = IdentityBinding.load(Path.of(args[0]));
        if (binding == null) throw new AssertionError("pairing was not loaded");
        String proof = binding.proof(UUID.fromString(args[2]), "Alice", Long.parseLong(args[3]));
        if (!proof.startsWith("w4ve1.") || proof.length() > 2048) throw new AssertionError("wrong protocol");
        if (binding.announcement().contains("secret")) throw new AssertionError("discovery leaked a secret field");
        Files.writeString(Path.of(args[1]), proof);
        for (String bad : new String[] {"", "Not A Name", "Quoted\"", "é"}) {
            try {
                IdentityProof.mint(new byte[32], "alpha", "smp", UUID.randomUUID(), bad, 1000);
                throw new AssertionError("invalid account accepted");
            } catch (IllegalArgumentException expected) {}
        }
        System.out.println("Java proof and input validation passed");
    }
}
