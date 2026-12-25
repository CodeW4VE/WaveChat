package qa.w4ve.mixin;
import qa.w4ve.EmoteGlCheck;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.concurrent.CompletableFuture;
@Mixin(Minecraft.class)
public abstract class ReloadProbe {
    @Inject(method="reloadResourcePacks()Ljava/util/concurrent/CompletableFuture;", at=@At("RETURN"))
    private void qa$reload(CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        if (!EmoteGlCheck.armed) return;
        long begin = System.nanoTime();
        EmoteGlCheck.reloads++;
        EmoteGlCheck.pendingReloads++;
        cir.getReturnValue().whenComplete((nothing, error) -> {
            EmoteGlCheck.reloadMs += (System.nanoTime() - begin) / 1_000_000.0;
            EmoteGlCheck.pendingReloads--;
        });
    }
}
