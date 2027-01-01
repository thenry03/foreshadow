package foreshadow.module.shadowcache;

import java.util.Arrays;
import java.util.stream.IntStream;

import com.mojang.renderpearl.api.textures.GpuTexture;
import net.irisshaders.iris.mixinterface.GpuTextureInterface;
import net.irisshaders.iris.shadows.ShadowRenderTargets;
import net.irisshaders.iris.targets.RenderTarget;
import org.lwjgl.opengl.ARBCopyImage;
import org.lwjgl.opengl.ARBDirectStateAccess;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GLCapabilities;

/**
 * Copies of a region of the shadow map's textures with only the opaque terrain in them: the depth and every shadow
 * colour.
 *
 * <p>{@code glCopyImageSubData} between textures of the same format, as Iris itself copies this depth. No call here
 * changes a binding, so neither the game's nor Iris's cached state is touched. Both extensions are asked for at run
 * time: the game's context is OpenGL 3.3. Render thread.
 */
final class SavedMap {
	private static final int LEVELS = 1;
	/** OpenGL keeps one flag per kind of error; a lost context may report errors for ever. */
	private static final int MAX_DRAINED_ERRORS = 16;

	private int[] sources = {};
	private int[] copies = {};
	/** The region of the shadow map the copies hold. */
	private MapRegion region;
	private boolean restoreChecked;

	/**
	 * Saves what is in the shadow map now. Allocates on first use and when the pack's targets change.
	 *
	 * @return null, or why the map cannot be saved.
	 */
	String save(ShadowRenderTargets targets, MapRegion wanted) {
		int[] current = texturesOf(targets);
		if (wanted.equals(region) && Arrays.equals(current, sources)) {
			copyOut();
			return null;
		}
		String missing = missingFunction(GL.getCapabilities());
		if (missing != null) {
			return missing;
		}
		drainErrors();
		free();
		allocate(current, wanted);
		copyOut();
		return problem("saving");
	}

	/**
	 * Puts the saved terrain back into the shadow map.
	 *
	 * @return null, or what went wrong.
	 */
	String restore() {
		if (restoreChecked) {
			copyBack();
			return null;
		}
		drainErrors();
		copyBack();
		restoreChecked = true;
		return problem("restoring");
	}

	/**
	 * Copies the depth of the region to the depth without water, as Iris does with the whole map.
	 */
	void copyDepth(ShadowRenderTargets targets) {
		copy(glId(targets.getDepthTexture()), region.start(), glId(targets.getDepthTextureNoTranslucents()),
				region.start());
	}

	void free() {
		if (copies.length > 0) {
			GL11C.glDeleteTextures(copies);
		}
		copies = new int[0];
		sources = new int[0];
		region = null;
		restoreChecked = false;
	}

	String describe() {
		return copies.length == 0 ? "no copy" : copies.length + " textures of " + region.size() + " x " + region.size();
	}

	private void allocate(int[] textures, MapRegion wanted) {
		region = wanted;
		sources = textures;
		copies = new int[textures.length];
		for (int i = 0; i < textures.length; i++) {
			int format = ARBDirectStateAccess.glGetTextureLevelParameteri(textures[i], 0,
					GL11C.GL_TEXTURE_INTERNAL_FORMAT);
			copies[i] = ARBDirectStateAccess.glCreateTextures(GL11C.GL_TEXTURE_2D);
			ARBDirectStateAccess.glTextureStorage2D(copies[i], LEVELS, format, region.size(), region.size());
		}
	}

	private void copyOut() {
		for (int i = 0; i < sources.length; i++) {
			copy(sources[i], region.start(), copies[i], 0);
		}
	}

	private void copyBack() {
		for (int i = 0; i < sources.length; i++) {
			copy(copies[i], 0, sources[i], region.start());
		}
	}

	/** Starts are the same in x and y. */
	private void copy(int from, int fromStart, int to, int toStart) {
		ARBCopyImage.glCopyImageSubData(from, GL11C.GL_TEXTURE_2D, 0, fromStart, fromStart, 0, to, GL11C.GL_TEXTURE_2D,
				0, toStart, toStart, 0, region.size(), region.size(), 1);
	}

	private static int glId(GpuTexture texture) {
		return ((GpuTextureInterface) texture).iris$getGlId();
	}

	private static int[] texturesOf(ShadowRenderTargets targets) {
		IntStream.Builder textures = IntStream.builder().add(glId(targets.getDepthTexture()));
		for (int i = 0; i < targets.getNumColorTextures(); i++) {
			// Iris makes only the colours the pack uses, the others stay null
			RenderTarget color = targets.get(i);
			if (color != null) {
				textures.add(glId(color.getTextureView(false, false).texture()));
			}
		}
		return textures.build().toArray();
	}

	/** What the driver lacks, or null. */
	static String missingFunction(GLCapabilities capabilities) {
		if (capabilities.glCopyImageSubData == 0) {
			return "the driver has no glCopyImageSubData";
		}
		return capabilities.glCreateTextures == 0 || capabilities.glTextureStorage2D == 0
				|| capabilities.glGetTextureLevelParameteriv == 0 ? "the driver has no direct state access" : null;
	}

	/** Errors that other code left behind are not this class's. */
	private static void drainErrors() {
		int drained = 0;
		while (drained < MAX_DRAINED_ERRORS && GL11C.glGetError() != GL11C.GL_NO_ERROR) {
			drained++;
		}
	}

	private static String problem(String step) {
		int error = GL11C.glGetError();
		return error == GL11C.GL_NO_ERROR ? null : "OpenGL error 0x" + Integer.toHexString(error) + " after " + step;
	}
}
