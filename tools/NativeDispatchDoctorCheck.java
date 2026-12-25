import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import xyz.w4ve.wavemotes.server.*;

/** Real file locks, atomic replacement, CLI child and restart deduplication. */
public final class NativeDispatchDoctorCheck {
    private static final UUID PLAYER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String CONNECTION = "a".repeat(32);
    private static void require(boolean ok, String reason) { if (!ok) throw new AssertionError(reason); }
    private static NativeMessage message(int revision, String body) {
        return new NativeMessage("qa", "m_" + "c".repeat(32), "general", "minecraft:" + "d".repeat(32),
            "Fixture", "source", body, "", 1, 1000, revision, false, Map.of(), new NativeProvenance("native", "", "", "", ""));
    }
    private static int cli(Path file, String action, String... extra) throws Exception {
        var command = new java.util.ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-cp", System.getProperty("java.class.path"), NativeDispatchDoctor.class.getName(), action, file.toString()));
        command.addAll(List.of(extra));
        var process = new ProcessBuilder(command).redirectErrorStream(true).start();
        require(process.waitFor(10, java.util.concurrent.TimeUnit.SECONDS), "CLI timed out");
        String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        require(output.startsWith("{\"ok\":"), "CLI leaked exception instead of diagnostic: " + output);
        require(!output.contains("private fixture"), "CLI leaked body");
        return process.exitValue();
    }
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]); Files.createDirectories(root);
        Path file = root.resolve("dispatch.log");
        try (var journal = new NativeDispatchJournal(file, "https://qa.invalid", "qa", "smp")) {
            for (int revision = 1; revision <= 30; revision++) journal.reserve(PLAYER, CONNECTION, message(revision, "private fixture"));
            require(cli(file, "inspect") == 1, "live journal inspection should report locked");
            require(cli(file, "compact", "--accept-offline-rewrite") == 1, "live journal replaced");
        }
        byte[] original = Files.readAllBytes(file);
        var inspect = NativeDispatchJournal.maintain(file, false);
        require(inspect.reservations() == 1 && inspect.compactBytes() < inspect.bytes() && !inspect.compacted(), "inspection inaccurate");
        require(java.util.Arrays.equals(original, Files.readAllBytes(file)), "inspection changed journal");
        require(cli(file, "compact") == 2, "rewrite acknowledgement not required");
        var report = NativeDispatchJournal.maintain(file, true);
        require(report.compacted(), "superseded rows not compacted");
        require(java.util.Arrays.equals(original, Files.readAllBytes(root.resolve(report.backup()))), "backup not byte exact");
        require(Files.size(file) == report.compactBytes(), "compacted size wrong");
        require(Files.getOwner(file).equals(Files.getOwner(root.resolve(report.backup()))), "owner not preserved");
        if (Files.getFileStore(file).supportsFileAttributeView("posix"))
            require(Files.getPosixFilePermissions(file).equals(Files.getPosixFilePermissions(root.resolve(report.backup()))), "permissions not preserved");
        try (var journal = new NativeDispatchJournal(file, "https://qa.invalid", "qa", "smp")) {
            require(!journal.reserve(PLAYER, CONNECTION, message(1, "older")), "compaction replayed older revision");
            require(!journal.reserve(PLAYER, CONNECTION, message(30, "private fixture")), "compaction replayed latest revision");
            try { journal.reserve(PLAYER, CONNECTION, message(30, "conflicting")); throw new AssertionError("fingerprint discarded"); }
            catch (java.io.IOException expected) {}
            require(journal.reserve(PLAYER, CONNECTION, message(31, "next")), "future revision blocked");
        }
        require(cli(file, "inspect") == 0, "offline CLI inspection failed");
        require(cli(file, "compact", "--accept-offline-rewrite") == 0, "offline CLI compaction failed");
        require(!NativeDispatchJournal.maintain(file, true).compacted(), "repeat compaction should not create another backup");
        try (var handle = java.nio.channels.FileChannel.open(file, java.nio.file.StandardOpenOption.WRITE);
             var legacyLock = handle.lock()) {
            require(cli(file, "compact", "--accept-offline-rewrite") == 1, "legacy inode lock ignored");
        }
        Path quota = root.resolve("quota.log");
        long used = 0;
        try (var writer = Files.newBufferedWriter(quota)) {
            for (int revision = 1; ; revision++) {
                String row = "a".repeat(64) + " " + revision + " " + "b".repeat(64) + "\n";
                if (used + row.length() > 32L * 1024 * 1024) break;
                writer.write(row); used += row.length();
            }
        }
        try (var journal = new NativeDispatchJournal(quota, "https://qa.invalid", "qa", "smp")) {
            try { journal.reserve(PLAYER, CONNECTION, message(1, "new")); throw new AssertionError("full quota accepted"); }
            catch (java.io.IOException expected) { require(expected.getMessage().contains("quota"), "unexpected quota failure"); }
        }
        require(NativeDispatchJournal.maintain(quota, true).compacted(), "full valid journal not compacted");
        try (var journal = new NativeDispatchJournal(quota, "https://qa.invalid", "qa", "smp")) {
            require(journal.reserve(PLAYER, CONNECTION, message(1, "new")), "compaction did not recover capacity");
        }
        Path corrupt = root.resolve("corrupt.log"); Files.writeString(corrupt, "torn");
        require(cli(corrupt, "compact", "--accept-offline-rewrite") == 1, "corruption guessed away");
        require(Files.readString(corrupt).equals("torn"), "corrupt evidence changed");
        Path missing = root.resolve("missing.log");
        require(cli(missing, "inspect") == 1 && !Files.exists(missing), "missing journal created");
        if (!System.getProperty("os.name").startsWith("Windows")) {
            Path link = root.resolve("symlink.log"); Files.createSymbolicLink(link, file);
            require(cli(link, "compact", "--accept-offline-rewrite") == 1, "symlink followed");
            Path sidecar = root.resolve("blocked.log.lock"); Files.createSymbolicLink(sidecar, file);
            Path blocked = root.resolve("blocked.log"); Files.writeString(blocked, "");
            require(cli(blocked, "inspect") == 1, "symlink lock followed");
        }
        System.out.println("PASS offline inspection/CLI, live cross-process lock refusal, backup, atomic compaction, fingerprint/restart dedup, future revisions, retry, corrupt/missing/symlink preservation; no Minecraft/GL claim");
    }
}
