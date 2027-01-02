package foreshadow.mixin;

import java.util.function.Supplier;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import net.minecraft.client.gui.render.GuiRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import foreshadow.audit.HookCatalog;
import foreshadow.module.framegen.FrameCapture;
import foreshadow.module.framegen.FrameGenModule;

/**
 * Frame generation: the GUI apart from the world. {@code executeDrawRange} draws the prepared GUI into the target it is
 * given and changes nothing it draws from, so the same draws can go into another target right after.
 */
@Mixin(GuiRenderer.class)
public abstract class FrameGenGuiRendererMixin {
	@Shadow
	private void executeDrawRange(Supplier<String> label, RenderTarget target, GpuBufferSlice transforms, int from,
			int to) {
		throw new AssertionError();
	}

	@Inject(method = "executeDrawRange(Ljava/util/function/Supplier;Lcom/mojang/blaze3d/pipeline/RenderTarget;"
			+ "Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;II)V", at = @At("RETURN"), require = 0)
	private void foreshadow$frameGenGuiDrawn(Supplier<String> label, RenderTarget target, GpuBufferSlice transforms,
			int from, int to, CallbackInfo callback) {
		FrameCapture capture = FrameGenModule.INSTANCE.capture();
		if (capture == null) {
			return;
		}
		HookCatalog.FRAME_GEN_GUI_DRAWN.hit();
		capture.onGuiDrawn(target, other -> executeDrawRange(label, other, transforms, from, to));
	}
}
