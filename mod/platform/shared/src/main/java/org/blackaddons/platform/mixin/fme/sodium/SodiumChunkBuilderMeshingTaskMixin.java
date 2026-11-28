package org.blackaddons.platform.mixin.fme.sodium;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.caffeinemc.mods.sodium.client.render.chunk.occlusion.DirectionalVisGraph;
import net.caffeinemc.mods.sodium.client.world.LevelSlice;
import net.minecraft.world.level.block.state.BlockState;
import org.blackaddons.platform.features.impl.visual.fme.FmeBlockRemapper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.tasks.ChunkBuilderMeshingTask", remap = false)
public abstract class SodiumChunkBuilderMeshingTaskMixin {
    /** setOpaque only gets section-local coordinates, so the world read of the same block decides. */
    @Unique private boolean blackaddons$fmeSeeThrough;

    @WrapOperation(
        method = "execute",
        at = @At(
            value = "INVOKE",
            target = "Lnet/caffeinemc/mods/sodium/client/world/LevelSlice;getBlockState(III)Lnet/minecraft/world/level/block/state/BlockState;"
        ),
        require = 0,
        remap = false
    )
    private BlockState blackaddons$readFmeSeeThrough(LevelSlice slice, int x, int y, int z, Operation<BlockState> original) {
        BlockState state = original.call(slice, x, y, z);
        this.blackaddons$fmeSeeThrough = !FmeBlockRemapper.opaqueForVisibility(x, y, z);
        return state;
    }

    @WrapOperation(
        method = "execute",
        at = @At(value = "INVOKE", target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/occlusion/DirectionalVisGraph;setOpaque(III)V"),
        require = 0,
        remap = false
    )
    private void blackaddons$skipFmeSeeThrough(DirectionalVisGraph visGraph, int x, int y, int z, Operation<Void> original) {
        if (!this.blackaddons$fmeSeeThrough) {
            original.call(visGraph, x, y, z);
        }
    }
}
