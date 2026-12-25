package xyz.w4ve.wavemotes.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** Only the companion reads the issuer secret, written by W4VE configure. */
public final class IdentityBinding {
    private final String community, instance, hub, channel;
    private final byte[] secret;

    private IdentityBinding(String community, String instance, String hub, byte[] secret, String channel) {
        this.community = community;
        this.instance = instance;
        this.hub = hub;
        this.secret = secret;
        this.channel = channel;
    }

    /** The first shared channel of the pairing, or "" (an older pairing file). */
    public String defaultChannel() { return channel; }

    public static IdentityBinding load(Path configDir) throws IOException {
        Path file = configDir.resolve("w4ve-identity.json");
        if (!Files.exists(file)) return null;
        if (Files.isSymbolicLink(file) || Files.size(file) > 8192) {
            throw new IOException("invalid identity binding file");
        }
        JsonObject json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        String community = json.get("community").getAsString();
        String instance = json.get("instance").getAsString();
        String secret = json.get("secret").getAsString();
        String hub = json.get("public_url").getAsString();
        URI uri = URI.create(hub);
        if (!"1".equals(json.get("schema").toString())
                || !"wavechat-server".equals(json.get("owner").getAsString())
                || !"wavechat".equals(json.get("audience").getAsString())
                || !community.matches("[A-Za-z0-9_.:-]{1,128}")
                || !instance.matches("[A-Za-z0-9_.:-]{1,128}")
                || secret.length() < 32 || secret.length() > 256
                || !"https".equals(uri.getScheme()) || uri.getHost() == null
                || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) {
            throw new IOException("invalid identity binding");
        }
        String channel = "";
        if (json.has("resources") && json.get("resources").isJsonArray()) {
            for (var resource : json.getAsJsonArray("resources")) {
                String id = resource.isJsonObject() && resource.getAsJsonObject().has("id")
                        ? resource.getAsJsonObject().get("id").getAsString() : "";
                if (id.matches("channel:[A-Za-z0-9_.:-]{1,120}")) { channel = id.substring("channel:".length()); break; }
            }
        }
        return new IdentityBinding(community, instance, hub, secret.getBytes(StandardCharsets.UTF_8), channel);
    }

    public String proof(UUID player, String name, long now) {
        return IdentityProof.mint(secret, community, instance, player, name, now);
    }
    public String proof(UUID player, String name, String connection, long now) {
        return IdentityProof.mint(secret, community, instance, player, name, connection, now);
    }
    public String instanceProof(long now) { return IdentityProof.mintInstance(secret, community, instance, now); }
    public String community() { return community; }
    public String instance() { return instance; }
    public String hub() { return hub.replaceAll("/+$", ""); }

    public String announcement() {
        JsonObject out = new JsonObject();
        out.addProperty("protocol", 2);
        out.addProperty("proof", "w4ve1");
        out.addProperty("community", community);
        out.addProperty("instance", instance);
        out.addProperty("hub", hub);
        return out.toString();
    }
}
