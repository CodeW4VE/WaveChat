package xyz.w4ve.wavemotes.server;

import java.nio.file.Path;

/** Standalone JDK21 maintenance entry point. No Minecraft boot or hub token. */
public final class NativeDispatchDoctor {
    public static int run(String[] args) {
        if (args.length < 2 || !(args[0].equals("inspect") || args[0].equals("compact"))
                || (args[0].equals("inspect") && args.length != 2)
                || (args[0].equals("compact") && (args.length != 3 || !args[2].equals("--accept-offline-rewrite")))) {
            System.out.println("{\"ok\":false,\"problem\":\"use inspect PATH or compact PATH --accept-offline-rewrite; stop the companion first\"}");
            return 2;
        }
        try {
            var report = NativeDispatchJournal.maintain(Path.of(args[1]), args[0].equals("compact"));
            System.out.println("{\"ok\":true,\"bytes\":" + report.bytes() + ",\"reservations\":" + report.reservations()
                + ",\"compact_bytes\":" + report.compactBytes() + ",\"compacted\":" + report.compacted()
                + ",\"max_bytes\":33554432,\"backup\":\"" + report.backup() + "\"}");
            return 0;
        } catch (Exception unavailable) {
            String reason = unavailable instanceof java.nio.channels.OverlappingFileLockException ? "locked" : "unavailable";
            String detail = unavailable.getMessage();
            if ("dispatch journal already open".equals(detail)) reason = "locked";
            else if ("dispatch journal quota exceeded".equals(detail)) reason = "quota";
            else if ("existing regular dispatch journal required".equals(detail)) reason = "missing_or_not_regular";
            else if (detail != null && (detail.startsWith("invalid dispatch") || detail.startsWith("incomplete dispatch")
                    || detail.startsWith("non-monotonic dispatch") || detail.startsWith("short dispatch"))) reason = "corrupt";
            System.out.println("{\"ok\":false,\"reason\":\"" + reason
                + "\",\"problem\":\"preserve the journal; stop the companion for maintenance; corrupt evidence requires review, never an automatic reset\"}");
            return 1;
        }
    }
    public static void main(String[] args) { System.exit(run(args)); }
}
