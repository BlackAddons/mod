package org.blackaddons.platform.mixin.fme.vanilla;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.core.BlockPos;
import org.blackaddons.platform.features.impl.visual.fme.FmeBlockRemapper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** 26.4 hands each fluid face its color as a baked quad, past the {@code vertex} hook in {@link FluidRendererMixin}. */
@Mixin(FluidRenderer.class)
public abstract class FluidFaceFmeMixin {

    @ModifyArg(
            method = "tesselate",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/block/FluidRenderer;addFace(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;Lnet/minecraft/client/renderer/block/FluidRenderer$Output;FFFLorg/joml/Vector3fc;FFLorg/joml/Vector3fc;FFLorg/joml/Vector3fc;FFLorg/joml/Vector3fc;FFIIILnet/minecraft/core/Direction;Z)V"),
            index = 17
    )
    private int blackaddons$applyFmeTint(int color, @Local(argsOnly = true) BlockPos pos) {
        return FmeBlockRemapper.multiplyTint(color, FmeBlockRemapper.tintAt(pos.getX(), pos.getY(), pos.getZ()));
    }
}
