package foreshadow.module.framegen;

import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.concurrent.TimeUnit;

import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandPool;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTexture;
import com.mojang.renderpearl.backend.vulkan.VulkanQueue;
import com.mojang.renderpearl.backend.vulkan.VulkanUtils;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.vma.Vma;
import org.lwjgl.util.vma.VmaAllocationCreateInfo;
import org.lwjgl.vulkan.KHRSwapchain;
import org.lwjgl.vulkan.KHRSynchronization2;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VK13;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkCommandBufferBeginInfo;
import org.lwjgl.vulkan.VkDependencyInfo;
import org.lwjgl.vulkan.VkImageBlit;
import org.lwjgl.vulkan.VkImageCopy;
import org.lwjgl.vulkan.VkImageCreateInfo;
import org.lwjgl.vulkan.VkImageMemoryBarrier2;
import org.lwjgl.vulkan.VkPresentInfoKHR;
import org.lwjgl.vulkan.VkSemaphoreCreateInfo;
import org.lwjgl.vulkan.VkSemaphoreTypeCreateInfo;
import org.lwjgl.vulkan.VkSemaphoreWaitInfo;

import foreshadow.mixin.FrameGenCommandEncoderAccessor;

/**
 * The presenter thread with Vulkan: a compute queue of its own. The copies look as the window needs them, because such a
 * queue can only move pixels, not turn or convert them.
 *
 * <p>Its marks are counts: the game counts its submissions in a timeline semaphore, and this class its presents in
 * another one.
 */
final class VulkanPresenter extends Presenter {
	/** Presents the GPU may still be working on: one more than the window has images. */
	private static final int IN_FLIGHT = 4;
	private static final long TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(1);
	private static final long TRANSFER = VK13.VK_PIPELINE_STAGE_2_TRANSFER_BIT;
	private static final long ALL_COMMANDS = VK13.VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT;

	private final VulkanDevice device;
	private final WindowImages window;
	private final VulkanQueue queue;
	private final long gameCount;
	private final long presentCount;
	private final VulkanCommandPool[] pools = new VulkanCommandPool[IN_FLIGHT];
	private final long[] acquired = new long[IN_FLIGHT];

	private final long[] copies = new long[FrameHandover.COPIES];
	private final long[] copyMemory = new long[FrameHandover.COPIES];
	/** Presenter thread. */
	private long presents;

	/**
	 * Render thread, while no image of the window is taken.
	 *
	 * @param gameCount the timeline semaphore in which the game counts its submissions.
	 */
	VulkanPresenter(VulkanDevice device, WindowImages window, ExtraQueue extra, long gameCount, long slotNanos) {
		super(slotNanos);
		this.device = device;
		this.window = window;
		this.gameCount = gameCount;
		queue = new VulkanQueue(device, extra.family(), extra.index());
		presentCount = createSemaphore(true);
		for (int i = 0; i < IN_FLIGHT; i++) {
			pools[i] = new VulkanCommandPool(device, queue);
			acquired[i] = createSemaphore(false);
		}
		for (int i = 0; i < copies.length; i++) {
			createCopy(i, device.graphicsQueue().queueFamilyIndex(), extra.family());
		}
	}

	// Render thread

	@Override
	protected void copy(CommandEncoderBackend backend, GpuTexture texture, FrameHandover.Copy into) {
		VulkanCommandEncoder encoder = (VulkanCommandEncoder) backend;
		VulkanGpuTexture frame = (VulkanGpuTexture) texture;
		VkCommandBuffer commands = encoder.allocateAndBeginTransientCommandBuffer();
		try (MemoryStack stack = MemoryStack.stackPush()) {
			long copy = copies[into.index];
			layout(stack, commands, copy, VK12.VK_IMAGE_LAYOUT_UNDEFINED, VK12.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 0,
					VK13.VK_ACCESS_2_TRANSFER_WRITE_BIT);
			int width = Math.min(window.width(), frame.getWidth(0));
			int height = Math.min(window.height(), frame.getHeight(0));
			VkImageBlit.Buffer region = VkImageBlit.calloc(1, stack);
			region.srcSubresource().aspectMask(VK12.VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
			region.dstSubresource().aspectMask(VK12.VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
			// upside down, as the game does it: its pictures start at the bottom
			region.srcOffsets(1).set(width, height, 1);
			region.dstOffsets(0).set(0, height, 0);
			region.dstOffsets(1).set(width, 0, 1);
			VK12.vkCmdBlitImage(commands, frame.vkImage(), VK12.VK_IMAGE_LAYOUT_GENERAL, copy,
					VK12.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, region, VK12.VK_FILTER_NEAREST);
			layout(stack, commands, copy, VK12.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
					VK12.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK13.VK_ACCESS_2_TRANSFER_WRITE_BIT, 0);
			// what the game draws next waits until the frame has been read
			VulkanCommandEncoder.memoryBarrier(commands, stack);
			check(VK12.vkEndCommandBuffer(commands));
		}
		encoder.execute(commands);
		// the submission the game is filling now
		into.drawn = ((FrameGenCommandEncoderAccessor) encoder).foreshadow$currentSubmitIndex();
	}

	@Override
	protected void free() {
		queue.waitIdle();
		for (int i = 0; i < IN_FLIGHT; i++) {
			pools[i].destroy();
			VK12.vkDestroySemaphore(device.vkDevice(), acquired[i], null);
		}
		VK12.vkDestroySemaphore(device.vkDevice(), presentCount, null);
		for (int i = 0; i < copies.length; i++) {
			long copy = copies[i];
			long memory = copyMemory[i];
			// the game's queue may still be writing the last one
			device.createCommandEncoder().queueForDestroy(() -> Vma.vmaDestroyImage(device.vma(), copy, memory));
		}
	}

	// Presenter thread

	@Override
	protected void attach() {
	}

	@Override
	protected void detach() {
	}

	@Override
	protected boolean present(FrameHandover.Copy copy, long slotStart, boolean first) {
		long number = presents + 1;
		int turn = (int) (number % IN_FLIGHT);
		if (number > IN_FLIGHT) {
			await(number - IN_FLIGHT);
		}
		try (MemoryStack stack = MemoryStack.stackPush()) {
			IntBuffer image = stack.callocInt(1);
			if (!usable(KHRSwapchain.vkAcquireNextImageKHR(device.vkDevice(), window.swapchain(), TIMEOUT_NANOS,
					acquired[turn], VK12.VK_NULL_HANDLE, image), "take an image of the window")) {
				return false;
			}
			int index = image.get(0);
			pools[turn].reset();
			VkCommandBuffer commands = pools[turn].allocateBuffer();
			record(stack, commands, copies[copy.index], window.images()[index]);
			try (VulkanQueue.Submission submission = queue.beginSubmit()) {
				submission.waitSemaphore(acquired[turn], 0, TRANSFER);
				// passed already, but only this makes the GPU see what the other queue wrote
				submission.waitSemaphore(gameCount, copy.drawn, TRANSFER);
				submission.executeCommands(commands);
				submission.signalSemaphore(window.presentSemaphores()[index], 0, ALL_COMMANDS);
				submission.signalSemaphore(presentCount, number, ALL_COMMANDS);
			}
			copy.shown = number;
			presents = number;
			done(StepTimes.Step.DRAW);
			VkPresentInfoKHR info = VkPresentInfoKHR.calloc(stack).sType$Default()
					.pWaitSemaphores(stack.longs(window.presentSemaphores()[index])).swapchainCount(1)
					.pSwapchains(stack.longs(window.swapchain())).pImageIndices(stack.ints(index));
			int result = KHRSwapchain.vkQueuePresentKHR(queue.vkQueue(), info);
			done(StepTimes.Step.SHOW);
			return usable(result, "show a frame");
		}
	}

	/** Whether the window's images can still be used after this result. */
	private boolean usable(int result, String action) {
		if (result == KHRSwapchain.VK_ERROR_OUT_OF_DATE_KHR) {
			outdate();
			return false;
		}
		if (result == KHRSwapchain.VK_SUBOPTIMAL_KHR) {
			// this frame can still be shown; then the game makes new images
			outdate();
			return true;
		}
		if (result != VK12.VK_SUCCESS) {
			throw new IllegalStateException("Vulkan could not " + action + ": " + VulkanUtils.resultToString(result));
		}
		return true;
	}

	private void record(MemoryStack stack, VkCommandBuffer commands, long from, long to) {
		check(VK12.vkBeginCommandBuffer(commands, VkCommandBufferBeginInfo.calloc(stack).sType$Default()
				.flags(VK12.VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT)));
		// from the stage at which the submission waits for the image
		layout(stack, commands, to, VK12.VK_IMAGE_LAYOUT_UNDEFINED, VK12.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 0,
				VK13.VK_ACCESS_2_TRANSFER_WRITE_BIT);
		VkImageCopy.Buffer region = VkImageCopy.calloc(1, stack);
		region.srcSubresource().aspectMask(VK12.VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
		region.dstSubresource().aspectMask(VK12.VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
		region.extent().set(window.width(), window.height(), 1);
		VK12.vkCmdCopyImage(commands, from, VK12.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, to,
				VK12.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, region);
		layout(stack, commands, to, VK12.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
				KHRSwapchain.VK_IMAGE_LAYOUT_PRESENT_SRC_KHR, VK13.VK_ACCESS_2_TRANSFER_WRITE_BIT, 0);
		check(VK12.vkEndCommandBuffer(commands));
	}

	private static void layout(MemoryStack stack, VkCommandBuffer commands, long image, int before, int after,
			long written, long used) {
		VkImageMemoryBarrier2.Buffer barrier = VkImageMemoryBarrier2.calloc(1, stack).sType$Default()
				.srcStageMask(TRANSFER).srcAccessMask(written).dstStageMask(TRANSFER).dstAccessMask(used)
				.oldLayout(before).newLayout(after).srcQueueFamilyIndex(VK12.VK_QUEUE_FAMILY_IGNORED)
				.dstQueueFamilyIndex(VK12.VK_QUEUE_FAMILY_IGNORED).image(image);
		barrier.subresourceRange().aspectMask(VK12.VK_IMAGE_ASPECT_COLOR_BIT).levelCount(1).layerCount(1);
		KHRSynchronization2.vkCmdPipelineBarrier2KHR(commands,
				VkDependencyInfo.calloc(stack).sType$Default().pImageMemoryBarriers(barrier));
	}

	private void await(long number) {
		try (MemoryStack stack = MemoryStack.stackPush()) {
			int result = VK12.vkWaitSemaphores(device.vkDevice(), VkSemaphoreWaitInfo.calloc(stack).sType$Default()
					.semaphoreCount(1).pSemaphores(stack.longs(presentCount)).pValues(stack.longs(number)), TIMEOUT_NANOS);
			if (result != VK12.VK_SUCCESS) {
				throw new IllegalStateException("the GPU did not finish a present: "
						+ VulkanUtils.resultToString(result));
			}
		}
	}

	// Either thread

	@Override
	protected boolean isDrawn(long mark) {
		return reached(gameCount, mark);
	}

	@Override
	protected boolean isShown(long mark) {
		return reached(presentCount, mark);
	}

	private boolean reached(long semaphore, long number) {
		try (MemoryStack stack = MemoryStack.stackPush()) {
			LongBuffer count = stack.callocLong(1);
			check(VK12.vkGetSemaphoreCounterValue(device.vkDevice(), semaphore, count));
			return count.get(0) >= number;
		}
	}

	/** An image that both queues may use without handing it over. */
	private void createCopy(int index, int gameFamily, int ownFamily) {
		try (MemoryStack stack = MemoryStack.stackPush()) {
			VkImageCreateInfo info = VkImageCreateInfo.calloc(stack).sType$Default().imageType(VK12.VK_IMAGE_TYPE_2D)
					.format(window.format()).mipLevels(1).arrayLayers(1).samples(VK12.VK_SAMPLE_COUNT_1_BIT)
					.tiling(VK12.VK_IMAGE_TILING_OPTIMAL)
					.usage(VK12.VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK12.VK_IMAGE_USAGE_TRANSFER_DST_BIT)
					.sharingMode(VK12.VK_SHARING_MODE_CONCURRENT).queueFamilyIndexCount(2)
					.pQueueFamilyIndices(stack.ints(gameFamily, ownFamily));
			info.extent().set(window.width(), window.height(), 1);
			VmaAllocationCreateInfo memory = VmaAllocationCreateInfo.calloc(stack)
					.usage(Vma.VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE);
			LongBuffer image = stack.callocLong(1);
			PointerBuffer allocation = stack.callocPointer(1);
			check(Vma.vmaCreateImage(device.vma(), info, memory, image, allocation, null));
			copies[index] = image.get(0);
			copyMemory[index] = allocation.get(0);
		}
	}

	private long createSemaphore(boolean counting) {
		try (MemoryStack stack = MemoryStack.stackPush()) {
			VkSemaphoreCreateInfo info = VkSemaphoreCreateInfo.calloc(stack).sType$Default();
			if (counting) {
				info.pNext(VkSemaphoreTypeCreateInfo.calloc(stack).sType$Default()
						.semaphoreType(VK12.VK_SEMAPHORE_TYPE_TIMELINE));
			}
			LongBuffer handle = stack.callocLong(1);
			check(VK12.vkCreateSemaphore(device.vkDevice(), info, null, handle));
			return handle.get(0);
		}
	}

	private static void check(int result) {
		if (result != VK12.VK_SUCCESS) {
			throw new IllegalStateException("Vulkan refused a call: " + VulkanUtils.resultToString(result));
		}
	}
}
