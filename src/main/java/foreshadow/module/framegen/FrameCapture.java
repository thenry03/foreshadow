package foreshadow.module.framegen;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.irisshaders.iris.mixinterface.GpuTextureInterface;
import net.irisshaders.iris.uniforms.CapturedRenderingState;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.joml.Vector3d;
import org.joml.Vector4f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import foreshadow.Foreshadow;

/**
 * What the presenter needs to show a frame as seen from somewhere else, taken while the game draws it: the camera, the
 * depth of the world and the hand, the picture before the GUI, and the GUI drawn once more over black and over white.
 * That gives the GUI apart from any picture: {@code black + (white - black) * picture}, inverted crosshair included.
 *
 * <p>A frame is not captured while a menu is open, in third person, without a shader pack and under nausea; after a
 * failure none is. The presenter shows such a frame as it is. Only with OpenGL. Render thread.
 */
public final class FrameCapture {
	private static final Logger LOGGER = LoggerFactory.getLogger(Foreshadow.MOD_ID);

	/**
	 * One captured frame. Written before its copy is handed over and read after.
	 *
	 * @param number never the same for two frames.
	 * @param gui whether a GUI was drawn.
	 */
	record Captured(long number, CameraPose pose, ReaimGl.Textures textures, int width, int height, boolean gui) {
	}

	private final CameraPath path;
	private final IntSupplier reserveCopy;
	// By the presenter's copy, made when first needed
	private final RenderTarget[] worlds = new RenderTarget[FrameHandover.COPIES];
	private final RenderTarget[] guisOverBlack = new RenderTarget[FrameHandover.COPIES];
	private final RenderTarget[] guisOverWhite = new RenderTarget[FrameHandover.COPIES];

	private boolean frameStarted;
	private long frameNanos;
	private CameraPose pose;
	/** The presenter's copy that the frame being drawn will go into, or none if this frame is not captured. */
	private int copy = Presenter.NO_COPY;
	private boolean worldCopied;
	private boolean guiExpected;
	private boolean guiCopied;
	private boolean redrawing;
	private boolean broken;
	private long frames;
	// What capturing costs: the three parts of a frame on the GPU, and all of them on the render thread
	private final GpuTimer depthTimer = new GpuTimer();
	private final GpuTimer worldTimer = new GpuTimer();
	private final GpuTimer guiTimer = new GpuTimer();
	private long renderThreadNanos;

	/**
	 * @param reserveCopy {@link Presenter#reserveCopy()}.
	 */
	FrameCapture(CameraPath path, IntSupplier reserveCopy) {
		this.path = path;
		this.reserveCopy = reserveCopy;
	}

	/** {@code Minecraft.runTick} HEAD: the game has just polled the mouse and reads its clock next. */
	public void onFrameStart() {
		frameStarted = true;
		frameNanos = System.nanoTime();
		forgetFrame();
		if (Minecraft.getInstance().level == null) {
			path.clear();
		}
	}

	/** {@code IrisRenderingPipeline.beginLevelRendering} HEAD: Iris has just taken the matrices of this frame. */
	public void onLevelBegin() {
		// the presenter starts in the middle of a frame
		if (!frameStarted) {
			return;
		}
		try {
			takePose(Minecraft.getInstance());
		} catch (RuntimeException exception) {
			stop(exception);
		}
	}

	private void takePose(Minecraft minecraft) {
		Vec3 position = minecraft.gameRenderer.gameRenderState().levelRenderState.cameraRenderState.pos;
		CapturedRenderingState matrices = CapturedRenderingState.INSTANCE;
		CameraPose seen = CameraPose.seen(frameNanos, new Vector3d(position.x, position.y, position.z),
				new Matrix4d(matrices.getGbufferModelView()), new Matrix4d(matrices.getGbufferProjection()));
		pose = seen == null ? null : path.add(minecraft.level, seen);
	}

	/** {@code IrisRenderingPipeline.finalizeLevelRendering} RETURN: world and hand are drawn, the depth is still there. */
	public void onLevelEnd() {
		Minecraft minecraft = Minecraft.getInstance();
		if (broken || pose == null || minecraft.gui.screen() != null || minecraft.gui.overlay() != null
				|| !minecraft.options.getCameraType().isFirstPerson()) {
			return;
		}
		try {
			copy = reserveCopy.getAsInt();
			if (copy == Presenter.NO_COPY) {
				return;
			}
			RenderTarget main = main();
			RenderTarget world = target(worlds, main.getDepthTexture().getFormat());
			timed(depthTimer, () -> OpenGlPresenter.withOpenMasks(() -> world.copyDepthFrom(main)));
		} catch (RuntimeException exception) {
			stop(exception);
		}
	}

	/** Before {@code GuiRenderer.render} in {@code GameRenderer.render}: the picture is complete but for the GUI. */
	public void onBeforeGui() {
		if (copy == Presenter.NO_COPY) {
			return;
		}
		try {
			RenderTarget world = worlds[copy];
			timed(worldTimer, () -> OpenGlPresenter.withOpenMasks(() -> world.copyColorFrom(main())));
			worldCopied = true;
			guiExpected = true;
		} catch (RuntimeException exception) {
			stop(exception);
		}
	}

	/**
	 * {@code GuiRenderer.executeDrawRange} RETURN. Other mods draw parts of the HUD into targets of their own through the
	 * same method.
	 *
	 * @param redraw the same draws once more, into another target.
	 */
	public void onGuiDrawn(RenderTarget target, Consumer<RenderTarget> redraw) {
		if (redrawing || !guiExpected || target != main()) {
			return;
		}
		guiExpected = false;
		redrawing = true;
		try {
			timed(guiTimer, () -> {
				redraw(redraw, guisOverBlack, 0);
				redraw(redraw, guisOverWhite, 1);
			});
			guiCopied = true;
		} catch (RuntimeException exception) {
			stop(exception);
		} finally {
			redrawing = false;
		}
	}

	private void timed(GpuTimer timer, Runnable part) {
		long start = System.nanoTime();
		timer.begin();
		part.run();
		timer.end();
		renderThreadNanos += System.nanoTime() - start;
	}

	/** What capturing a frame costs on average. */
	String costs() {
		return String.format(Locale.ROOT, "capture on the GPU: depth %.3f, world %.3f, GUI %.3f ms; on the render thread"
				+ " %.3f ms", depthTimer.meanMillis(), worldTimer.meanMillis(), guiTimer.meanMillis(),
				frames == 0 ? 0 : renderThreadNanos / 1e6 / frames);
	}

	private void redraw(Consumer<RenderTarget> redraw, RenderTarget[] guis, float background) {
		RenderTarget gui = target(guis, null);
		RenderSystem.getDevice().createCommandEncoder().clearColorTexture(gui.getColorTexture(),
				new Vector4f(background, background, background, 1));
		redraw.accept(gui);
	}

	/** One of this copy, as large as the frame and with its colour format, which the GUI's draws ask for. */
	private RenderTarget target(RenderTarget[] targets, GpuFormat depthFormat) {
		RenderTarget main = main();
		if (targets[copy] == null) {
			targets[copy] = new TextureTarget("Foreshadow capture", main.width, main.height,
					main.getColorTexture().getFormat(), depthFormat);
		} else if (targets[copy].width != main.width || targets[copy].height != main.height) {
			targets[copy].resize(main.width, main.height);
		}
		return targets[copy];
	}

	private static RenderTarget main() {
		return Minecraft.getInstance().gameRenderer.mainRenderTarget();
	}

	private void stop(RuntimeException exception) {
		forgetFrame();
		broken = true;
		LOGGER.error(Foreshadow.LOG_PREFIX + "frame generation: a frame could not be captured, so all are shown as they"
				+ " are", exception);
	}

	private void forgetFrame() {
		pose = null;
		copy = Presenter.NO_COPY;
		worldCopied = false;
		guiExpected = false;
		guiCopied = false;
	}

	/**
	 * The frame is complete.
	 *
	 * @param finished the copy it went into.
	 * @param frameTexture the OpenGL name of that copy.
	 * @return what was captured of it, or null if it must be shown as it is.
	 */
	Captured finish(int finished, int frameTexture) {
		Captured captured = null;
		if (worldCopied && finished == copy) {
			RenderTarget world = worlds[copy];
			captured = new Captured(frames++, pose,
					new ReaimGl.Textures(frameTexture, name(world.getColorTexture()), name(world.getDepthTexture()),
							guiCopied ? name(guisOverBlack[copy].getColorTexture()) : 0,
							guiCopied ? name(guisOverWhite[copy].getColorTexture()) : 0),
					world.width, world.height, guiCopied);
		}
		forgetFrame();
		return captured;
	}

	static int name(GpuTexture texture) {
		return ((GpuTextureInterface) texture).iris$getGlId();
	}

	void free() {
		depthTimer.delete();
		worldTimer.delete();
		guiTimer.delete();
		for (RenderTarget[] targets : List.of(worlds, guisOverBlack, guisOverWhite)) {
			for (RenderTarget target : targets) {
				if (target != null) {
					target.destroyBuffers();
				}
			}
		}
	}
}
