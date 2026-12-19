package cc.serverlist.featured.mixin;

import cc.serverlist.featured.ui.OneClientMenu;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws the Discovery bar on OneClient's lobby menu, after the lobby has drawn itself. */
@Pseudo
@Mixin(targets = "org.polyfrost.polyplus.client.gui.PolyPlusLobbyScreen", remap = false)
public abstract class OneClientLobbyMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", at = @At("TAIL"), require = 0)
    private void serverlist$drawDiscovery(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        OneClientMenu.draw((Screen) (Object) this, g, mouseX, mouseY);
    }
}
