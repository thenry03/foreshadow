package foreshadow.module.framegen;

import java.nio.file.Files;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Whether this player asked for the experiment: then the file {@value #FILE} is in the config folder. Read before the
 * mixins are applied, so this class must not touch the game's.
 */
public final class FrameGenSwitch {
	private static final String FILE = "foreshadow-frame-generation-experiment";
	public static final boolean REQUESTED = Files.exists(FabricLoader.getInstance().getConfigDir().resolve(FILE));

	private FrameGenSwitch() {
	}
}
