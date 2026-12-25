package xyz.w4ve.wavemotes.server;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** Durable reservations, not proof of display. Reserve before dispatch: a crash
 * in between can omit a line, but must not replay it to a reconnecting player.
 * Contains hashes/revisions only. Corruption or quota exhaustion stops dispatch;
 * never silently erase the evidence to recover. One writer per journal. */
public final class NativeDispatchJournal implements AutoCloseable {
    private static final long MAX_BYTES = 32L * 1024 * 1024;
    private record Entry(int revision, String fingerprint) {}
    private final Map<String,Entry> latest = new HashMap<>();
    private final FileChannel file;
    private final FileLock lock;
    private final Guard guard;
    private final String scope;
    private boolean failed, closed;

    public NativeDispatchJournal(Path path, String hub, String community, String instance) throws IOException {
        scope = digest(hub + "\n" + community + "\n" + instance);
        Files.createDirectories(path.toAbsolutePath().getParent());
        Guard held = Guard.acquire(path);
        FileChannel opened = null;
        FileLock acquired = null;
        try {
            boolean existed = Files.exists(path, LinkOption.NOFOLLOW_LINKS);
            if (Files.isSymbolicLink(path)) throw new IOException("dispatch journal is a symbolic link");
            opened = FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.READ,
                                      StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
            acquired = opened.tryLock();
            if (acquired == null) throw new IOException("dispatch journal already open");
            latest.putAll(read(opened));
            opened.position(opened.size());
            if (!existed) {
                opened.force(true);
                // POSIX needs the directory entry flushed too. Java Windows
                // does not expose a portable directory flush: process-restart
                // durability there must not be sold as a power-loss guarantee.
                syncDirectory(path);
            }
        } catch (IOException | RuntimeException error) {
            if (acquired != null) acquired.release();
            if (opened != null) opened.close();
            held.close();
            throw error;
        }
        file = opened;
        lock = acquired;
        guard = held;
    }

    /** A stable sidecar lock also protects the inode-replacing offline tool.
     * Keep it permanently: unlinking a lock would split concurrent writers. */
    private record Guard(FileChannel channel, FileLock lock) implements AutoCloseable {
        static Guard acquire(Path path) throws IOException {
            Path sidecar = path.resolveSibling(path.getFileName() + ".lock");
            var channel = FileChannel.open(sidecar, StandardOpenOption.CREATE,
                StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
            try {
                var lock = channel.tryLock();
                if (lock == null) throw new IOException("dispatch journal already open");
                return new Guard(channel, lock);
            } catch (IOException | RuntimeException error) { channel.close(); throw error; }
        }
        public void close() throws IOException { try { lock.release(); } finally { channel.close(); } }
    }

    private static Map<String,Entry> read(FileChannel file) throws IOException {
        long size = file.size();
        if (size > MAX_BYTES) throw new IOException("dispatch journal quota exceeded");
        var data = ByteBuffer.allocate((int)size);
        file.position(0);
        while (data.hasRemaining()) if (file.read(data) < 0) throw new IOException("short dispatch journal");
        String text = new String(data.array(), StandardCharsets.US_ASCII);
        if (!text.isEmpty() && !text.endsWith("\n")) throw new IOException("incomplete dispatch reservation");
        var latest = new HashMap<String,Entry>();
        for (String line : text.split("\n")) {
            if (line.isEmpty()) continue;
            String[] fields = line.split(" ", -1);
            if (fields.length != 3 || !fields[0].matches("[0-9a-f]{64}")
                    || !fields[1].matches("[1-9][0-9]{0,9}") || !fields[2].matches("[0-9a-f]{64}"))
                throw new IOException("invalid dispatch reservation");
            int revision;
            try { revision = Integer.parseInt(fields[1]); }
            catch (NumberFormatException invalid) { throw new IOException("invalid dispatch revision"); }
            Entry previous = latest.put(fields[0], new Entry(revision, fields[2]));
            if (previous != null && previous.revision() >= revision)
                throw new IOException("non-monotonic dispatch reservation");
        }
        return latest;
    }

    private static void syncDirectory(Path path) throws IOException {
        if (!System.getProperty("os.name").startsWith("Windows")) {
            try (var directory = FileChannel.open(path.toAbsolutePath().getParent(), StandardOpenOption.READ)) {
                directory.force(true);
            }
        }
    }

    public record Diagnosis(long bytes, int reservations, long compactBytes, boolean compacted, String backup) {}

    private static void copyAccess(Path source, Path target) throws IOException {
        var posix = Files.getFileAttributeView(source, java.nio.file.attribute.PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (posix != null) {
            var attributes = posix.readAttributes();
            var destination = Files.getFileAttributeView(target, java.nio.file.attribute.PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            var current = destination.readAttributes();
            if (!current.owner().equals(attributes.owner())) destination.setOwner(attributes.owner());
            if (!current.group().equals(attributes.group())) destination.setGroup(attributes.group());
            destination.setPermissions(attributes.permissions());
        } else {
            var acl = Files.getFileAttributeView(source, java.nio.file.attribute.AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (acl != null) {
                var destination = Files.getFileAttributeView(target, java.nio.file.attribute.AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
                if (!destination.getOwner().equals(acl.getOwner())) destination.setOwner(acl.getOwner());
                destination.setAcl(acl.getAcl());
            }
        }
    }

    /** Offline, lossless compaction only. Invalid or oversized evidence is never
     * repaired by guessing; preserve it for inspection. No bodies or keys leave. */
    public static Diagnosis maintain(Path path, boolean compact) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("existing regular dispatch journal required");
        try (var guard = Guard.acquire(path)) {
            Path candidate = null;
            try {
                Diagnosis report;
                try (var file = FileChannel.open(path, StandardOpenOption.READ, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
                     var lock = file.tryLock()) {
                    if (lock == null) throw new IOException("dispatch journal already open");
                    var latest = read(file);
                    var content = new StringBuilder();
                    for (var item : new TreeMap<>(latest).entrySet())
                        content.append(item.getKey()).append(' ').append(item.getValue().revision()).append(' ')
                               .append(item.getValue().fingerprint()).append('\n');
                    byte[] bytes = content.toString().getBytes(StandardCharsets.US_ASCII);
                    long size = file.size();
                    if (!compact || bytes.length >= size)
                        return new Diagnosis(size, latest.size(), bytes.length, false, "");
                    Path parent = path.toAbsolutePath().getParent();
                    Path backup = parent.resolve("dispatch-backup-" + UUID.randomUUID() + ".log");
                    candidate = Files.createTempFile(parent, ".dispatch-compact-", ".tmp");
                    // Read through our locked handle: Windows correctly rejects a
                    // second handle trying to read an exclusively locked region.
                    try (var saved = FileChannel.open(backup, StandardOpenOption.CREATE_NEW,
                            StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                        file.position(0);
                        var chunk = ByteBuffer.allocate(64 * 1024);
                        while (file.position() < size) {
                            chunk.clear();
                            if (file.read(chunk) < 0) throw new IOException("short dispatch backup");
                            chunk.flip();
                            while (chunk.hasRemaining()) saved.write(chunk);
                        }
                        copyAccess(path, backup);
                        saved.force(true);
                    }
                    syncDirectory(backup);
                    copyAccess(path, candidate);
                    try (var output = FileChannel.open(candidate, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                        var buffer = ByteBuffer.wrap(bytes);
                        while (buffer.hasRemaining()) output.write(buffer);
                        output.force(true);
                    }
                    report = new Diagnosis(size, latest.size(), bytes.length, true, backup.getFileName().toString());
                }
                // Windows cannot replace an open journal. The stable sidecar stays
                // locked across closing the inode, replacement and directory sync.
                Files.move(candidate, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                candidate = null;
                syncDirectory(path);
                return report;
            } finally { if (candidate != null) Files.deleteIfExists(candidate); }
        }
    }

    /** False means this revision or a newer one was reserved previously. */
    public synchronized boolean reserve(UUID recipient, String connection, NativeMessage message) throws IOException {
        if (closed || failed) throw new IOException("dispatch journal unavailable");
        if (recipient == null || connection == null || !connection.matches("[0-9a-f]{32}"))
            throw new IOException("invalid dispatch recipient context");
        // Validate direct record constructors too; the parser is the wire contract.
        NativeMessage.parse(message.toJson());
        String key = digest(scope + "\n" + recipient + "\n" + connection + "\n" + message.community() + "\n" + message.id());
        String fingerprint = digest(message.toJson().toString());
        Entry previous = latest.get(key);
        if (previous != null && previous.revision() >= message.revision()) {
            if (previous.revision() == message.revision() && !previous.fingerprint().equals(fingerprint))
                throw new IOException("conflicting dispatch revision");
            return false;
        }
        byte[] row = (key + " " + message.revision() + " " + fingerprint + "\n").getBytes(StandardCharsets.US_ASCII);
        if (file.size() + row.length > MAX_BYTES) throw new IOException("dispatch journal quota exceeded");
        try {
            var buffer = ByteBuffer.wrap(row);
            while (buffer.hasRemaining()) file.write(buffer);
            file.force(true);
        } catch (IOException error) { failed = true; throw error; }
        latest.put(key, new Entry(message.revision(), fingerprint));
        return true;
    }
    private static String digest(String text) {
        try { return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
    @Override public synchronized void close() throws IOException {
        if (closed) return;
        closed = true;
        try { lock.release(); } finally { try { file.close(); } finally { guard.close(); } }
    }
}
