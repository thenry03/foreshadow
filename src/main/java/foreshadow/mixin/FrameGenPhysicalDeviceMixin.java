package foreshadow.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanPhysicalDevice;
import it.unimi.dsi.fastutil.ints.Int2IntMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import foreshadow.audit.HookCatalog;
import foreshadow.module.framegen.FrameGenModule;

/** Frame generation: one more compute queue. Runs before any module is active, so it asks whether the experiment is wanted. */
@Mixin(VulkanPhysicalDevice.class)
public abstract class FrameGenPhysicalDeviceMixin {
	@Inject(method = "queueFamilyCreateInfoMap()Lit/unimi/dsi/fastutil/ints/Int2IntMap;", at = @At("RETURN"),
			cancellable = true, require = 0)
	private void foreshadow$frameGenQueue(CallbackInfoReturnable<Int2IntMap> callback) {
		if (!FrameGenModule.REQUESTED) {
			return;
		}
		HookCatalog.FRAME_GEN_QUEUE.hit();
		callback.setReturnValue(FrameGenModule.INSTANCE.withExtraQueue(callback.getReturnValue(),
				(VulkanPhysicalDevice) (Object) this));
	}
}
