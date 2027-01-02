package foreshadow.mixin;

import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import foreshadow.audit.HookCatalog;
import foreshadow.module.framegen.FrameCapture;
import foreshadow.module.framegen.FrameGenModule;

/** Frame generation: the picture before the GUI. */
@Mixin(GameRenderer.class)
public abstract class FrameGenGameRendererMixin {
	@Inject(method = "render()V", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V"), require = 0)
	private void foreshadow$frameGenBeforeGui(CallbackInfo callback) {
		FrameCapture capture = FrameGenModule.INSTANCE.capture();
		if (capture == null) {
			return;
		}
		HookCatalog.FRAME_GEN_BEFORE_GUI.hit();
		capture.onBeforeGui();
	}
}
