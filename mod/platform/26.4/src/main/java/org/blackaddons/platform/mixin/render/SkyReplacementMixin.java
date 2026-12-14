package org.blackaddons.platform.mixin.render;

import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.world.level.dimension.DimensionType;
import org.blackaddons.platform.impl.world.CustomSkyRenderer;
import org.blackaddons.platform.impl.world.SkyGpuKt;
import org.blackaddons.platform.impl.world.SkyReplacement;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/*
 * A replaced overworld sky draws instead of vanilla's whole sky. The End sky stays vanilla. Uniforms and bakes go out
 * in prepare, because render already runs inside vanilla's open pass. Prepare is hooked at HEAD: it returns early on
 * some frames, where a TAIL hook would not run.
 */
@Mixin(SkyRenderer.class)
public abstract class SkyReplacementMixin {
    @Unique
    private static boolean blackaddons$replaces(SkyRenderState state) {
        return state.skybox == DimensionType.Skybox.OVERWORLD && SkyReplacement.getActive();
    }

    @Inject(method = "prepare", at = @At("HEAD"))
    private void blackaddons$prepareReplacement(SkyRenderState state, CallbackInfo ci) {
        if (blackaddons$replaces(state)) CustomSkyRenderer.prepare();
    }

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void blackaddons$drawReplacement(SkyRenderState state, RenderPass pass, Vector4f color, CallbackInfo ci) {
        if (!blackaddons$replaces(state)) return;
        SkyGpuKt.setSkyPass(pass);
        try {
            CustomSkyRenderer.drawPrepared();
        } finally {
            SkyGpuKt.setSkyPass(null);
        }
        ci.cancel();
    }
}
