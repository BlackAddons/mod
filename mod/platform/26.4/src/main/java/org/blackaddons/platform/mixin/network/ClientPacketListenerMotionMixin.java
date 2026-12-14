package org.blackaddons.platform.mixin.network;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityMotionPacket;
import org.blackaddons.platform.event.PacketHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 26.4 moved explosion knockback out of the explode packet into this one. */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMotionMixin {

    @Inject(method = "handleAddEntityMotion", at = @At("TAIL"))
    private void blackaddons$addedMotion(ClientboundAddEntityMotionPacket packet, CallbackInfo ci) {
        if (packet.impulse().lengthSqr() > 0.0) PacketHooks.knockback(packet.id());
    }
}
