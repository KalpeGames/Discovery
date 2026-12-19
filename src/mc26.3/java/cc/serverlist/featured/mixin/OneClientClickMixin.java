package cc.serverlist.featured.mixin;

import cc.serverlist.featured.ui.OneClientMenu;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Takes clicks on the Discovery bar before OneClient's lobby (a Compose screen) hands them to
 * its own UI. The lobby inherits mouseClicked from polycompose's ComposeScreen, so the hook is
 * there, and does nothing for any other Compose screen. It also draws the bar on OneClient's pause
 * menu, which doesn't override the drawing either (its clicks: {@link OneClientPauseMixin}).
 */
@Pseudo
@Mixin(targets = "org.polyfrost.compose.minecraft.screen.ComposeScreen", remap = false)
public abstract class OneClientClickMixin {
    @Inject(method = "mouseClicked(Lnet/minecraft/client/input/MouseButtonEvent;Z)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private void serverlist$clickDiscovery(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        if (OneClientMenu.isLobby(this) && OneClientMenu.click((Screen) (Object) this, event.x(), event.y(), event.button())) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", at = @At("TAIL"), require = 0)
    private void serverlist$drawPauseDiscovery(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (OneClientMenu.isPause(this)) {
            OneClientMenu.draw((Screen) (Object) this, g, mouseX, mouseY);
        }
    }
}
