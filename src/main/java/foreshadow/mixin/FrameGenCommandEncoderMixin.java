package foreshadow.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import foreshadow.audit.HookCatalog;
import foreshadow.module.framegen.FrameGenModule;

/**
 * Frame generation: the end of each render pass, also of those of Iris, is where a frame can be cut into pieces. And from
 * when on the game waits for the GPU.
 */
@Mixin(VulkanCommandEncoder.class)
public abstract class FrameGenCommandEncoderMixin {
	@Inject(method = "submitRenderPass()V", at = @At("TAIL"), require = 0)
	private void foreshadow$frameGenPassEnd(CallbackInfo callback) {
		if (!FrameGenModule.INSTANCE.presenting()) {
			return;
		}
		HookCatalog.FRAME_GEN_PASS_END.hit();
		FrameGenModule.INSTANCE.onPassEnd((VulkanCommandEncoder) (Object) this);
	}

	@Inject(method = "submit()V", at = @At(value = "INVOKE", ordinal = 0,
			target = "Lcom/mojang/renderpearl/backend/vulkan/VulkanCommandEncoder;awaitSubmitCompletion(JJ)Z"),
			require = 0)
	private void foreshadow$frameGenSubmitted(CallbackInfo callback) {
		if (!FrameGenModule.INSTANCE.presenting()) {
			return;
		}
		HookCatalog.FRAME_GEN_SUBMITTED.hit();
		FrameGenModule.INSTANCE.onSubmitted();
	}
}
