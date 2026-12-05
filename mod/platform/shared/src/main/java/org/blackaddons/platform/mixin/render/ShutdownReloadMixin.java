package org.blackaddons.platform.mixin.render;

import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/*
 * Quitting from a server with a resource pack pops the pack and starts a reload that close() never waits for, so it
 * keeps creating GPU objects on the destroyed device and the Vulkan loader aborts the process.
 */
@Mixin(Minecraft.class)
public abstract class ShutdownReloadMixin {

    @Shadow
    public abstract boolean isRunning();

    @Inject(method = "reloadResourcePacks()Ljava/util/concurrent/CompletableFuture;", at = @At("HEAD"), cancellable = true)
    private void blackaddons$skipReloadWhileStopping(CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        if (!isRunning()) cir.setReturnValue(CompletableFuture.completedFuture(null));
    }
}
