package foreshadow.module.framegen;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.List;
import java.util.function.Consumer;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.vma.Vma;
import org.lwjgl.util.vma.VmaAllocationCreateInfo;
import org.lwjgl.util.vma.VmaAllocationInfo;
import org.lwjgl.util.vma.VmaAllocatorCreateInfo;
import org.lwjgl.util.vma.VmaVulkanFunctions;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VK13;
import org.lwjgl.vulkan.VkApplicationInfo;
import org.lwjgl.vulkan.VkBufferCreateInfo;
import org.lwjgl.vulkan.VkBufferImageCopy;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkCommandBufferAllocateInfo;
import org.lwjgl.vulkan.VkCommandBufferBeginInfo;
import org.lwjgl.vulkan.VkCommandPoolCreateInfo;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkDeviceCreateInfo;
import org.lwjgl.vulkan.VkDeviceQueueCreateInfo;
import org.lwjgl.vulkan.VkInstance;
import org.lwjgl.vulkan.VkInstanceCreateInfo;
import org.lwjgl.vulkan.VkPhysicalDevice;
import org.lwjgl.vulkan.VkPhysicalDeviceProperties;
import org.lwjgl.vulkan.VkPhysicalDeviceSynchronization2Features;
import org.lwjgl.vulkan.VkQueue;
import org.lwjgl.vulkan.VkSubmitInfo;

/**
 * Draws with {@link ReaimVk} what {@link ReaimWindowCheck} draws with OpenGL, from the same pictures, without a window. On
 * the first queue family, because only one that can draw may fill a depth image from memory.
 */
final class ReaimVulkanTwin {
	private static final int PICTURES = 5;
	private static final int DEPTH = 2;
	private static final int PIXEL_BYTES = 4;
	private static final int TIMED = 100;
	private static final long ALL = VK13.VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT;
	private static final long ANY = VK13.VK_ACCESS_2_MEMORY_READ_BIT | VK13.VK_ACCESS_2_MEMORY_WRITE_BIT;

	private final int width;
	private final int height;
	private final VkDevice device;
	private final VkQueue queue;
	private final VkCommandBuffer commands;
	private final VulkanImage[] images = new VulkanImage[PICTURES];
	private final long buffer;
	private final long mapped;
	private final ReaimVk reaimVk;
	private final VulkanTimer again;
	private final VulkanTimer asNew;
	private long frames;
	final String card;

	/** @param renderer the OpenGL name of the graphics card that is wanted. */
	ReaimVulkanTwin(String renderer, int width, int height, boolean bgra) {
		this.width = width;
		this.height = height;
		try (MemoryStack stack = MemoryStack.stackPush()) {
			VkInstanceCreateInfo made = VkInstanceCreateInfo.calloc(stack).sType$Default().pApplicationInfo(
					VkApplicationInfo.calloc(stack).sType$Default().apiVersion(VK13.VK_API_VERSION_1_3));
			PointerBuffer pointer = stack.callocPointer(1);
			VulkanImage.check(VK12.vkCreateInstance(made, null, pointer));
			VkInstance instance = new VkInstance(pointer.get(0), made);
			IntBuffer count = stack.callocInt(1);
			VulkanImage.check(VK12.vkEnumeratePhysicalDevices(instance, count, null));
			PointerBuffer cards = stack.callocPointer(count.get(0));
			VulkanImage.check(VK12.vkEnumeratePhysicalDevices(instance, count, cards));
			VkPhysicalDevice chosen = null;
			String name = "";
			for (int i = 0; i < cards.capacity(); i++) {
				VkPhysicalDevice one = new VkPhysicalDevice(cards.get(i), instance);
				VkPhysicalDeviceProperties properties = VkPhysicalDeviceProperties.calloc(stack);
				VK12.vkGetPhysicalDeviceProperties(one, properties);
				String maker = properties.deviceNameString().split("[ (]")[0];
				if (chosen == null || renderer.startsWith(maker)) {
					chosen = one;
					name = properties.deviceNameString();
				}
			}
			card = name;
			VkDeviceCreateInfo info = VkDeviceCreateInfo.calloc(stack).sType$Default()
					.pNext(VkPhysicalDeviceSynchronization2Features.calloc(stack).sType$Default().synchronization2(true))
					.pQueueCreateInfos(VkDeviceQueueCreateInfo.calloc(1, stack).sType$Default()
							.pQueuePriorities(stack.floats(1)))
					.ppEnabledExtensionNames(stack.pointers(stack.ASCII("VK_KHR_synchronization2")));
			VulkanImage.check(VK12.vkCreateDevice(chosen, info, null, pointer));
			device = new VkDevice(pointer.get(0), chosen, info);
			VK12.vkGetDeviceQueue(device, 0, 0, pointer);
			queue = new VkQueue(pointer.get(0), device);
			LongBuffer handle = stack.callocLong(1);
			VulkanImage.check(VK12.vkCreateCommandPool(device, VkCommandPoolCreateInfo.calloc(stack).sType$Default()
					.flags(VK12.VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT), null, handle));
			VulkanImage.check(VK12.vkAllocateCommandBuffers(device, VkCommandBufferAllocateInfo.calloc(stack)
					.sType$Default().commandPool(handle.get(0)).commandBufferCount(1), pointer));
			commands = new VkCommandBuffer(pointer.get(0), device);
			VulkanImage.check(Vma.vmaCreateAllocator(VmaAllocatorCreateInfo.calloc(stack).instance(instance)
					.physicalDevice(chosen).device(device).vulkanApiVersion(VK13.VK_API_VERSION_1_3)
					.pVulkanFunctions(VmaVulkanFunctions.calloc(stack).set(instance, device)), pointer));
			long vma = pointer.get(0);
			VmaAllocationInfo memory = VmaAllocationInfo.calloc(stack);
			VulkanImage.check(Vma.vmaCreateBuffer(vma, VkBufferCreateInfo.calloc(stack).sType$Default()
					.size((long) width * height * PIXEL_BYTES * PICTURES)
					.usage(VK12.VK_BUFFER_USAGE_TRANSFER_SRC_BIT | VK12.VK_BUFFER_USAGE_TRANSFER_DST_BIT),
					VmaAllocationCreateInfo.calloc(stack).usage(Vma.VMA_MEMORY_USAGE_AUTO_PREFER_HOST)
							.requiredFlags(VK12.VK_MEMORY_PROPERTY_HOST_COHERENT_BIT)
							.flags(Vma.VMA_ALLOCATION_CREATE_MAPPED_BIT
									| Vma.VMA_ALLOCATION_CREATE_HOST_ACCESS_RANDOM_BIT),
					handle, pointer, memory));
			buffer = handle.get(0);
			mapped = memory.pMappedData();
			for (int i = 0; i < PICTURES; i++) {
				int format = i == DEPTH ? VK12.VK_FORMAT_D32_SFLOAT
						: i == 0 && bgra ? VK12.VK_FORMAT_B8G8R8A8_UNORM : VK12.VK_FORMAT_R8G8B8A8_UNORM;
				images[i] = VulkanImage.create(device, vma, format,
						i == DEPTH ? VK12.VK_IMAGE_ASPECT_DEPTH_BIT : VK12.VK_IMAGE_ASPECT_COLOR_BIT, width, height,
						VK12.VK_IMAGE_USAGE_SAMPLED_BIT | VK12.VK_IMAGE_USAGE_TRANSFER_DST_BIT, 0);
			}
			reaimVk = new ReaimVk(device, vma, 0, width, height, bgra,
					List.of(new ReaimVk.Source(images[0], images[1], images[2], images[3], images[4])));
			again = new VulkanTimer(device, 1);
			asNew = new VulkanTimer(device, 1);
		}
	}

	/**
	 * @param sources frame, world, depth, GUI over black and over white, each as OpenGL reads them: bottom row first. The
	 * frame is turned upside down and into the window's order of colours here, as the game's queue does it.
	 * @return the picture, as OpenGL would read it.
	 */
	byte[] draw(List<byte[]> sources, boolean bgra, Reaim reaim) {
		ByteBuffer memory = MemoryUtil.memByteBuffer(mapped, width * height * PIXEL_BYTES * PICTURES);
		for (int i = 0; i < PICTURES; i++) {
			memory.put(i * width * height * PIXEL_BYTES, i == 0 ? forWindow(sources.get(0), bgra) : sources.get(i));
		}
		run(stack -> {
			for (int i = 0; i < PICTURES; i++) {
				VulkanImage image = images[i];
				VulkanImage.barrier(stack, commands, image.image(), image.aspect(), VK12.VK_IMAGE_LAYOUT_UNDEFINED,
						VK12.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, ALL, ANY, ALL, ANY);
				VK12.vkCmdCopyBufferToImage(commands, buffer, image.image(), VK12.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
						whole(stack, i, image.aspect()));
				VulkanImage.barrier(stack, commands, image.image(), image.aspect(),
						VK12.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK12.VK_IMAGE_LAYOUT_GENERAL, ALL, ANY, ALL, ANY);
			}
		});
		long frame = frames++;
		for (int i = 0; i < TIMED; i++) {
			long next = frames++;
			run(stack -> timed(asNew, stack, next, reaim));
			run(stack -> timed(again, stack, next, reaim));
		}
		run(stack -> {
			reaimVk.record(stack, commands, 0, frame, true, reaim);
			VK12.vkCmdCopyImageToBuffer(commands, reaimVk.picture(), VK12.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, buffer,
					whole(stack, 0, VK12.VK_IMAGE_ASPECT_COLOR_BIT));
		});
		byte[] picture = new byte[width * height * PIXEL_BYTES];
		memory.get(0, picture);
		return forWindow(picture, bgra);
	}

	private void timed(VulkanTimer timer, MemoryStack stack, long frame, Reaim reaim) {
		timer.begin(stack, commands, 0);
		reaimVk.record(stack, commands, 0, frame, true, reaim);
		timer.end(commands, 0);
	}

	double againMillis() {
		return again.meanMillis();
	}

	double asNewMillis() {
		return asNew.meanMillis();
	}

	/** Turns a picture upside down and swaps red and blue if need be; done twice it is as before. */
	private byte[] forWindow(byte[] picture, boolean bgra) {
		byte[] turned = new byte[picture.length];
		int row = width * PIXEL_BYTES;
		for (int y = 0; y < height; y++) {
			System.arraycopy(picture, y * row, turned, (height - 1 - y) * row, row);
		}
		for (int at = 0; bgra && at < turned.length; at += PIXEL_BYTES) {
			byte red = turned[at];
			turned[at] = turned[at + 2];
			turned[at + 2] = red;
		}
		return turned;
	}

	private VkBufferImageCopy.Buffer whole(MemoryStack stack, int index, int aspect) {
		VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack)
				.bufferOffset((long) index * width * height * PIXEL_BYTES);
		region.imageSubresource().aspectMask(aspect).layerCount(1);
		region.imageExtent().set(width, height, 1);
		return region;
	}

	private void run(Consumer<MemoryStack> record) {
		try (MemoryStack stack = MemoryStack.stackPush()) {
			VulkanImage.check(VK12.vkBeginCommandBuffer(commands, VkCommandBufferBeginInfo.calloc(stack).sType$Default()));
			record.accept(stack);
			VulkanImage.check(VK12.vkEndCommandBuffer(commands));
			VulkanImage.check(VK12.vkQueueSubmit(queue, VkSubmitInfo.calloc(stack).sType$Default()
					.pCommandBuffers(stack.pointers(commands)), VK12.VK_NULL_HANDLE));
			VulkanImage.check(VK12.vkQueueWaitIdle(queue));
		}
	}
}
