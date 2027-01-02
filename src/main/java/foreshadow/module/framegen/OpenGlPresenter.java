package foreshadow.module.framegen;

import java.util.concurrent.TimeUnit;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import net.irisshaders.iris.mixinterface.GpuTextureInterface;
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
 * are fences.
 *
 * <p>Made through WGL, so only on Windows: SDL allows its own calls only on the main thread, and makes the new context
 * the current one. {@code wglCreateContextAttribsARB} leaves the game's context alone.
 */
final class OpenGlPresenter extends Presenter {
	private static final Logger LOGGER = LoggerFactory.getLogger(Foreshadow.MOD_ID);
	private static final int WINDOW = 0;
	private static final long NO_FENCE = 0;
	/** A lowered priority left alone makes the screen wait about five times a second. */
	private static final long LOWER_AGAIN_NANOS = TimeUnit.MILLISECONDS.toNanos(100);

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
	private final int[] colorMask = new int[4];
	private final GpuContexts gameContexts;
	private long loweredNanos;
	/** Presenter thread. */
	private int framebuffer;

	/**
	 * Render thread, with the game's context current on its window.
	 *
	 * @throws IllegalStateException if this is not possible here.
	 */
	OpenGlPresenter(int width, int height, long slotNanos) {
		super(slotNanos);
		this.width = width;
		this.height = height;
		require(Platform.get() == Platform.WINDOWS, "With OpenGL, it only works on Windows.");
		capabilities = GL.getCapabilities();
		deviceContext = WGL.wglGetCurrentDC();
		long gameContext = WGL.wglGetCurrentContext(null);
		require(deviceContext != 0 && gameContext != 0 && GL.getCapabilitiesWGL().WGL_ARB_create_context_profile
				&& GL.getCapabilitiesWGL().WGL_EXT_swap_control, "The graphics driver can't share the window.");
		// before there is a second context: that one keeps its priority
		long start = System.nanoTime();
		gameContexts = GpuContexts.ofThisProcess();
		LOGGER.info(Foreshadow.LOG_PREFIX + "frame generation: {}, found in {} ms", gameContexts,
				TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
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

	@Override
	protected void copy(CommandEncoderBackend encoder, GpuTexture frame, FrameHandover.Copy into) {
		lowerGame();
		known[into.index] = into;
		deleteFences(into);
		int frameWidth = frame.getWidth(0);
		int frameHeight = frame.getHeight(0);
		GpuTexture copy = copies[into.index];
		if (copy == null || copy.getWidth(0) != frameWidth || copy.getHeight(0) != frameHeight) {
			if (copy != null) {
				copy.close();
			}
			copy = RenderSystem.getDevice().createTexture("Foreshadow frame",
					GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST, frame.getFormat(), frameWidth, frameHeight, 1, 1);
			copies[into.index] = copy;
		}
		// the game's copy keeps the mask of the last thing drawn, and the game remembers that mask: open it and put it back
		GL33C.glGetIntegeri_v(GL33C.GL_COLOR_WRITEMASK, 0, colorMask);
		GL33C.glColorMaski(0, true, true, true, true);
		encoder.copyTextureToTexture(frame, copy, 0, 0, 0, 0, 0, frameWidth, frameHeight);
		GL33C.glColorMaski(0, colorMask[0] != 0, colorMask[1] != 0, colorMask[2] != 0, colorMask[3] != 0);
		into.drawn = fence();
		// or the other context might never see the fence pass
		GL33C.glFlush();
	}

	private void lowerGame() {
		long now = System.nanoTime();
		if (loweredNanos != 0 && now - loweredNanos < LOWER_AGAIN_NANOS) {
			return;
		}
		loweredNanos = now;
		String problem = gameContexts.restore();
		problem = problem == null ? gameContexts.lower() : problem;
		if (problem != null) {
			fail(problem);
		}
	}

	@Override
	protected void free() {
		String lowered = gameContexts.toString();
		String problem = gameContexts.restore();
		LOGGER.info(Foreshadow.LOG_PREFIX + "frame generation: {}, then {}", lowered,
				problem == null ? gameContexts : problem);
		WGL.wglDeleteContext(null, context);
		for (int i = 0; i < copies.length; i++) {
			if (copies[i] != null) {
				deleteFences(known[i]);
				copies[i].close();
			}
		}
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
	}

	@Override
	protected boolean present(FrameHandover.Copy copy) {
		GpuTexture source = copies[copy.index];
		// passed already, but only this and the new attachment make the copy of the other context visible here
		GL33C.glWaitSync(copy.drawn, 0, GL33C.GL_TIMEOUT_IGNORED);
		GL33C.glBindFramebuffer(GL33C.GL_READ_FRAMEBUFFER, framebuffer);
		GL33C.glFramebufferTexture2D(GL33C.GL_READ_FRAMEBUFFER, GL33C.GL_COLOR_ATTACHMENT0, GL33C.GL_TEXTURE_2D,
				((GpuTextureInterface) source).iris$getGlId(), 0);
		GL33C.glBindFramebuffer(GL33C.GL_DRAW_FRAMEBUFFER, WINDOW);
		// where the game puts its frames
		int shownWidth = Math.min(width, source.getWidth(0));
		int shownHeight = Math.min(height, source.getHeight(0));
		int bottom = Math.max(0, height - source.getHeight(0));
		GL33C.glBlitFramebuffer(0, 0, shownWidth, shownHeight, 0, bottom, shownWidth, bottom + shownHeight,
				GL33C.GL_COLOR_BUFFER_BIT, GL33C.GL_NEAREST);
		delete(copy.shown);
		copy.shown = fence();
		done(StepTimes.Step.DRAW);
		int error = GL33C.glGetError();
		require(error == GL33C.GL_NO_ERROR, "OpenGL error 0x" + Integer.toHexString(error));
		done(StepTimes.Step.CHECK);
		require(GDI32.SwapBuffers(null, deviceContext), "the window could not be updated");
		done(StepTimes.Step.SHOW);
		return true;
	}

	@Override
	protected void detach() {
		if (WGL.wglGetCurrentContext(null) != context) {
			return;
		}
		GL33C.glDeleteFramebuffers(framebuffer);
		GL.setCapabilities(null);
		WGL.wglMakeCurrent(null, deviceContext, 0);
	}
}
