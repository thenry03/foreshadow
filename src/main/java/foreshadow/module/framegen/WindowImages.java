package foreshadow.module.framegen;

/**
 * The images of the game's window, as Minecraft made them.
 *
 * @param format the Vulkan format of the images.
 * @param presentSemaphores one per image.
 */
public record WindowImages(long swapchain, int format, long[] images, long[] presentSemaphores, int width, int height) {
}
