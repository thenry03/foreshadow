package foreshadow.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanQueue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** How the game counts what it sends to the GPU, and what it is about to send. */
@Mixin(VulkanCommandEncoder.class)
public interface FrameGenCommandEncoderAccessor {
	@Accessor("submitSemaphore")
	long foreshadow$submitSemaphore();

	@Accessor("currentSubmitIndex")
	long foreshadow$currentSubmitIndex();

	@Accessor("submissionBuilder")
	VulkanQueue.Submission foreshadow$submission();

	@Invoker("endCommandBuffer")
	void foreshadow$endCommandBuffer();
}
