package foreshadow.module.framegen;

import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.List;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.shaderc.Shaderc;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VK13;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkComputePipelineCreateInfo;
import org.lwjgl.vulkan.VkDescriptorImageInfo;
import org.lwjgl.vulkan.VkDescriptorPoolCreateInfo;
import org.lwjgl.vulkan.VkDescriptorPoolSize;
import org.lwjgl.vulkan.VkDescriptorSetAllocateInfo;
import org.lwjgl.vulkan.VkDescriptorSetLayoutBinding;
import org.lwjgl.vulkan.VkDescriptorSetLayoutCreateInfo;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkPipelineLayoutCreateInfo;
import org.lwjgl.vulkan.VkPushConstantRange;
import org.lwjgl.vulkan.VkSamplerCreateInfo;
import org.lwjgl.vulkan.VkShaderModuleCreateInfo;
import org.lwjgl.vulkan.VkWriteDescriptorSet;

/**
 * Draws a captured frame as seen from another pose, as {@link ReaimGl} does and with the same shader core, but with
 * compute shaders: the presenter's queue can't do anything else. One thread, and one queue in the order of recording.
 */
final class ReaimVk {
	/** What is drawn from: {@code shaders/reaim.comp}. All are in the general layout and have the size of the window. */
	record Source(VulkanImage frame, VulkanImage world, VulkanImage depth, VulkanImage guiBlack, VulkanImage guiWhite) {
	}

	/** The three shaders, in this order. */
	enum Step {
		NEAREST("nearest.glsl"), AROUND("around.glsl"), PICTURE("reaim.glsl");

		private final String core;

		Step(String core) {
			this.core = core;
		}
	}

	private static final int GROUP = 8;
	/** Of the shader's bindings, the first ones are read between their pixels, and after the sampled ones come the written. */
	private static final int FILTERED = 2;
	private static final int SAMPLED = 7;
	private static final int BINDINGS = 10;
	/** The block {@code Aim} of the shader: three columns of four floats, then the rest. */
	private static final int AIM_BYTES = 72;
	private static final int COLUMNS = 3;
	private static final long COMPUTE = VK13.VK_PIPELINE_STAGE_2_COMPUTE_SHADER_BIT;
	private static final long COMPUTE_OR_COPY = COMPUTE | VK13.VK_PIPELINE_STAGE_2_TRANSFER_BIT;
	private static final long WRITTEN = VK13.VK_ACCESS_2_SHADER_WRITE_BIT;
	private static final long READ = VK13.VK_ACCESS_2_SHADER_READ_BIT;

	private final VkDevice device;
	private final long vma;
	private final int width;
	private final int height;
	private final VulkanImage nearest;
	private final VulkanImage around;
	private final VulkanImage picture;
	private final long[] samplers = new long[2];
	private final long setLayout;
	private final long pool;
	private final long[] sets;
	private final long layout;
	private final long[] pipelines = new long[Step.values().length];
	/** The captured frame the tiles belong to. */
	private long tiledFrame = -1;

	/**
	 * @param family of the queue that will draw.
	 * @param bgra whether the picture is for a window that keeps its colours in that order.
	 * @param sources what there is to draw from, by the index used in {@link #record}.
	 */
	ReaimVk(VkDevice device, long vma, int family, int width, int height, boolean bgra, List<Source> sources) {
		this.device = device;
		this.vma = vma;
		this.width = width;
		this.height = height;
		int tile = VK12.VK_IMAGE_USAGE_STORAGE_BIT | VK12.VK_IMAGE_USAGE_SAMPLED_BIT;
		nearest = image(VK12.VK_FORMAT_R16G16B16A16_SFLOAT, ReaimShaders.tiles(width), ReaimShaders.tiles(height), tile,
				family);
		around = image(VK12.VK_FORMAT_R16G16B16A16_SFLOAT, ReaimShaders.tiles(width), ReaimShaders.tiles(height), tile,
				family);
		picture = image(VK12.VK_FORMAT_R8G8B8A8_UNORM, width, height,
				VK12.VK_IMAGE_USAGE_STORAGE_BIT | VK12.VK_IMAGE_USAGE_TRANSFER_SRC_BIT, family);
		try (MemoryStack stack = MemoryStack.stackPush()) {
			samplers[0] = sampler(stack, VK12.VK_FILTER_LINEAR);
			samplers[1] = sampler(stack, VK12.VK_FILTER_NEAREST);
			VkDescriptorSetLayoutBinding.Buffer bindings = VkDescriptorSetLayoutBinding.calloc(BINDINGS, stack);
			for (int i = 0; i < BINDINGS; i++) {
				bindings.get(i).binding(i).descriptorType(type(i)).descriptorCount(1)
						.stageFlags(VK12.VK_SHADER_STAGE_COMPUTE_BIT);
			}
			LongBuffer made = stack.callocLong(1);
			VulkanImage.check(VK12.vkCreateDescriptorSetLayout(device,
					VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default().pBindings(bindings), null, made));
			setLayout = made.get(0);
			VkPushConstantRange.Buffer aim = VkPushConstantRange.calloc(1, stack)
					.stageFlags(VK12.VK_SHADER_STAGE_COMPUTE_BIT).size(AIM_BYTES);
			VulkanImage.check(VK12.vkCreatePipelineLayout(device, VkPipelineLayoutCreateInfo.calloc(stack).sType$Default()
					.pSetLayouts(stack.longs(setLayout)).pPushConstantRanges(aim), null, made));
			layout = made.get(0);
			VkDescriptorPoolSize.Buffer sizes = VkDescriptorPoolSize.calloc(2, stack);
			sizes.get(0).type(type(0)).descriptorCount(SAMPLED * sources.size());
			sizes.get(1).type(type(SAMPLED)).descriptorCount((BINDINGS - SAMPLED) * sources.size());
			VulkanImage.check(VK12.vkCreateDescriptorPool(device, VkDescriptorPoolCreateInfo.calloc(stack).sType$Default()
					.maxSets(sources.size()).pPoolSizes(sizes), null, made));
			pool = made.get(0);
		}
		sets = sources.stream().mapToLong(this::set).toArray();
		for (Step step : Step.values()) {
			pipelines[step.ordinal()] = pipeline(step, bgra);
		}
	}

	private VulkanImage image(int format, int columns, int rows, int usage, int family) {
		return VulkanImage.create(device, vma, format, VK12.VK_IMAGE_ASPECT_COLOR_BIT, columns, rows, usage, family);
	}

	private static int type(int binding) {
		return binding < SAMPLED ? VK12.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER : VK12.VK_DESCRIPTOR_TYPE_STORAGE_IMAGE;
	}

	private long sampler(MemoryStack stack, int filter) {
		// the filter reaches a little beyond the edge of the captured frame: its last row or column goes on there
		VkSamplerCreateInfo info = VkSamplerCreateInfo.calloc(stack).sType$Default().magFilter(filter).minFilter(filter)
				.addressModeU(VK12.VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
				.addressModeV(VK12.VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
				.addressModeW(VK12.VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE);
		LongBuffer made = stack.callocLong(1);
		VulkanImage.check(VK12.vkCreateSampler(device, info, null, made));
		return made.get(0);
	}

	private long set(Source source) {
		List<VulkanImage> images = new ArrayList<>(List.of(source.frame, source.world, source.depth, source.guiBlack,
				source.guiWhite, nearest, around, nearest, around, picture));
		try (MemoryStack stack = MemoryStack.stackPush()) {
			LongBuffer made = stack.callocLong(1);
			VulkanImage.check(VK12.vkAllocateDescriptorSets(device, VkDescriptorSetAllocateInfo.calloc(stack)
					.sType$Default().descriptorPool(pool).pSetLayouts(stack.longs(setLayout)), made));
			VkWriteDescriptorSet.Buffer writes = VkWriteDescriptorSet.calloc(BINDINGS, stack);
			for (int i = 0; i < BINDINGS; i++) {
				VkDescriptorImageInfo.Buffer image = VkDescriptorImageInfo.calloc(1, stack).sampler(samplers[i < FILTERED ? 0 : 1])
						.imageView(images.get(i).view()).imageLayout(VK12.VK_IMAGE_LAYOUT_GENERAL);
				writes.get(i).sType$Default().dstSet(made.get(0)).dstBinding(i).descriptorCount(1).descriptorType(type(i))
						.pImageInfo(image);
			}
			VK12.vkUpdateDescriptorSets(device, writes, null);
			return made.get(0);
		}
	}

	private long pipeline(Step step, boolean bgra) {
		ByteBuffer code = compile(step, bgra);
		try (MemoryStack stack = MemoryStack.stackPush()) {
			LongBuffer made = stack.callocLong(1);
			VulkanImage.check(VK12.vkCreateShaderModule(device,
					VkShaderModuleCreateInfo.calloc(stack).sType$Default().pCode(code), null, made));
			long module = made.get(0);
			VkComputePipelineCreateInfo.Buffer info = VkComputePipelineCreateInfo.calloc(1, stack).sType$Default()
					.layout(layout);
			info.stage().sType$Default().stage(VK12.VK_SHADER_STAGE_COMPUTE_BIT).module(module).pName(stack.ASCII("main"));
			int result = VK12.vkCreateComputePipelines(device, VK12.VK_NULL_HANDLE, info, null, made);
			VK12.vkDestroyShaderModule(device, module, null);
			VulkanImage.check(result);
			return made.get(0);
		} finally {
			MemoryUtil.memFree(code);
		}
	}

	/** @return the SPIR-V of a step, to be freed with {@code memFree}. */
	static ByteBuffer compile(Step step, boolean bgra) {
		String front = ReaimShaders.source("reaim.comp");
		return compile(step.core, (bgra ? ReaimShaders.withConstants(front, step.name(), "BGRA")
				: ReaimShaders.withConstants(front, step.name())) + ReaimShaders.source(step.core));
	}

	static ByteBuffer compile(String name, String source) {
		long compiler = Shaderc.shaderc_compiler_initialize();
		long options = Shaderc.shaderc_compile_options_initialize();
		Shaderc.shaderc_compile_options_set_optimization_level(options, Shaderc.shaderc_optimization_level_performance);
		long result = Shaderc.shaderc_compile_into_spv(compiler, source, Shaderc.shaderc_compute_shader, name, "main",
				options);
		try {
			if (Shaderc.shaderc_result_get_compilation_status(result) != Shaderc.shaderc_compilation_status_success) {
				throw new IllegalStateException(name + " does not compile: "
						+ Shaderc.shaderc_result_get_error_message(result));
			}
			ByteBuffer code = Shaderc.shaderc_result_get_bytes(result);
			ByteBuffer kept = MemoryUtil.memAlloc(code.remaining());
			MemoryUtil.memCopy(code, kept);
			return kept;
		} finally {
			Shaderc.shaderc_result_release(result);
			Shaderc.shaderc_compile_options_release(options);
			Shaderc.shaderc_compiler_release(compiler);
		}
	}

	/**
	 * Records the drawing of {@link #picture()}. What it draws from must be there when the commands run.
	 *
	 * @param source its index.
	 * @param frame number of the captured frame, never the same for another content of the images.
	 * @param gui whether the GUI was captured; without it the frame has none.
	 */
	void record(MemoryStack stack, VkCommandBuffer commands, int source, long frame, boolean gui, Reaim reaim) {
		VK12.vkCmdBindDescriptorSets(commands, VK12.VK_PIPELINE_BIND_POINT_COMPUTE, layout, 0, stack.longs(sets[source]),
				null);
		VK12.vkCmdPushConstants(commands, layout, VK12.VK_SHADER_STAGE_COMPUTE_BIT, 0, aim(stack, gui, reaim));
		if (frame != tiledFrame) {
			tiledFrame = frame;
			tiles(stack, commands, nearest, Step.NEAREST);
			tiles(stack, commands, around, Step.AROUND);
		}
		// the picture before may still be on its way to the window
		VulkanImage.barrier(stack, commands, picture.image(), picture.aspect(), VK12.VK_IMAGE_LAYOUT_UNDEFINED,
				VK12.VK_IMAGE_LAYOUT_GENERAL, COMPUTE_OR_COPY, 0, COMPUTE, WRITTEN);
		dispatch(commands, Step.PICTURE, width, height);
		VulkanImage.barrier(stack, commands, picture.image(), picture.aspect(), VK12.VK_IMAGE_LAYOUT_GENERAL,
				VK12.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, COMPUTE, WRITTEN, VK13.VK_PIPELINE_STAGE_2_TRANSFER_BIT,
				VK13.VK_ACCESS_2_TRANSFER_READ_BIT);
	}

	private void tiles(MemoryStack stack, VkCommandBuffer commands, VulkanImage into, Step step) {
		VulkanImage.barrier(stack, commands, into.image(), into.aspect(), VK12.VK_IMAGE_LAYOUT_UNDEFINED,
				VK12.VK_IMAGE_LAYOUT_GENERAL, COMPUTE, 0, COMPUTE, WRITTEN);
		dispatch(commands, step, ReaimShaders.tiles(width), ReaimShaders.tiles(height));
		VulkanImage.barrier(stack, commands, into.image(), into.aspect(), VK12.VK_IMAGE_LAYOUT_GENERAL,
				VK12.VK_IMAGE_LAYOUT_GENERAL, COMPUTE, WRITTEN, COMPUTE, READ);
	}

	private void dispatch(VkCommandBuffer commands, Step step, int columns, int rows) {
		VK12.vkCmdBindPipeline(commands, VK12.VK_PIPELINE_BIND_POINT_COMPUTE, pipelines[step.ordinal()]);
		VK12.vkCmdDispatch(commands, (columns + GROUP - 1) / GROUP, (rows + GROUP - 1) / GROUP, 1);
	}

	private static ByteBuffer aim(MemoryStack stack, boolean gui, Reaim reaim) {
		ByteBuffer aim = stack.calloc(AIM_BYTES);
		for (int column = 0; column < COLUMNS; column++) {
			for (int row = 0; row < COLUMNS; row++) {
				aim.putFloat((column * 4 + row) * Float.BYTES, reaim.homography()[column * COLUMNS + row]);
			}
		}
		aim.position(COLUMNS * 4 * Float.BYTES);
		aim.putFloat(reaim.translation()[0]).putFloat(reaim.translation()[1]).putFloat(reaim.translation()[2]);
		aim.putInt(gui ? 1 : 0).putFloat(reaim.depthOffset()).putFloat(reaim.depthScale());
		return aim.flip();
	}

	/** RGBA with 8 bits or the window's order of them, top row first, in the layout for copying from it. */
	long picture() {
		return picture.image();
	}

	/** When the queue has finished all of it. */
	void free() {
		for (long pipeline : pipelines) {
			VK12.vkDestroyPipeline(device, pipeline, null);
		}
		VK12.vkDestroyPipelineLayout(device, layout, null);
		VK12.vkDestroyDescriptorPool(device, pool, null);
		VK12.vkDestroyDescriptorSetLayout(device, setLayout, null);
		for (long sampler : samplers) {
			VK12.vkDestroySampler(device, sampler, null);
		}
		for (VulkanImage image : List.of(nearest, around, picture)) {
			image.destroy(device, vma);
		}
	}
}
