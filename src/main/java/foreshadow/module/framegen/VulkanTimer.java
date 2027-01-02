package foreshadow.module.framegen;

import java.nio.LongBuffer;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkPhysicalDeviceProperties;
import org.lwjgl.vulkan.VkQueryPoolCreateInfo;

/** The mean GPU time of some work that is recorded again and again, in turns: the time of a turn is read at its next use. */
final class VulkanTimer {
	private static final int ENDS = 2;
	private static final double NANOS_PER_MILLI = 1e6;

	private final VkDevice device;
	private final long pool;
	private final double nanosPerTick;
	private final boolean[] waiting;
	private double sumMillis;
	private long measured;

	VulkanTimer(VkDevice device, int turns) {
		this.device = device;
		waiting = new boolean[turns];
		try (MemoryStack stack = MemoryStack.stackPush()) {
			VkPhysicalDeviceProperties properties = VkPhysicalDeviceProperties.calloc(stack);
			VK12.vkGetPhysicalDeviceProperties(device.getPhysicalDevice(), properties);
			nanosPerTick = properties.limits().timestampPeriod();
			LongBuffer made = stack.callocLong(1);
			VulkanImage.check(VK12.vkCreateQueryPool(device, VkQueryPoolCreateInfo.calloc(stack).sType$Default()
					.queryType(VK12.VK_QUERY_TYPE_TIMESTAMP).queryCount(turns * ENDS), null, made));
			pool = made.get(0);
		}
	}

	/** The GPU must have finished this turn's last use. */
	void begin(MemoryStack stack, VkCommandBuffer commands, int turn) {
		if (waiting[turn]) {
			LongBuffer ends = stack.callocLong(ENDS);
			if (VK12.vkGetQueryPoolResults(device, pool, turn * ENDS, ENDS, ends, Long.BYTES,
					VK12.VK_QUERY_RESULT_64_BIT) == VK12.VK_SUCCESS) {
				sumMillis += (ends.get(1) - ends.get(0)) * nanosPerTick / NANOS_PER_MILLI;
				measured++;
			}
		}
		VK12.vkCmdResetQueryPool(commands, pool, turn * ENDS, ENDS);
		VK12.vkCmdWriteTimestamp(commands, VK12.VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, pool, turn * ENDS);
		waiting[turn] = true;
	}

	void end(VkCommandBuffer commands, int turn) {
		VK12.vkCmdWriteTimestamp(commands, VK12.VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, pool, turn * ENDS + 1);
	}

	double meanMillis() {
		return measured == 0 ? 0 : sumMillis / measured;
	}

	void free() {
		VK12.vkDestroyQueryPool(device, pool, null);
	}
}
