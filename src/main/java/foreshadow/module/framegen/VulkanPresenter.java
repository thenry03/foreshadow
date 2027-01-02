package foreshadow.module.framegen;

import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandPool;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTexture;
import com.mojang.renderpearl.backend.vulkan.VulkanQueue;
import com.mojang.renderpearl.backend.vulkan.VulkanUtils;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.KHRSwapchain;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VK13;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkCommandBufferBeginInfo;
import org.lwjgl.vulkan.VkImageBlit;
import org.lwjgl.vulkan.VkPresentInfoKHR;
import org.lwjgl.vulkan.VkSemaphoreCreateInfo;
import org.lwjgl.vulkan.VkSemaphoreTypeCreateInfo;
import org.lwjgl.vulkan.VkSemaphoreWaitInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import foreshadow.Foreshadow;
import foreshadow.mixin.FrameGenCommandEncoderAccessor;

/**
 * The presenter thread with Vulkan: a compute queue of its own. A frame with a {@link FrameCapture} is drawn as seen from
 * where the camera is by then, any other as it is. The copies look as the window needs them, because such a queue can
 * only move pixels into the window, not turn or convert them.
 *
 * <p>Its marks are counts: the game counts its submissions in a timeline semaphore, and this class its presents in
 * another one.
 */
final class VulkanPresenter extends Presenter {
	private static final Logger LOGGER = LoggerFactory.getLogger(Foreshadow.MOD_ID);
	/** Presents the GPU may still be working on. */
	private static final int IN_FLIGHT = 4;
	/** Of one frame. The game sends them all in one call, for which it has only so much stack. */
	private static final int MOST_PIECES = 64;
	private static final long TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(1);
	private static final int COLOR = VK12.VK_IMAGE_ASPECT_COLOR_BIT;
	private static final long TRANSFER = VK13.VK_PIPELINE_STAGE_2_TRANSFER_BIT;
	private static final long ALL_COMMANDS = VK13.VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT;

	private final VulkanDevice device;
	private final WindowImages window;
	private final VulkanQueue queue;
	private final long gameCount;
	private final long presentCount;
	private final VulkanCommandPool[] pools = new VulkanCommandPool[IN_FLIGHT];
	private final long[] acquired = new long[IN_FLIGHT];

	private final VulkanImage[] copies = new VulkanImage[FrameHandover.COPIES];
	/** Written by the render thread before a copy is handed over, read after; null for a frame that is shown as it is. */
	private final FrameCapture.Captured[] captured = new FrameCapture.Captured[FrameHandover.COPIES];
	/** Null if the window keeps its colours in a way the shaders can't write. */
	private final VulkanParts parts;
	private final FrameCapture capture;
	// Render thread
	/** Nobody waits for it: it only keeps the pieces apart. */
	private final long pieceCount;
	private long pieces;
	private long frames;
	/** The submission of the game that is being cut. */
	private long frame;
	private int piecesOfFrame;
	// Presenter thread; the counts are read by others only after its end
	private final SlotAim aim;
	private final VulkanTimer timer;
	/** Null after a failure. */
	private ReaimVk reaimVk;
	private long presents;
	private long aimed;

	/**
	 * Render thread, while no image of the window is taken.
	 *
	 * @param gameCount the timeline semaphore in which the game counts its submissions.
	 * @param main the game's main target.
	 * @param gameContexts what the graphics card does for the game, or null if that is not known here.
	 */
	VulkanPresenter(VulkanDevice device, WindowImages window, ExtraQueue extra, long gameCount, long slotNanos,
			CameraPath path, RenderTarget main, GpuContexts gameContexts) {
		super(slotNanos, FrameGenSwitch.FOLLOWS_SHADOW_CACHE);
		lower(gameContexts);
		this.device = device;
		this.window = window;
		this.gameCount = gameCount;
		aim = new SlotAim(path, slotNanos);
		queue = new VulkanQueue(device, extra.family(), extra.index());
		presentCount = createSemaphore(true);
		pieceCount = createSemaphore(true);
		for (int i = 0; i < IN_FLIGHT; i++) {
			pools[i] = new VulkanCommandPool(device, queue);
			acquired[i] = createSemaphore(false);
		}
		timer = new VulkanTimer(device.vkDevice(), IN_FLIGHT);
		// both queues may use them without handing them over
		int[] families = { device.graphicsQueue().queueFamilyIndex(), extra.family() };
		boolean writable = isBgra(window.format()) || window.format() == VK12.VK_FORMAT_R8G8B8A8_UNORM;
		if (!writable) {
			LOGGER.warn(Foreshadow.LOG_PREFIX + "frame generation: frames can't be aimed in a window of Vulkan format {}, so"
					+ " all are shown as they are", window.format());
		}
		try {
			for (int i = 0; i < copies.length; i++) {
				copies[i] = VulkanImage.create(device.vkDevice(), device.vma(), window.format(), COLOR, window.width(),
						window.height(), VK12.VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK12.VK_IMAGE_USAGE_TRANSFER_DST_BIT
								| VK12.VK_IMAGE_USAGE_SAMPLED_BIT, families);
			}
			parts = writable ? new VulkanParts(device, main, window.width(), window.height(), families) : null;
		} catch (RuntimeException exception) {
			// the graphics card's memory is full: that is no time to keep what there is
			VulkanImage.destroyLater(device, copies);
			throw exception;
		}
		capture = writable ? new FrameCapture(path, this::reserveCopy, parts) : null;
	}

	private static boolean isBgra(int format) {
		return format == VK12.VK_FORMAT_B8G8R8A8_UNORM;
	}

	// Render thread

	/** Null if no frame can be aimed. */
	FrameCapture capture() {
		return capture;
	}

	/**
	 * Ends a piece of the game's frame. Windows lets others use the GPU only between two pieces, and even showing a picture
	 * needs it, so a frame in one piece would hold up the pictures until its end. The order of the game's work stays.
	 */
	void cut(VulkanCommandEncoder encoder) {
		FrameGenCommandEncoderAccessor game = (FrameGenCommandEncoderAccessor) encoder;
		if (game.foreshadow$currentSubmitIndex() != frame) {
			frame = game.foreshadow$currentSubmitIndex();
			frames++;
			piecesOfFrame = 0;
		}
		if (failure() != null || piecesOfFrame == MOST_PIECES) {
			return;
		}
		piecesOfFrame++;
		try {
			// not signalSemaphore of the encoder: Iris would carry out the clears it is holding back for the next pass
			game.foreshadow$endCommandBuffer();
			game.foreshadow$submission().signalSemaphore(pieceCount, ++pieces, ALL_COMMANDS);
		} catch (RuntimeException exception) {
			fail("a frame could not be cut into pieces: " + exception);
		}
	}

	@Override
	String counts() {
		return super.counts() + "; " + (frames == 0 ? 0 : pieces / frames) + " pieces per frame; " + aimed + " aimed, "
				+ (presents - aimed) + " plain; drawn in " + String.format(Locale.ROOT, "%.3f", timer.meanMillis())
				+ " ms on the GPU" + (capture == null ? "" : "; " + capture.costs());
	}

	@Override
	protected void copy(CommandEncoderBackend backend, GpuTexture texture, FrameHandover.Copy into) {
		VulkanCommandEncoder encoder = (VulkanCommandEncoder) backend;
		VulkanGpuTexture frame = (VulkanGpuTexture) texture;
		VkCommandBuffer commands = encoder.allocateAndBeginTransientCommandBuffer();
		try (MemoryStack stack = MemoryStack.stackPush()) {
			long copy = copies[into.index].image();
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
			layout(stack, commands, copy, VK12.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK12.VK_IMAGE_LAYOUT_GENERAL,
					VK13.VK_ACCESS_2_TRANSFER_WRITE_BIT, 0);
			// what the game draws next waits until the frame has been read
			VulkanCommandEncoder.memoryBarrier(commands, stack);
			VulkanImage.check(VK12.vkEndCommandBuffer(commands));
		}
		encoder.execute(commands);
		captured[into.index] = capture == null ? null : capture.finish(into.index);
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
		device.createCommandEncoder().queueForDestroy(
				() -> VK12.vkDestroySemaphore(device.vkDevice(), pieceCount, null));
		timer.free();
		if (reaimVk != null) {
			reaimVk.free();
		}
		VulkanImage.destroyLater(device, copies);
		if (capture != null) {
			capture.free();
		}
	}

	// Presenter thread

	@Override
	protected void attach() {
		if (parts == null) {
			return;
		}
		try {
			List<ReaimVk.Source> sources = IntStream.range(0, copies.length).mapToObj(i -> parts.source(i, copies[i]))
					.toList();
			reaimVk = new ReaimVk(device.vkDevice(), device.vma(), queue.queueFamilyIndex(), window.width(),
					window.height(), isBgra(window.format()), sources);
		} catch (RuntimeException | LinkageError exception) {
			LOGGER.error(Foreshadow.LOG_PREFIX + "frame generation: frames can't be aimed, so all are shown as they are",
					exception);
		}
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
			record(stack, commands, turn, copy.index, aimOf(copy.index, slotStart, first), window.images()[index]);
			try (VulkanQueue.Submission submission = queue.beginSubmit()) {
				submission.waitSemaphore(acquired[turn], 0, TRANSFER);
				// passed already, but only this makes the GPU see what the other queue wrote
				submission.waitSemaphore(gameCount, copy.drawn, ALL_COMMANDS);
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

	/** @return null if that frame must be shown as it is. */
	private Reaim aimOf(int copy, long slotStart, boolean first) {
		FrameCapture.Captured frame = captured[copy];
		return reaimVk == null || frame == null || frame.width() != window.width() || frame.height() != window.height()
				? null : aim.aim(frame.pose(), slotStart, first);
	}

	private void record(MemoryStack stack, VkCommandBuffer commands, int turn, int copy, Reaim reaim, long into) {
		VulkanImage.check(VK12.vkBeginCommandBuffer(commands, VkCommandBufferBeginInfo.calloc(stack).sType$Default()
				.flags(VK12.VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT)));
		timer.begin(stack, commands, turn);
		long from = copies[copy].image();
		int fromLayout = VK12.VK_IMAGE_LAYOUT_GENERAL;
		if (reaim != null) {
			reaimVk.record(stack, commands, copy, captured[copy].number(), captured[copy].gui(), reaim);
			from = reaimVk.picture();
			fromLayout = VK12.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
			aimed++;
		}
		// from the stage at which the submission waits for the image
		layout(stack, commands, into, VK12.VK_IMAGE_LAYOUT_UNDEFINED, VK12.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 0,
				VK13.VK_ACCESS_2_TRANSFER_WRITE_BIT);
		VulkanImage.copy(stack, commands, from, fromLayout, into, COLOR, window.width(), window.height());
		layout(stack, commands, into, VK12.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
				KHRSwapchain.VK_IMAGE_LAYOUT_PRESENT_SRC_KHR, VK13.VK_ACCESS_2_TRANSFER_WRITE_BIT, 0);
		timer.end(commands, turn);
		VulkanImage.check(VK12.vkEndCommandBuffer(commands));
	}

	private static void layout(MemoryStack stack, VkCommandBuffer commands, long image, int before, int after,
			long written, long used) {
		VulkanImage.barrier(stack, commands, image, COLOR, before, after, TRANSFER, written, TRANSFER, used);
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
			VulkanImage.check(VK12.vkGetSemaphoreCounterValue(device.vkDevice(), semaphore, count));
			return count.get(0) >= number;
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
			VulkanImage.check(VK12.vkCreateSemaphore(device.vkDevice(), info, null, handle));
			return handle.get(0);
		}
	}
}
