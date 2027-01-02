package foreshadow.module.framegen;

import java.nio.file.Files;

import net.fabricmc.loader.api.FabricLoader;

/**
 * For the benchmark, which can only switch the shadow cache: with the file {@value #FILE} in the config folder, frame
 * generation is on from the start and runs only while the shadow cache is on too.
 */
public final class FrameGenSwitch {
	private static final String FILE = "foreshadow-frame-generation-experiment";
	public static final boolean FOLLOWS_SHADOW_CACHE =
			Files.exists(FabricLoader.getInstance().getConfigDir().resolve(FILE));

	private FrameGenSwitch() {
	}
}
