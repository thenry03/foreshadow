package foreshadow.module.framegen;

import java.nio.LongBuffer;

import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanUtils;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.vma.Vma;
import org.lwjgl.util.vma.VmaAllocationCreateInfo;
import org.lwjgl.vulkan.KHRSynchronization2;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkDependencyInfo;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkImageCopy;
import org.lwjgl.vulkan.VkImageCreateInfo;
import org.lwjgl.vulkan.VkImageMemoryBarrier2;
import org.lwjgl.vulkan.VkImageViewCreateInfo;

/**
 * An image of our own in the graphics card's memory, with one view of all of it. Those of the game belong to one queue;
 * these may be used by several without handing them over.
 *
 * @param aspect what it holds: colour or depth.
 */
record VulkanImage(long image, long memory, long view, int aspect) {
	/** @param families of the queues that use it, each once. */
	static VulkanImage create(VkDevice device, long vma, int format, int aspect, int width, int height, int usage,
			int... families) {
		try (MemoryStack stack = MemoryStack.stackPush()) {
			VkImageCreateInfo info = VkImageCreateInfo.calloc(stack).sType$Default().imageType(VK12.VK_IMAGE_TYPE_2D)
					.format(format).mipLevels(1).arrayLayers(1).samples(VK12.VK_SAMPLE_COUNT_1_BIT)
					.tiling(VK12.VK_IMAGE_TILING_OPTIMAL).usage(usage);
			if (families.length > 1) {
				info.sharingMode(VK12.VK_SHARING_MODE_CONCURRENT).queueFamilyIndexCount(families.length)
						.pQueueFamilyIndices(stack.ints(families));
			}
			info.extent().set(width, height, 1);
			VmaAllocationCreateInfo where = VmaAllocationCreateInfo.calloc(stack)
					.usage(Vma.VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE);
			LongBuffer image = stack.callocLong(1);
			PointerBuffer memory = stack.callocPointer(1);
			check(Vma.vmaCreateImage(vma, info, where, image, memory, null));
			VkImageViewCreateInfo whole = VkImageViewCreateInfo.calloc(stack).sType$Default().image(image.get(0))
					.viewType(VK12.VK_IMAGE_VIEW_TYPE_2D).format(format);
			whole.subresourceRange().aspectMask(aspect).levelCount(1).layerCount(1);
			LongBuffer view = stack.callocLong(1);
			int result = VK12.vkCreateImageView(device, whole, null, view);
			if (result != VK12.VK_SUCCESS) {
				Vma.vmaDestroyImage(vma, image.get(0), memory.get(0));
			}
			check(result);
			return new VulkanImage(image.get(0), memory.get(0), view.get(0), aspect);
		}
	}

	void destroy(VkDevice device, long vma) {
		VK12.vkDestroyImageView(device, view, null);
		Vma.vmaDestroyImage(vma, image, memory);
	}

	/** When the game's queue has finished what it has been given so far. Some may be null: never made. */
	static void destroyLater(VulkanDevice device, VulkanImage... images) {
		for (VulkanImage image : images) {
			if (image != null) {
				device.createCommandEncoder().queueForDestroy(() -> image.destroy(device.vkDevice(), device.vma()));
			}
		}
	}

	/** Copies one image of the same format and size into another. */
	static void copy(MemoryStack stack, VkCommandBuffer commands, long from, int fromLayout, long to, int aspect,
			int width, int height) {
		VkImageCopy.Buffer region = VkImageCopy.calloc(1, stack);
		region.srcSubresource().aspectMask(aspect).layerCount(1);
		region.dstSubresource().aspectMask(aspect).layerCount(1);
		region.extent().set(width, height, 1);
		VK12.vkCmdCopyImage(commands, from, fromLayout, to, VK12.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, region);
	}

	/** Lets what was written at one stage be used at another, and changes the layout. */
	static void barrier(MemoryStack stack, VkCommandBuffer commands, long image, int aspect, int before, int after,
			long writingStage, long written, long usingStage, long used) {
		VkImageMemoryBarrier2.Buffer barrier = VkImageMemoryBarrier2.calloc(1, stack).sType$Default()
				.srcStageMask(writingStage).srcAccessMask(written).dstStageMask(usingStage).dstAccessMask(used)
				.oldLayout(before).newLayout(after).srcQueueFamilyIndex(VK12.VK_QUEUE_FAMILY_IGNORED)
				.dstQueueFamilyIndex(VK12.VK_QUEUE_FAMILY_IGNORED).image(image);
		barrier.subresourceRange().aspectMask(aspect).levelCount(1).layerCount(1);
		KHRSynchronization2.vkCmdPipelineBarrier2KHR(commands,
				VkDependencyInfo.calloc(stack).sType$Default().pImageMemoryBarriers(barrier));
	}

	static void check(int result) {
		if (result != VK12.VK_SUCCESS) {
			throw new IllegalStateException("Vulkan refused a call: " + VulkanUtils.resultToString(result));
		}
	}
}
