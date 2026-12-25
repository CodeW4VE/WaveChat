package xyz.w4ve.wavemotes.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Shared HTTPS transport: bounded bodies, whole-response deadline and no redirects. */
public final class NativeHttp {
    private NativeHttp() {}
    public static final class Refused extends IOException {
        public final int status;
        Refused(int status) { super("native request refused (" + status + ")"); this.status = status; }
    }
    private static final HttpClient HTTP = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();
    public static JsonObject request(URI url, String token, JsonObject body) throws Exception {
        if (!"https".equals(url.getScheme()) || url.getHost() == null || url.getUserInfo() != null || url.getFragment() != null)
            throw new IOException("native transport requires HTTPS");
        var builder = HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(5)).header("Accept", "application/json");
        if (!token.isEmpty()) builder.header("Authorization", "Bearer " + token);
        if (body != null) {
            byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
            if (bytes.length > 16384) throw new IOException("native request too large");
            builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofByteArray(bytes));
        } else builder.GET();
        AtomicReference<LimitedBody> subscriber = new AtomicReference<>();
        var pending = HTTP.sendAsync(builder.build(), info -> {
            var limited = new LimitedBody(); subscriber.set(limited); return limited;
        });
        try {
            var response = pending.get(5, TimeUnit.SECONDS);
            if (response.statusCode() != 200) throw new Refused(response.statusCode());
            return JsonParser.parseString(new String(response.body(), StandardCharsets.UTF_8)).getAsJsonObject();
        } finally {
            pending.cancel(true);
            var limited = subscriber.get();
            if (limited != null && limited.subscription != null) limited.subscription.cancel();
        }
    }
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> body = new CompletableFuture<>();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private volatile Flow.Subscription subscription;
        @Override public CompletionStage<byte[]> getBody() { return body; }
        @Override public void onSubscribe(Flow.Subscription incoming) { subscription = incoming; incoming.request(1); }
        @Override public void onNext(List<ByteBuffer> chunks) {
            for (ByteBuffer chunk : chunks) {
                if (chunk.remaining() > 4 * 1024 * 1024 - bytes.size()) {
                    subscription.cancel(); body.completeExceptionally(new IOException("native response too large")); return;
                }
                byte[] data = new byte[chunk.remaining()]; chunk.get(data); bytes.writeBytes(data);
            }
            subscription.request(1);
        }
        @Override public void onError(Throwable error) { body.completeExceptionally(error); }
        @Override public void onComplete() { body.complete(bytes.toByteArray()); }
    }
}
