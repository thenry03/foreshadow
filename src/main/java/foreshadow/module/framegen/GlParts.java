package foreshadow.module.framegen;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.irisshaders.iris.mixinterface.GpuTextureInterface;
import org.lwjgl.opengl.GL33C;

/** The captured parts with OpenGL: textures of the game, which the presenter's context shares. */
final class GlParts implements CaptureParts {
	// By the presenter's copy, made when first needed
	private final RenderTarget[] worlds = new RenderTarget[FrameHandover.COPIES];
	private final RenderTarget[] guisOverBlack = new RenderTarget[FrameHandover.COPIES];
	private final RenderTarget[] guisOverWhite = new RenderTarget[FrameHandover.COPIES];
	private final GpuTimer depthTimer = new GpuTimer();
	private final GpuTimer worldTimer = new GpuTimer();
	private final GpuTimer guiTimer = new GpuTimer();

	@Override
	public void keepDepth(int copy, RenderTarget main) {
		RenderTarget world = target(worlds, copy, main, main.getDepthTexture().getFormat());
		timed(depthTimer, () -> withOpenMasks(() -> world.copyDepthFrom(main)));
	}

	@Override
	public void keepWorld(int copy, RenderTarget main) {
		timed(worldTimer, () -> withOpenMasks(() -> worlds[copy].copyColorFrom(main)));
	}

	@Override
	public void keepGui(int copy, RenderTarget main, Consumer<RenderTarget> redraw) {
		timed(guiTimer, () -> {
			FrameCapture.drawOver(0, target(guisOverBlack, copy, main, null), redraw);
			FrameCapture.drawOver(1, target(guisOverWhite, copy, main, null), redraw);
		});
	}

	private static void timed(GpuTimer timer, Runnable part) {
		timer.begin();
		part.run();
		timer.end();
	}

	/** One of this copy, as large as the frame and with its colour format, which the GUI's draws ask for. */
	private static RenderTarget target(RenderTarget[] targets, int copy, RenderTarget main, GpuFormat depthFormat) {
		if (targets[copy] == null) {
			targets[copy] = new TextureTarget("Foreshadow capture", main.width, main.height,
					main.getColorTexture().getFormat(), depthFormat);
		} else if (targets[copy].width != main.width || targets[copy].height != main.height) {
			targets[copy].resize(main.width, main.height);
		}
		return targets[copy];
	}

	/**
	 * The game's copy of a texture keeps the write masks of the last thing drawn, and the game remembers those: opens them
	 * for a copy and puts the real ones back.
	 */
	static void withOpenMasks(Runnable copy) {
		int[] colorMask = new int[4];
		GL33C.glGetIntegeri_v(GL33C.GL_COLOR_WRITEMASK, 0, colorMask);
		boolean depthMask = GL33C.glGetBoolean(GL33C.GL_DEPTH_WRITEMASK);
		GL33C.glColorMaski(0, true, true, true, true);
		GL33C.glDepthMask(true);
		try {
			copy.run();
		} finally {
			GL33C.glColorMaski(0, colorMask[0] != 0, colorMask[1] != 0, colorMask[2] != 0, colorMask[3] != 0);
			GL33C.glDepthMask(depthMask);
		}
	}

	/** The OpenGL names, for a frame that was captured. Only reads what the render thread wrote before handing over. */
	ReaimGl.Textures textures(int copy, GpuTexture frame, boolean gui) {
		return new ReaimGl.Textures(name(frame), name(worlds[copy].getColorTexture()),
				name(worlds[copy].getDepthTexture()), gui ? name(guisOverBlack[copy].getColorTexture()) : 0,
				gui ? name(guisOverWhite[copy].getColorTexture()) : 0);
	}

	static int name(GpuTexture texture) {
		return ((GpuTextureInterface) texture).iris$getGlId();
	}

	@Override
	public String costs() {
		return String.format(Locale.ROOT, "capture on the GPU: depth %.3f, world %.3f, GUI %.3f ms",
				depthTimer.meanMillis(), worldTimer.meanMillis(), guiTimer.meanMillis());
	}

	@Override
	public void free() {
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
