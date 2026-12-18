package dev.kamionki.phonon.mixin;

import dev.kamionki.phonon.PhononClient;
import dev.kamionki.phonon.ui.InventoryButtonController;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenMixin {

    @Shadow
    protected int leftPos;

    @Shadow
    protected int topPos;

    @Shadow
    protected int imageWidth;

    @Inject(method = "renderContents", at = @At("TAIL"))
    private void phonon$renderInventoryButton(GuiGraphics graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        if (!PhononClient.isInitialized()) {
            return;
        }
        InventoryButtonController.render(
                (AbstractContainerScreen<?>) (Object) this,
                graphics,
                mouseX,
                mouseY,
                this.leftPos,
                this.topPos,
                this.imageWidth
        );
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void phonon$onMouseClicked(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        if (!PhononClient.isInitialized() || event == null) {
            return;
        }
        if (InventoryButtonController.onMouseClicked(
                (AbstractContainerScreen<?>) (Object) this,
                event.x(),
                event.y(),
                event.button(),
                this.leftPos,
                this.topPos,
                this.imageWidth
        )) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "mouseDragged", at = @At("HEAD"), cancellable = true)
    private void phonon$onMouseDragged(MouseButtonEvent event, double dragX, double dragY, CallbackInfoReturnable<Boolean> cir) {
        if (!PhononClient.isInitialized() || event == null) {
            return;
        }
        if (InventoryButtonController.onMouseDragged(
                (AbstractContainerScreen<?>) (Object) this,
                event.x(),
                event.y(),
                event.button(),
                this.leftPos,
                this.topPos,
                this.imageWidth
        )) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true)
    private void phonon$onMouseReleased(MouseButtonEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (!PhononClient.isInitialized() || event == null) {
            return;
        }
        if (InventoryButtonController.onMouseReleased(event.button())) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "removed", at = @At("TAIL"))
    private void phonon$onRemoved(CallbackInfo ci) {
        InventoryButtonController.resetDrag();
    }
}
