package foreshadow.module.framegen;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.util.function.LongFunction;

import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanPhysicalDevice;
import it.unimi.dsi.fastutil.ints.Int2IntMap;
import it.unimi.dsi.fastutil.ints.IntIntPair;
import net.fabricmc.loader.api.FabricLoader;
import net.irisshaders.iris.Iris;
import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.sdl.SDLVulkan;
import org.lwjgl.sdl.SDL_DisplayMode;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkQueueFamilyProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import foreshadow.Foreshadow;
import foreshadow.audit.Hook;
import foreshadow.audit.HookCatalog;
import foreshadow.module.Module;
import foreshadow.module.shadowcache.ShadowCacheModule;

/**
 * Experiment, not a feature yet: shows the last frame again between the real ones, with OpenGL as seen from where the
 * camera is by then, to see how evenly that can be done and what it costs. In a world it follows the switch of the shadow
 * cache, so that the benchmark can turn it on and off, and the log has the counts. Only if the file {@value #SWITCH_FILE}
 * is in the config folder.
 */
public final class FrameGenModule extends Module {
	public static final String ID = "frameGen";
	private static final String SWITCH_FILE = "foreshadow-frame-generation-experiment";
	public static final boolean REQUESTED = Files
			.exists(FabricLoader.getInstance().getConfigDir().resolve(SWITCH_FILE));
	public static final FrameGenModule INSTANCE = new FrameGenModule();

	private static final Logger LOGGER = LoggerFactory.getLogger(Foreshadow.MOD_ID);

	private final CameraPath path = new CameraPath();
	private ExtraQueue queue;
	private Presenter presenter;
	private FrameCapture capture;
	private long presenterStart;

	private FrameGenModule() {
		super(ID, "Frame generation", HookCatalog.FRAME_GEN);
	}

	// While the game starts: the module is not active yet

	/** One queue more than the game asks for, if the graphics card has it. */
	public Int2IntMap withExtraQueue(Int2IntMap asked, VulkanPhysicalDevice card) {
		IntIntPair compute = card.computeQueueFamilyAndIndex();
		// without one of its own, compute work would wait for the game's drawing
		if (compute == null || compute.leftInt() == card.graphicsQueueFamilyAndIndex().leftInt()
				|| !SDLVulkan.SDL_Vulkan_GetPresentationSupport(card.vkPhysicalDevice().getInstance(),
						card.vkPhysicalDevice(), compute.leftInt())) {
			return asked;
		}
		int available;
		try (MemoryStack stack = MemoryStack.stackPush()) {
			IntBuffer count = stack.callocInt(1);
			VK12.vkGetPhysicalDeviceQueueFamilyProperties(card.vkPhysicalDevice(), count, null);
			VkQueueFamilyProperties.Buffer families = VkQueueFamilyProperties.calloc(count.get(0), stack);
			VK12.vkGetPhysicalDeviceQueueFamilyProperties(card.vkPhysicalDevice(), count, families);
			available = families.get(compute.leftInt()).queueCount();
		}
		queue = ExtraQueue.behind(asked, compute.leftInt(), available);
		LOGGER.info(Foreshadow.LOG_PREFIX + "frame generation: the graphics card has {} compute queues, ours is {}",
				available, queue);
		return queue == null ? asked : queue.addedTo(asked);
	}

	public FloatBuffer withPriority(int family, FloatBuffer priorities) {
		return queue == null ? priorities : queue.raisedIn(family, priorities);
	}

	// Render thread

	/** Whether the presenter thread has the window. */
	public boolean presenting() {
		return presenter != null;
	}

	/** What captures the game's frames while the presenter thread has the window, or null with Vulkan. */
	public FrameCapture capture() {
		return capture;
	}

	@Override
	protected boolean expectsHookNow(Hook hook) {
		return capture != null && (hook == HookCatalog.FRAME_GEN_FRAME_START || hook == HookCatalog.FRAME_GEN_BEFORE_GUI
				|| Iris.isPackInUseQuick());
	}

	/**
	 * The game is about to begin its next frame: decides who shows it.
	 *
	 * @param create makes the presenter, given the time from one slot to the next.
	 * @return whether the presenter thread has the window.
	 */
	public boolean onAcquire(LongFunction<Presenter> create) {
		String problem = presenter == null ? null : presenter.failure();
		if (problem != null) {
			failSelf(problem, true);
		}
		boolean wanted = active() && Minecraft.getInstance().level != null && ShadowCacheModule.INSTANCE.enabled();
		if (presenter != null && (!wanted || presenter.outdated())) {
			giveBack();
			return false;
		}
		if (wanted && presenter == null) {
			try {
				presenter = create.apply(SlotClock.slotNanos(hertz()));
			} catch (IllegalStateException exception) {
				failSelf(exception.getMessage(), true);
				LOGGER.warn(Foreshadow.LOG_PREFIX + "frame generation is off: {}", exception.getMessage());
				return false;
			}
			presenterStart = System.nanoTime();
			presenter.start();
		}
		return presenter != null;
	}

	/**
	 * @param gameCount the timeline semaphore in which the game counts its submissions.
	 */
	public Presenter withVulkan(VulkanDevice device, WindowImages window, long gameCount, long slotNanos) {
		if (queue == null) {
			throw new IllegalStateException("This graphics card has no free compute queue.");
		}
		return new VulkanPresenter(device, window, queue, gameCount, slotNanos);
	}

	public Presenter withOpenGl(int width, int height, long slotNanos) {
		path.clear();
		OpenGlPresenter made = new OpenGlPresenter(width, height, slotNanos, path);
		capture = made.capture();
		return made;
	}

	public void onBlit(CommandEncoderBackend encoder, GpuTexture frame) {
		presenter.copyFrame(encoder, frame);
	}

	public void onPresent() {
		presenter.handOver();
	}

	/** Ends the presenter thread: the game needs the window for itself, or takes it down. */
	public void giveBack() {
		if (presenter == null) {
			return;
		}
		presenter.stop();
		LOGGER.info(Foreshadow.LOG_PREFIX + "frame generation for {} ms: {}",
				(System.nanoTime() - presenterStart) / 1_000_000, presenter.counts());
		presenter = null;
		capture = null;
	}

	/** The refresh rate of the screen the window is on, or 0. */
	private static double hertz() {
		SDL_DisplayMode mode = SDLVideo.SDL_GetCurrentDisplayMode(
				SDLVideo.SDL_GetDisplayForWindow(Minecraft.getInstance().getWindow().handle()));
		return mode == null ? 0 : mode.refresh_rate();
	}
}
