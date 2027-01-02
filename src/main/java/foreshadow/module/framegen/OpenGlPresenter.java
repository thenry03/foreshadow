package foreshadow.module.framegen;

import java.util.Locale;
import java.util.concurrent.TimeUnit;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.opengl.WGL;
import org.lwjgl.opengl.WGLARBCreateContext;
import org.lwjgl.opengl.WGLARBCreateContextProfile;
import org.lwjgl.opengl.WGLEXTSwapControl;
import org.lwjgl.system.Platform;
import org.lwjgl.system.windows.GDI32;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import foreshadow.Foreshadow;

/**
 * The presenter thread with OpenGL: a second context on the game's window that shares its textures and fences. Its marks
 * are fences. A frame with a {@link FrameCapture} is drawn as seen from where the camera is by then, any other as it is.
 *
 * <p>Made through WGL, so only on Windows: SDL allows its own calls only on the main thread, and makes the new context
 * the current one. {@code wglCreateContextAttribsARB} leaves the game's context alone.
 */
final class OpenGlPresenter extends Presenter {
	private static final Logger LOGGER = LoggerFactory.getLogger(Foreshadow.MOD_ID);
	private static final int WINDOW = 0;
	private static final long NO_FENCE = 0;
	/** Between two counts of what becomes of the pixels. */
	private static final long COUNT_NANOS = TimeUnit.SECONDS.toNanos(1);
	/** OpenGL keeps one error of each kind; a lost context may report them for ever. */
	private static final int MOST_ERRORS = 16;

	private final int width;
	private final int height;
	private final long deviceContext;
	private final long context;
	private final GLCapabilities capabilities;
	private final int swapInterval;
	private final boolean srgb;
	private final boolean debugOutput;
	private final FrameHandover.Copy[] known = new FrameHandover.Copy[FrameHandover.COPIES];
	/** Written by the render thread before a copy is handed over, read by the presenter thread after. */
	private final GpuTexture[] copies = new GpuTexture[FrameHandover.COPIES];
	/** The same; null for a frame that is shown as it is. */
	private final FrameCapture.Captured[] captured = new FrameCapture.Captured[FrameHandover.COPIES];
	private final GlParts parts;
	private final FrameCapture capture;
	private final GpuContexts gameContexts;
	// Presenter thread; the counts are read by others only after its end
	private final SlotAim aim;
	private final AimFailures failures = new AimFailures(this::cannotAim);
	private int framebuffer;
	private ReaimGl reaimGl;
	private GpuTimer drawTimer;
	private long countedNanos;
	private ReaimGl.Shares shares;
	private long aimed;
	private long plain;

	/**
	 * Render thread, with the game's context current on its window.
	 *
	 * @param knownContexts {@link #gameContexts()} of the presenter before, or null.
	 * @throws IllegalStateException if this is not possible here.
	 */
	OpenGlPresenter(int width, int height, long slotNanos, CameraPath path, GpuContexts knownContexts) {
		super(slotNanos);
		parts = new GlParts();
		capture = new FrameCapture(path, this::reserveCopy, parts, this::cannotAim);
		aim = new SlotAim(path, slotNanos);
		this.width = width;
		this.height = height;
		require(Platform.get() == Platform.WINDOWS, "With OpenGL, it only works on Windows.");
		capabilities = GL.getCapabilities();
		deviceContext = WGL.wglGetCurrentDC();
		long gameContext = WGL.wglGetCurrentContext(null);
		require(deviceContext != 0 && gameContext != 0 && GL.getCapabilitiesWGL().WGL_ARB_create_context_profile
				&& GL.getCapabilitiesWGL().WGL_EXT_swap_control, "The graphics driver can't share the window.");
		if (knownContexts != null && knownContexts.allThere()) {
			gameContexts = knownContexts;
		} else {
			// slow, and before there is a second context: that one keeps its priority
			long start = System.nanoTime();
			gameContexts = GpuContexts.ofThisProcess();
			LOGGER.info(Foreshadow.LOG_PREFIX + "frame generation: {}, found in {} ms", gameContexts,
					TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
		}
		lower(gameContexts);
		swapInterval = WGLEXTSwapControl.wglGetSwapIntervalEXT();
		// both contexts must agree on this, or the colours of the window change
		srgb = GL33C.glIsEnabled(GL33C.GL_FRAMEBUFFER_SRGB);
		// Sodium turns this on so that the NVIDIA driver works on the calling thread: a swap is then sent at once
		debugOutput = (capabilities.OpenGL43 || capabilities.GL_KHR_debug)
				&& GL33C.glIsEnabled(GL43C.GL_DEBUG_OUTPUT_SYNCHRONOUS);
		boolean forwardCompatible = (GL33C.glGetInteger(GL33C.GL_CONTEXT_FLAGS)
				& GL33C.GL_CONTEXT_FLAG_FORWARD_COMPATIBLE_BIT) != 0;
		// the profile bits of OpenGL and WGL are the same
		context = WGLARBCreateContext.wglCreateContextAttribsARB(deviceContext, gameContext, new int[] {
				WGLARBCreateContext.WGL_CONTEXT_MAJOR_VERSION_ARB, GL33C.glGetInteger(GL33C.GL_MAJOR_VERSION),
				WGLARBCreateContext.WGL_CONTEXT_MINOR_VERSION_ARB, GL33C.glGetInteger(GL33C.GL_MINOR_VERSION),
				WGLARBCreateContextProfile.WGL_CONTEXT_PROFILE_MASK_ARB,
				GL33C.glGetInteger(GL33C.GL_CONTEXT_PROFILE_MASK), WGLARBCreateContext.WGL_CONTEXT_FLAGS_ARB,
				forwardCompatible ? WGLARBCreateContext.WGL_CONTEXT_FORWARD_COMPATIBLE_BIT_ARB : 0, 0 });
		require(context != 0, "The graphics driver made no second OpenGL context.");
	}

	private static void require(boolean condition, String problem) {
		if (!condition) {
			throw new IllegalStateException(problem);
		}
	}

	// Render thread

	FrameCapture capture() {
		return capture;
	}

	GpuContexts gameContexts() {
		return gameContexts;
	}

	@Override
	protected void copy(CommandEncoderBackend encoder, GpuTexture frame, FrameHandover.Copy into) {
		known[into.index] = into;
		deleteFences(into);
		int frameWidth = frame.getWidth(0);
		int frameHeight = frame.getHeight(0);
		GpuTexture old = copies[into.index];
		if (old == null || old.getWidth(0) != frameWidth || old.getHeight(0) != frameHeight) {
			if (old != null) {
				old.close();
			}
			copies[into.index] = RenderSystem.getDevice().createTexture("Foreshadow frame",
					GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST, frame.getFormat(), frameWidth, frameHeight, 1, 1);
		}
		GpuTexture copy = copies[into.index];
		GlParts.withOpenMasks(() -> encoder.copyTextureToTexture(frame, copy, 0, 0, 0, 0, 0, frameWidth, frameHeight));
		captured[into.index] = capture.finish(into.index);
		into.drawn = fence();
		// or the other context might never see the fence pass
		GL33C.glFlush();
	}

	@Override
	protected void free() {
		WGL.wglDeleteContext(null, context);
		for (int i = 0; i < copies.length; i++) {
			if (copies[i] != null) {
				deleteFences(known[i]);
				copies[i].close();
			}
		}
		capture.free();
	}

	@Override
	String counts() {
		return super.counts() + "; " + aimed + " aimed, " + plain + " plain" + (shares == null ? "" : ", " + shares)
				+ (drawTimer == null ? "" : String.format(Locale.ROOT, "; aimed in %.3f ms on the GPU; ", drawTimer.meanMillis()))
				+ capture.costs();
	}

	private static void deleteFences(FrameHandover.Copy copy) {
		delete(copy.drawn);
		delete(copy.shown);
		copy.drawn = NO_FENCE;
		copy.shown = NO_FENCE;
	}

	// Either thread, in its own context

	@Override
	protected boolean isDrawn(long mark) {
		return GL33C.glGetSynci(mark, GL33C.GL_SYNC_STATUS, null) == GL33C.GL_SIGNALED;
	}

	@Override
	protected boolean isShown(long mark) {
		return mark == NO_FENCE || isDrawn(mark);
	}

	private static long fence() {
		return GL33C.glFenceSync(GL33C.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
	}

	private static void delete(long fence) {
		if (fence != NO_FENCE) {
			GL33C.glDeleteSync(fence);
		}
	}

	// Presenter thread

	@Override
	protected void attach() {
		require(WGL.wglMakeCurrent(null, deviceContext, context), "the second context could not be used");
		// the same function addresses: a second set could make LWJGL look them up more slowly for the whole game
		GL.setCapabilities(capabilities);
		if (srgb) {
			GL33C.glEnable(GL33C.GL_FRAMEBUFFER_SRGB);
		}
		if (debugOutput) {
			GL33C.glEnable(GL43C.GL_DEBUG_OUTPUT);
			GL33C.glEnable(GL43C.GL_DEBUG_OUTPUT_SYNCHRONOUS);
		}
		WGLEXTSwapControl.wglSwapIntervalEXT(swapInterval);
		framebuffer = GL33C.glGenFramebuffers();
		drawTimer = new GpuTimer();
		reaimGl = new ReaimGl();
		countedNanos = System.nanoTime();
		try {
			reaimGl.create();
		} catch (RuntimeException exception) {
			LOGGER.error(Foreshadow.LOG_PREFIX + "frame generation: frames can't be aimed", exception);
			cannotAim();
		}
	}

	/** This frame is shown as it is, and the next is tried again from a clean state. */
	private void dropAim(RuntimeException exception) {
		failures.failed("a frame could not be aimed", exception);
		reaimGl.forget();
		// what it left behind is no failure of the plain frame
		for (int i = 0; i < MOST_ERRORS && GL33C.glGetError() != GL33C.GL_NO_ERROR; i++) {
			Thread.onSpinWait();
		}
	}

	@Override
	protected boolean present(FrameHandover.Copy copy, long slotStart, boolean first) {
		// passed already, but only this and the new attachment make the copy of the other context visible here
		GL33C.glWaitSync(copy.drawn, 0, GL33C.GL_TIMEOUT_IGNORED);
		if (drawAimed(copy.index, slotStart, first)) {
			aimed++;
		} else {
			drawPlain(copies[copy.index]);
			plain++;
		}
		delete(copy.shown);
		copy.shown = fence();
		done(StepTimes.Step.DRAW);
		checkErrors();
		done(StepTimes.Step.CHECK);
		require(GDI32.SwapBuffers(null, deviceContext), "the window could not be updated");
		done(StepTimes.Step.SHOW);
		return true;
	}

	private static void checkErrors() {
		int error = GL33C.glGetError();
		require(error == GL33C.GL_NO_ERROR, "OpenGL error 0x" + Integer.toHexString(error));
	}

	/** @return whether anything was drawn. */
	private boolean drawAimed(int copy, long slotStart, boolean first) {
		FrameCapture.Captured frame = captured[copy];
		if (frame == null || frame.width() != width || frame.height() != height) {
			return false;
		}
		try {
			Reaim reaim = aim.aim(frame.pose(), slotStart, first);
			if (reaim == null) {
				return false;
			}
			drawTimer.begin();
			reaimGl.draw(WINDOW, width, height, frame.number(), parts.textures(copy, copies[copy], frame.gui()),
					frame.gui(), reaim);
			drawTimer.end();
			if (slotStart - countedNanos > COUNT_NANOS) {
				countedNanos = slotStart;
				ReaimGl.Shares counted = reaimGl.count();
				shares = counted == null ? shares : counted;
			}
			checkErrors();
			failures.worked();
			return true;
		} catch (RuntimeException exception) {
			dropAim(exception);
			return false;
		}
	}

	private void drawPlain(GpuTexture source) {
		GL33C.glBindFramebuffer(GL33C.GL_READ_FRAMEBUFFER, framebuffer);
		GL33C.glFramebufferTexture2D(GL33C.GL_READ_FRAMEBUFFER, GL33C.GL_COLOR_ATTACHMENT0, GL33C.GL_TEXTURE_2D,
				GlParts.name(source), 0);
		GL33C.glBindFramebuffer(GL33C.GL_DRAW_FRAMEBUFFER, WINDOW);
		// where the game puts its frames
		int shownWidth = Math.min(width, source.getWidth(0));
		int shownHeight = Math.min(height, source.getHeight(0));
		int bottom = Math.max(0, height - source.getHeight(0));
		GL33C.glBlitFramebuffer(0, 0, shownWidth, shownHeight, 0, bottom, shownWidth, bottom + shownHeight,
				GL33C.GL_COLOR_BUFFER_BIT, GL33C.GL_NEAREST);
	}

	@Override
	protected void detach() {
		if (WGL.wglGetCurrentContext(null) != context) {
			return;
		}
		if (reaimGl != null) {
			reaimGl.delete();
		}
		if (drawTimer != null) {
			drawTimer.delete();
		}
		GL33C.glDeleteFramebuffers(framebuffer);
		GL.setCapabilities(null);
		WGL.wglMakeCurrent(null, deviceContext, 0);
	}
}
