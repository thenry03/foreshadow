package foreshadow.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** How the game counts what it sends to the GPU. */
@Mixin(VulkanCommandEncoder.class)
public interface FrameGenCommandEncoderAccessor {
	@Accessor("submitSemaphore")
	long foreshadow$submitSemaphore();

	@Accessor("currentSubmitIndex")
	long foreshadow$currentSubmitIndex();
}
