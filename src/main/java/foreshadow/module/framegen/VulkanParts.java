package foreshadow.module.framegen;

import java.util.function.Consumer;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanConst;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTexture;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VK13;
import org.lwjgl.vulkan.VkCommandBuffer;

/**
 * The captured parts with Vulkan: images that the presenter's queue may use too, which the game's own may not be. The
 * game can only draw into its own, so the GUI goes into one of those first.
 */
final class VulkanParts implements CaptureParts {
	private static final long COPY = VK13.VK_PIPELINE_STAGE_2_TRANSFER_BIT;

	private final VulkanDevice device;
	private final int width;
	private final int height;
	private final VulkanImage[] worlds = new VulkanImage[FrameHandover.COPIES];
	private final VulkanImage[] depths = new VulkanImage[FrameHandover.COPIES];
	private final VulkanImage[] guisOverBlack = new VulkanImage[FrameHandover.COPIES];
	private final VulkanImage[] guisOverWhite = new VulkanImage[FrameHandover.COPIES];
	private final RenderTarget gui;

	/**
	 * @param main the game's main target: what is captured has its formats.
	 * @param width of the window; a frame of another size is not captured.
	 * @param families of the two queues.
	 */
	VulkanParts(VulkanDevice device, RenderTarget main, int width, int height, int... families) {
		this.device = device;
		this.width = width;
		this.height = height;
		gui = new TextureTarget("Foreshadow capture", width, height, main.getColorTexture().getFormat(), null);
		int color = VulkanConst.toVk(main.getColorTexture().getFormat());
		int depth = VulkanConst.toVk(main.getDepthTexture().getFormat());
		try {
			for (int i = 0; i < FrameHandover.COPIES; i++) {
				worlds[i] = image(color, VK12.VK_IMAGE_ASPECT_COLOR_BIT, families);
				depths[i] = image(depth, VK12.VK_IMAGE_ASPECT_DEPTH_BIT, families);
				guisOverBlack[i] = image(color, VK12.VK_IMAGE_ASPECT_COLOR_BIT, families);
				guisOverWhite[i] = image(color, VK12.VK_IMAGE_ASPECT_COLOR_BIT, families);
			}
		} catch (RuntimeException exception) {
			// the graphics card's memory is full: that is no time to keep what there is
			free();
			throw exception;
		}
	}

	private VulkanImage image(int format, int aspect, int[] families) {
		return VulkanImage.create(device.vkDevice(), device.vma(), format, aspect, width, height,
				VK12.VK_IMAGE_USAGE_SAMPLED_BIT | VK12.VK_IMAGE_USAGE_TRANSFER_DST_BIT, families);
	}

	@Override
	public void keepDepth(int copy, RenderTarget main) {
		keep(main.getDepthTexture(), depths[copy]);
	}

	@Override
	public void keepWorld(int copy, RenderTarget main) {
		keep(main.getColorTexture(), worlds[copy]);
	}

	@Override
	public void keepGui(int copy, RenderTarget main, Consumer<RenderTarget> redraw) {
		FrameCapture.drawOver(0, gui, redraw);
		keep(gui.getColorTexture(), guisOverBlack[copy]);
		FrameCapture.drawOver(1, gui, redraw);
		keep(gui.getColorTexture(), guisOverWhite[copy]);
	}

	/** Copies the whole of a texture that the game has finished with for now. */
	private void keep(GpuTexture texture, VulkanImage into) {
		if (texture.getWidth(0) != width || texture.getHeight(0) != height) {
			return;
		}
		VulkanCommandEncoder encoder = device.createCommandEncoder();
		VkCommandBuffer commands = encoder.allocateAndBeginTransientCommandBuffer();
		try (MemoryStack stack = MemoryStack.stackPush()) {
			VulkanImage.barrier(stack, commands, into.image(), into.aspect(), VK12.VK_IMAGE_LAYOUT_UNDEFINED,
					VK12.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, COPY, 0, COPY, VK13.VK_ACCESS_2_TRANSFER_WRITE_BIT);
			VulkanImage.copy(stack, commands, ((VulkanGpuTexture) texture).vkImage(), VK12.VK_IMAGE_LAYOUT_GENERAL,
					into.image(), into.aspect(), width, height);
			VulkanImage.barrier(stack, commands, into.image(), into.aspect(), VK12.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
					VK12.VK_IMAGE_LAYOUT_GENERAL, COPY, VK13.VK_ACCESS_2_TRANSFER_WRITE_BIT, COPY, 0);
			// what the game draws next waits until the texture has been read
			VulkanCommandEncoder.memoryBarrier(commands, stack);
			VulkanImage.check(VK12.vkEndCommandBuffer(commands));
		}
		encoder.execute(commands);
	}

	/** @param frame the finished frame itself, as the presenter keeps it. */
	ReaimVk.Source source(int copy, VulkanImage frame) {
		return new ReaimVk.Source(frame, worlds[copy], depths[copy], guisOverBlack[copy], guisOverWhite[copy]);
	}

	@Override
	public String costs() {
		return "capture on the GPU: not measured";
	}

	/** After the presenter's queue has finished. */
	@Override
	public void free() {
		gui.destroyBuffers();
		for (VulkanImage[] images : new VulkanImage[][] { worlds, depths, guisOverBlack, guisOverWhite }) {
			VulkanImage.destroyLater(device, images);
		}
	}
}
