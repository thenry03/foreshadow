package foreshadow.mixin;

import java.nio.FloatBuffer;

import com.mojang.renderpearl.backend.vulkan.VulkanBackend;
import org.lwjgl.vulkan.VkDeviceQueueCreateInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import foreshadow.audit.HookCatalog;
import foreshadow.module.framegen.FrameGenModule;

/** Frame generation: the priority of the extra queue. The game leaves all of its own at 0, the lowest. */
@Mixin(VulkanBackend.class)
public abstract class FrameGenVulkanBackendMixin {
	@Redirect(method = "createDevice(Lcom/mojang/renderpearl/backend/vulkan/init/FeatureSet;"
			+ "Lcom/mojang/renderpearl/backend/vulkan/VulkanPhysicalDevice;)Lorg/lwjgl/vulkan/VkDevice;",
			at = @At(value = "INVOKE", target = "Lorg/lwjgl/vulkan/VkDeviceQueueCreateInfo$Buffer;"
					+ "pQueuePriorities(Ljava/nio/FloatBuffer;)Lorg/lwjgl/vulkan/VkDeviceQueueCreateInfo$Buffer;"),
			require = 0)
	private static VkDeviceQueueCreateInfo.Buffer foreshadow$frameGenPriority(VkDeviceQueueCreateInfo.Buffer info,
			FloatBuffer priorities) {
		if (!FrameGenModule.REQUESTED) {
			return info.pQueuePriorities(priorities);
		}
		HookCatalog.FRAME_GEN_PRIORITY.hit();
		return info.pQueuePriorities(FrameGenModule.INSTANCE.withPriority(info.queueFamilyIndex(), priorities));
	}
}
