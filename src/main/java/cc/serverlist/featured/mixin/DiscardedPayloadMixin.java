package cc.serverlist.featured.mixin;

import cc.serverlist.featured.api.PartnerChannel;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.DiscardedPayload;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Vanilla reads a channel it doesn't know into an empty {@link DiscardedPayload} and writes
 * nothing for one. For the partner channel and {@code minecraft:register}, PartnerChannel's codec
 * keeps and writes the bytes instead (there is no Fabric API to register a payload type with).
 */
@Mixin(DiscardedPayload.class)
abstract class DiscardedPayloadMixin {
    @Inject(method = "codec", at = @At("HEAD"), cancellable = true)
    private static <B extends FriendlyByteBuf> void serverlist$partnerChannel(Identifier id, int max,
            CallbackInfoReturnable<StreamCodec<B, DiscardedPayload>> cir) {
        if (PartnerChannel.handles(id)) {
            cir.setReturnValue(PartnerChannel.codec(id, max));
        }
    }
}
