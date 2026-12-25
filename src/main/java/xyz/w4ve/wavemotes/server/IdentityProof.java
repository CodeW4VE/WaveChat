package xyz.w4ve.wavemotes.server;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** W4VE's one-use connected-player proof; independent from legacy wc1 uploads. */
public final class IdentityProof {
    private IdentityProof() {}
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    public static final int LIFETIME_SECONDS = 120;

    public static String mintInstance(byte[] secret, String community, String instance, long now) {
        if (secret == null || secret.length < 32 || secret.length > 1024
                || community == null || !community.matches("[A-Za-z0-9_.:-]{1,128}")
                || instance == null || !instance.matches("[A-Za-z0-9_.:-]{1,128}")
                || now < 0 || now > Long.MAX_VALUE - LIFETIME_SECONDS)
            throw new IllegalArgumentException("invalid instance proof inputs");
        byte[] nonce = new byte[16]; RANDOM.nextBytes(nonce);
        String payload = "{\"community\":\"" + community + "\",\"instance\":\"" + instance
                + "\",\"audience\":\"wavechat\",\"issued\":" + now
                + ",\"expires\":" + (now + LIFETIME_SECONDS)
                + ",\"nonce\":\"" + HexFormat.of().formatHex(nonce) + "\"}";
        String body = "w4ve-instance1." + B64.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        try {
            Mac mac = Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return body + "." + B64.encodeToString(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException impossible) {
            throw new IllegalStateException("HmacSHA256 unavailable", impossible);
        }
    }

    public static String mint(byte[] secret, String community, String instance,
                              UUID player, String name, long now) {
        return mint(secret, community, instance, player, name, "", now);
    }

    public static String mint(byte[] secret, String community, String instance,
                              UUID player, String name, String connection, long now) {
        if (secret == null || secret.length < 32 || secret.length > 1024
                || community == null || !community.matches("[A-Za-z0-9_.:-]{1,128}")
                || instance == null || !instance.matches("[A-Za-z0-9_.:-]{1,128}")
                || player == null || name == null || !name.matches("[A-Za-z0-9_]{1,16}")
                || connection == null || (!connection.isEmpty() && !connection.matches("[0-9a-f]{32}"))
                || now < 0 || now > Long.MAX_VALUE - LIFETIME_SECONDS) {
            throw new IllegalArgumentException("invalid connected-player proof inputs");
        }
        byte[] nonce = new byte[16];
        RANDOM.nextBytes(nonce);
        String payload = "{\"community\":\"" + community + "\",\"instance\":\"" + instance
                + "\",\"audience\":\"wavechat\",\"uuid\":\"" + player.toString().replace("-", "")
                + "\",\"name\":\"" + name + "\",\"connection\":\"" + connection + "\",\"issued\":" + now
                + ",\"expires\":" + (now + LIFETIME_SECONDS)
                + ",\"nonce\":\"" + HexFormat.of().formatHex(nonce) + "\"}";
        String body = "w4ve1." + B64.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return body + "." + B64.encodeToString(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException impossible) {
            throw new IllegalStateException("HmacSHA256 unavailable", impossible);
        }
    }
}
