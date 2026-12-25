package xyz.w4ve.wavemotes.server;

/** Optional W4VE context API. Absence allows standalone behavior; a broken
 * platform API fails closed instead of minting a second, conflicting context.
 */
public final class PlatformConnections {
    private PlatformConnections() {}
    public static String joined(Object player) { return call("joined", player); }
    public static String current(Object player) { return call("current", player); }
    public static String respawn(Object previous, Object replacement) {
        try {
            Class<?> api = Class.forName("xyz.w4ve.bridge.ConnectionContexts");
            Object result = api.getMethod("respawn", Object.class, Object.class).invoke(null, previous, replacement);
            return result instanceof String value && value.matches("[0-9a-f]{32}") ? value : "";
        } catch (ClassNotFoundException absent) { return null; }
        catch (ReflectiveOperationException | LinkageError broken) { return ""; }
    }
    private static String call(String method, Object player) {
        try {
            Class<?> api = Class.forName("xyz.w4ve.bridge.ConnectionContexts");
            Object result = api.getMethod(method, Object.class).invoke(null, player);
            return result instanceof String value && value.matches("[0-9a-f]{32}") ? value : "";
        } catch (ClassNotFoundException absent) { return null; }
        catch (ReflectiveOperationException | LinkageError broken) { return ""; }
    }
}
