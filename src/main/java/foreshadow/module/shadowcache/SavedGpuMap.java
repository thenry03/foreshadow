package foreshadow.module.shadowcache;

import java.util.ArrayList;
import java.util.List;

import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.irisshaders.iris.shadows.ShadowRenderTargets;
import net.irisshaders.iris.targets.RenderTarget;

/**
 * The saved map for Vulkan, made with Minecraft's own graphics interface. Its copies wait for the draws before them, and
 * Iris's for its own, so nothing has to be synchronised here. They are not allowed inside a render pass. Mistakes come
 * as exceptions, so no step returns a problem.
 */
final class SavedGpuMap implements MapCopy {
	private final GpuDevice device;
	private List<GpuTexture> sources = List.of();
	private List<GpuTexture> copies = List.of();
	/** The region of the shadow map the copies hold. */
	private MapRegion region;

	SavedGpuMap(GpuDevice device) {
		this.device = device;
	}

	@Override
	public String save(ShadowRenderTargets targets, MapRegion wanted) {
		save(texturesOf(targets), wanted);
		return null;
	}

	void save(List<GpuTexture> current, MapRegion wanted) {
		if (!wanted.equals(region) || !current.equals(sources)) {
			free();
			allocate(current, wanted);
		}
		for (int i = 0; i < sources.size(); i++) {
			copy(sources.get(i), region.start(), copies.get(i), 0);
		}
	}

	@Override
	public String restore() {
		for (int i = 0; i < sources.size(); i++) {
			copy(copies.get(i), 0, sources.get(i), region.start());
		}
		return null;
	}

	@Override
	public void copyDepth(ShadowRenderTargets targets) {
		copy(targets.getDepthTexture(), region.start(), targets.getDepthTextureNoTranslucents(), region.start());
	}

	@Override
	public void free() {
		// the game destroys them when the GPU is done with them
		copies.forEach(GpuTexture::close);
		copies = List.of();
		sources = List.of();
		region = null;
	}

	@Override
	public String describe() {
		return copies.isEmpty() ? "no copy" : copies.size() + " textures of " + region.size() + " x " + region.size();
	}

	private void allocate(List<GpuTexture> textures, MapRegion wanted) {
		region = wanted;
		sources = textures;
		// filled one by one, so that free() finds the first ones if a later one fails
		copies = new ArrayList<>();
		for (GpuTexture texture : textures) {
			copies.add(device.createTexture("Foreshadow saved shadow map",
					GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST, texture.getFormat(), region.size(),
					region.size(), 1, 1));
		}
	}

	/** Starts are the same in x and y. */
	private void copy(GpuTexture from, int fromStart, GpuTexture to, int toStart) {
		device.createCommandEncoder().copyTextureToTexture(from, to, 0, toStart, toStart, fromStart, fromStart,
				region.size(), region.size());
	}

	private static List<GpuTexture> texturesOf(ShadowRenderTargets targets) {
		List<GpuTexture> textures = new ArrayList<>();
		textures.add(targets.getDepthTexture());
		for (int i = 0; i < targets.getNumColorTextures(); i++) {
			// Iris makes only the colours the pack uses, the others stay null
			RenderTarget color = targets.get(i);
			if (color != null) {
				textures.add(color.getTextureView(false, false).texture());
			}
		}
		return textures;
	}
}
