import com.mojang.authlib.exceptions.AuthenticationUnavailableException;
import com.mojang.authlib.exceptions.InvalidCredentialsException;
import com.mojang.authlib.exceptions.MinecraftClientHttpException;
import java.util.concurrent.atomic.AtomicInteger;
import xyz.w4ve.wavemotes.client.upload.Proof;

/**
 * Proof.joinWithRetry: Mojang failing (5xx, no answer) is retried once and then
 * reported in words; a refused account is never retried. Uses authlib's real
 * exceptions, the same "Status: 503" PyraLeft saw on 21-dic.
 */
public final class ProofRetryCheck {
    private static int passed;

    public static void main(String[] args) throws Exception {
        // 1. Works first time: one call, no wait.
        AtomicInteger calls = new AtomicInteger();
        long start = System.nanoTime();
        Proof.joinWithRetry(calls::incrementAndGet, 5000);
        check(calls.get() == 1, "a working join is called once");
        check(System.nanoTime() - start < 1_000_000_000L, "a working join does not wait");

        // 2. Mojang 503 once, then fine: two calls, success.
        calls.set(0);
        Proof.joinWithRetry(() -> {
            if (calls.incrementAndGet() == 1) throw unavailable();
        }, 10);
        check(calls.get() == 2, "one 503 is retried and then succeeds");

        // 3. Mojang 503 twice: MojangDown with words, not "Status: 503".
        calls.set(0);
        try {
            Proof.joinWithRetry(() -> {
                calls.incrementAndGet();
                throw unavailable();
            }, 10);
            check(false, "two 503s must throw");
        } catch (Proof.MojangDown down) {
            check(calls.get() == 2, "two 503s: exactly two calls, no third");
            String text = down.getMessage();
            check(text != null && text.contains("Mojang") && !text.contains("Status"),
                    "the message names Mojang and hides the status: " + text);
            check(down.getCause() instanceof AuthenticationUnavailableException,
                    "the original error stays as the cause, for the log");
        }

        // 4. Account refused (401, offline, stale token): never retried.
        calls.set(0);
        try {
            Proof.joinWithRetry(() -> {
                calls.incrementAndGet();
                throw new InvalidCredentialsException("Invalid session");
            }, 10);
            check(false, "a refused account must throw");
        } catch (InvalidCredentialsException refused) {
            check(calls.get() == 1, "a refused account is asked only once");
        }

        // 5. Anything else (our own bug, a runtime error) passes through untouched.
        calls.set(0);
        try {
            Proof.joinWithRetry(() -> {
                calls.incrementAndGet();
                throw new IllegalStateException("boom");
            }, 10);
            check(false, "other errors must throw");
        } catch (IllegalStateException other) {
            check(calls.get() == 1 && "boom".equals(other.getMessage()), "other errors are not retried nor reworded");
        }

        System.out.println("ProofRetryCheck: " + passed + " checks OK");
    }

    /** What authlib's joinServer throws when Mojang answers 503. */
    private static AuthenticationUnavailableException unavailable() {
        var http = new MinecraftClientHttpException(503);
        check("Status: 503".equals(http.getMessage()), "authlib words a 503 as \"Status: 503\"");
        return (AuthenticationUnavailableException) http.toAuthenticationException();
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("FAIL: " + what);
        passed++;
    }
}
