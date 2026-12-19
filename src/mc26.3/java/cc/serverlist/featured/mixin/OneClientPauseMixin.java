package cc.serverlist.featured.mixin;

import cc.serverlist.featured.ui.OneClientMenu;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Takes clicks on the Discovery bar on OneClient's pause menu, which handles its own clicks. */
@Pseudo
@Mixin(targets = "org.polyfrost.polyplus.client.gui.pausescreen.OneClientPauseScreen", remap = false)
public abstract class OneClientPauseMixin {
    @Inject(method = "mouseClicked(Lnet/minecraft/client/input/MouseButtonEvent;Z)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private void serverlist$clickDiscovery(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        if (OneClientMenu.isPause(this) && OneClientMenu.click((Screen) (Object) this, event.x(), event.y(), event.button())) {
            cir.setReturnValue(true);
        }
    }
}
