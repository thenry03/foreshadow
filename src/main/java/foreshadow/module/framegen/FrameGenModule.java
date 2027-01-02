package foreshadow.module.framegen;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.LongFunction;

import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanPhysicalDevice;
import it.unimi.dsi.fastutil.ints.Int2IntMap;
import it.unimi.dsi.fastutil.ints.IntIntPair;
import net.irisshaders.iris.Iris;
import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.sdl.SDLVulkan;
import org.lwjgl.sdl.SDL_DisplayMode;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.Platform;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkQueueFamilyProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import foreshadow.ChatNotices;
import foreshadow.Foreshadow;
import foreshadow.audit.Hook;
import foreshadow.audit.HookCatalog;
import foreshadow.module.Module;

/**
 * Shows the last frame again between the real ones, as seen from where the camera is by then. Only in a world and with a
 * shader pack; the log has the counts.
 */
public final class FrameGenModule extends Module {
	public static final String ID = "frameGen";
	public static final FrameGenModule INSTANCE = new FrameGenModule();

	private static final String NAME = "Frame generation";
	private static final long SCREEN_CHECK_NANOS = TimeUnit.SECONDS.toNanos(1);
	private static final Logger LOGGER = LoggerFactory.getLogger(Foreshadow.MOD_ID);

	private final CameraPath path = new CameraPath();
	private final Retries retries = new Retries();
	private GpuContexts gameContexts;
	private ExtraQueue queue;
	private Presenter presenter;
	private FrameCapture capture;
	private long presenterStart;
	private long screenChecked;

	private FrameGenModule() {
		super(ID, NAME, HookCatalog.FRAME_GEN);
	}

	// While the game starts: the module is not active yet

	/** One queue more than the game asks for, if the graphics card has it. */
	public Int2IntMap withExtraQueue(Int2IntMap asked, VulkanPhysicalDevice card) {
		try {
			return addQueue(asked, card);
		} catch (RuntimeException | LinkageError exception) {
			// the game starts without it
			queue = null;
			LOGGER.warn(Foreshadow.LOG_PREFIX + "frame generation: no queue of its own", exception);
			return asked;
		}
	}

	private Int2IntMap addQueue(Int2IntMap asked, VulkanPhysicalDevice card) {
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

	/** What captures the game's frames while the presenter thread has the window, or null if they are only repeated. */
	public FrameCapture capture() {
		return capture;
	}

	@Override
	protected boolean expectsHookNow(Hook hook) {
		return capture != null && (hook == HookCatalog.FRAME_GEN_FRAME_START || hook == HookCatalog.FRAME_GEN_BEFORE_GUI
				|| Iris.isPackInUseQuick());
	}

	/** Between two frames, while the presenter thread has the window. */
	public void onFrameStart() {
		if (isInBackground()) {
			// minimised, the game no longer even asks for the window
			giveBack();
			return;
		}
		presenter.frameStarts();
		if (capture != null) {
			capture.onFrameStart();
		}
	}

	/** Then the graphics card is for the other programs. */
	private static boolean isInBackground() {
		return !Minecraft.getInstance().isWindowActive() || Minecraft.getInstance().getWindow().isIconified();
	}

	/**
	 * The game is about to begin its next frame: decides who shows it.
	 *
	 * @param create makes the presenter, given the time from one slot to the next.
	 * @return whether the presenter thread has the window.
	 */
	public boolean onAcquire(LongFunction<Presenter> create) {
		String problem = presenter == null ? null : presenter.failure();
		long now = System.nanoTime();
		if (problem != null) {
			String lasting = presenter.lastingProblem();
			boolean again = lasting == null && retries.failed(now, now - presenterStart);
			giveBack();
			LOGGER.warn(Foreshadow.LOG_PREFIX + "frame generation {}",
					again ? "starts again in a moment" : "stays off until the game restarts");
			if (!again) {
				giveUp(lasting == null ? "It stopped working. The log has the details." : lasting);
			}
			return false;
		}
		boolean wanted = active() && Minecraft.getInstance().level != null && Iris.isPackInUseQuick()
				&& !isInBackground();
		if (presenter != null && (!wanted || presenter.outdated() || screenChanged(now))) {
			giveBack();
			return false;
		}
		if (wanted && presenter == null && retries.mayStart(now)) {
			try {
				presenter = create.apply(SlotClock.slotNanos(hertz()));
			} catch (RuntimeException | LinkageError exception) {
				LOGGER.warn(Foreshadow.LOG_PREFIX + "frame generation stays off until the game restarts", exception);
				giveUp(exception instanceof IllegalStateException && exception.getMessage() != null
						? exception.getMessage()
						: "It couldn't start (" + exception.getClass().getSimpleName() + "). The log has the details.");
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
		path.clear();
		VulkanPresenter made = new VulkanPresenter(device, window, queue, gameCount, slotNanos, path,
				Minecraft.getInstance().gameRenderer.mainRenderTarget(), gameContexts);
		capture = made.capture();
		return made;
	}

	/**
	 * With Vulkan, the game is about to make the images of its window. Before the first ones the graphics driver has only
	 * made what draws: what shows the images comes with them and must keep its priority.
	 */
	public void onWindowImages() {
		if (gameContexts == null && Platform.get() == Platform.WINDOWS) {
			gameContexts = GpuContexts.ofThisProcess();
		}
		giveBack();
	}

	public Presenter withOpenGl(int width, int height, long slotNanos) {
		path.clear();
		OpenGlPresenter made = new OpenGlPresenter(width, height, slotNanos, path, gameContexts);
		gameContexts = made.gameContexts();
		capture = made.capture();
		return made;
	}

	/** With Vulkan, the game has recorded another render pass. */
	public void onPassEnd(VulkanCommandEncoder encoder) {
		if (presenter instanceof VulkanPresenter vulkan) {
			vulkan.cut(encoder);
		}
	}

	/** With Vulkan, the game has sent its frame and is about to wait for the one before. */
	public void onSubmitted() {
		presenter.submitted();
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
		boolean ended = presenter.stop();
		if (presenter.failure() != null) {
			LOGGER.warn(Foreshadow.LOG_PREFIX + "frame generation stopped: {}", presenter.failure());
		}
		if (ended) {
			LOGGER.info(Foreshadow.LOG_PREFIX + "frame generation for {} ms: {}",
					(System.nanoTime() - presenterStart) / 1_000_000, presenter.counts());
		} else {
			giveUp("It hangs in the graphics driver. The log has the details.");
			LOGGER.error(Foreshadow.LOG_PREFIX + "frame generation stays off until the game restarts: its thread hangs in"
					+ " the graphics driver");
		}
		presenter = null;
		capture = null;
	}

	private void giveUp(String reason) {
		failSelf(reason, true);
		ChatNotices.INSTANCE.warn(NAME + " is off until you restart the game. " + reason);
	}

	@Override
	public void onSwitched(boolean on) {
		// the player may choose a pack before the chat is seen
		ChatNotices.INSTANCE.tellWhenShown(() -> on == enabled() ? answer(on, reason(), Iris.isPackInUseQuick())
				: null);
	}

	/** What the chat says to the switch. */
	static String answer(boolean on, String failure, boolean packInUse) {
		if (!on) {
			return NAME + " is off.";
		}
		if (failure != null) {
			return NAME + " is off until you restart the game. " + failure;
		}
		return NAME + (packInUse ? " is on." : " is on and waits for a shader pack.");
	}

	/** One line for the player: whether it works now, and if not, why. */
	public String status() {
		return status(enabled(), reason(), Iris.isPackInUseQuick());
	}

	/** More about how it runs, for the player who asks. */
	public List<String> details() {
		return details(status(), gameContexts == null ? null : gameContexts.problem());
	}

	static List<String> details(String status, String priorityProblem) {
		if (priorityProblem == null || !status.equals(status(true, null, true))) {
			return List.of();
		}
		return List.of(NAME + " runs without a lower priority for the game, so the extra frames may come less evenly."
				+ " Reason: " + priorityProblem);
	}

	/** Real and shown frames of the last second, or null while no extra frames are shown. Render thread. */
	public String framesPerSecond() {
		return presenter == null ? null : presenter.framesPerSecond();
	}

	/** What keeps it from running, or null. */
	static String reason(String failure, boolean dxgi) {
		return failure == null && dxgi
				? "It doesn't work with \"Prefer DXGI Present\": switch that off in Video Settings and restart the game."
				: failure;
	}

	/** With Vulkan, the game can show its frames through DirectX. Then it has another kind of window, without our hooks. */
	private String reason() {
		return reason(failureReason(), Minecraft.getInstance().windowSurface().isDXGI());
	}

	static String status(boolean on, String failure, boolean packInUse) {
		if (!on) {
			return NAME + ": off";
		}
		if (failure != null) {
			return NAME + ": off. " + failure;
		}
		return NAME + (packInUse ? ": on" : ": waiting for a shader pack");
	}

	/** The window may move to another screen, or the player may change the refresh rate. */
	private boolean screenChanged(long now) {
		if (now - screenChecked < SCREEN_CHECK_NANOS) {
			return false;
		}
		screenChecked = now;
		double hertz = hertz();
		return hertz > 0 && !presenter.fits(SlotClock.slotNanos(hertz));
	}

	/** The refresh rate of the screen the window is on, or 0. */
	private static double hertz() {
		SDL_DisplayMode mode = SDLVideo.SDL_GetCurrentDisplayMode(
				SDLVideo.SDL_GetDisplayForWindow(Minecraft.getInstance().getWindow().handle()));
		return mode == null ? 0 : mode.refresh_rate();
	}
}
