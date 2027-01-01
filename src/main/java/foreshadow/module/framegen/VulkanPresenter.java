package foreshadow.module.framegen;

import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.concurrent.TimeUnit;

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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import foreshadow.Foreshadow;

/**
 * Shows the newest finished frame at every slot of a {@link SlotClock}, from a thread and a Vulkan queue of its own.
 * While it lives, only it touches the images of the window: the render thread copies its frames and hands them over. The
 * copies look as the window needs them, because a compute queue can only move pixels, not turn or convert them.
 *
 * <p>The game counts its submissions in a timeline semaphore, which says when a copy is drawn. This class has one of its
 * own, which says when a copy is free again.
 */
final class VulkanPresenter {
	private static final Logger LOGGER = LoggerFactory.getLogger(Foreshadow.MOD_ID);
	/** Presents the GPU may still be working on: one more than the window has images. */
	private static final int IN_FLIGHT = 4;
	private static final long TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(1);
	private static final long ROOM_TIMEOUT_NANOS = TimeUnit.MILLISECONDS.toNanos(250);
	/** The end of a wait is spent watching the clock: a timer returns late. */
	private static final long SPIN_NANOS = TimeUnit.MILLISECONDS.toNanos(1);
	private static final long TRANSFER = VK13.VK_PIPELINE_STAGE_2_TRANSFER_BIT;
	private static final long ALL_COMMANDS = VK13.VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT;

	private final VulkanDevice device;
	private final WindowImages window;
	private final VulkanQueue queue;
	private final long gameCount;
	private final long presentCount;
	private final long slotNanos;
	private final VulkanCommandPool[] pools = new VulkanCommandPool[IN_FLIGHT];
	private final long[] acquired = new long[IN_FLIGHT];
	private final FrameHandover handover = new FrameHandover();
	private final Thread thread = new Thread(this::run, "foreshadow-presenter");

	private final long[] copies = new long[FrameHandover.COPIES];
	private final long[] copyMemory = new long[FrameHandover.COPIES];

	// Render thread
	private FrameHandover.Copy writing;
	private long frames;
	private long framesWithoutCopy;

	private volatile boolean stopping;
	private volatile boolean outdated;
	private volatile String failure;
	// Presenter thread; read by others only after its end
	private long presents;
	private long longestGapNanos;

	/**
	 * Render thread, while no image of the window is taken.
	 *
	 * @param gameCount the timeline semaphore in which the game counts its submissions.
	 */
	VulkanPresenter(VulkanDevice device, WindowImages window, ExtraQueue extra, long gameCount, long slotNanos) {
		this.device = device;
		this.window = window;
		this.gameCount = gameCount;
		this.slotNanos = slotNanos;
		queue = new VulkanQueue(device, extra.family(), extra.index());
		presentCount = createSemaphore(true);
		for (int i = 0; i < IN_FLIGHT; i++) {
			pools[i] = new VulkanCommandPool(device, queue);
			acquired[i] = createSemaphore(false);
		}
		for (int i = 0; i < copies.length; i++) {
			createCopy(i, device.graphicsQueue().queueFamilyIndex(), extra.family());
		}
		thread.setDaemon(true);
		// as the game's render thread: a late wake-up is a late frame
		thread.setPriority(Thread.MAX_PRIORITY);
		thread.start();
	}

	// Render thread

	/** What went wrong, or null. */
	String failure() {
		return failure;
	}

	/** Whether the window needs new images, because its size has changed for example. */
	boolean outdated() {
		return outdated;
	}

	/**
	 * In place of the game's copy into the window.
	 *
	 * @param submission the number of the submission the game is filling now.
	 */
	void copyFrame(VulkanCommandEncoder encoder, VulkanGpuTexture frame, long submission) {
		frames++;
		writing = handover.beginWrite(value -> reached(presentCount, value));
		if (writing == null) {
			framesWithoutCopy++;
			return;
		}
		VkCommandBuffer commands = encoder.allocateAndBeginTransientCommandBuffer();
		try (MemoryStack stack = MemoryStack.stackPush()) {
			long copy = copies[writing.index];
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
		writing.drawn = submission;
	}

	/** In place of the game's present, after its submission. */
	void handOver() {
		if (writing == null) {
			return;
		}
		writing = null;
		handover.handOver();
		if (!handover.awaitRoom(value -> reached(gameCount, value), () -> failure == null && !outdated,
				ROOM_TIMEOUT_NANOS)) {
			fail("no frame was shown for " + TimeUnit.NANOSECONDS.toMillis(ROOM_TIMEOUT_NANOS) + " ms");
		}
	}

	/** Ends the thread and gives the window back to the game. */
	void stop() {
		stopping = true;
		try {
			thread.join();
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
		}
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

	/** After {@link #stop()}. */
	String counts() {
		return frames + " frames drawn, " + presents + " shown, " + handover.skipped() + " skipped, "
				+ framesWithoutCopy + " without a copy, longest gap " + longestGapNanos / 1000 + " us";
	}

	// Presenter thread

	private void run() {
		SlotClock clock = new SlotClock(slotNanos);
		long last = 0;
		try (PreciseSleep sleeper = new PreciseSleep()) {
			while (!stopping && !outdated && failure == null) {
				long slot = clock.next(System.nanoTime());
				sleeper.sleep(slot - System.nanoTime() - SPIN_NANOS);
				while (System.nanoTime() < slot) {
					Thread.onSpinWait();
				}
				FrameHandover.Copy copy = handover.takeNewest(value -> reached(gameCount, value));
				try {
					if (copy != null && present(copy)) {
						long now = System.nanoTime();
						longestGapNanos = last == 0 ? 0 : Math.max(longestGapNanos, now - last);
						last = now;
					}
				} finally {
					handover.release();
				}
			}
		} catch (RuntimeException | LinkageError exception) {
			LOGGER.error(Foreshadow.LOG_PREFIX + "the presenter thread stopped", exception);
			fail(exception.toString());
		}
	}

	private void fail(String problem) {
		failure = problem;
	}

	private boolean present(FrameHandover.Copy copy) {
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
			VkPresentInfoKHR info = VkPresentInfoKHR.calloc(stack).sType$Default()
					.pWaitSemaphores(stack.longs(window.presentSemaphores()[index])).swapchainCount(1)
					.pSwapchains(stack.longs(window.swapchain())).pImageIndices(stack.ints(index));
			return usable(KHRSwapchain.vkQueuePresentKHR(queue.vkQueue(), info), "show a frame");
		}
	}

	/** Whether the window's images can still be used after this result. */
	private boolean usable(int result, String action) {
		if (result == KHRSwapchain.VK_ERROR_OUT_OF_DATE_KHR) {
			outdated = true;
			return false;
		}
		if (result == KHRSwapchain.VK_SUBOPTIMAL_KHR) {
			// this frame can still be shown; then the game makes new images
			outdated = true;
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

	// Both threads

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
