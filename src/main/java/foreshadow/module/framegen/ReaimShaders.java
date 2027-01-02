package foreshadow.module.framegen;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** The shaders that re-aim a frame, in {@code resources/foreshadow/shaders}: what OpenGL and Vulkan have in common. */
final class ReaimShaders {
	/** In pixels. Small, because a tile is one piece of work and the GPU does many at once. */
	private static final int TILE = 16;
	/** In tiles. A surface that moves further than this between two poses is cut off at its front edge. */
	private static final int REACH = 4;
	private static final int MOST_STEPS = 32;
	/**
	 * Iris draws the hand into 0.4375 to 0.5625 of the depth range ({@code HandRenderer}: scale 0.125, OptiFine's
	 * convention for packs), also when it is reversed. With the near plane at 0.05 blocks, everything else that near is
	 * closer than 12 cm.
	 */
	private static final double HAND_DEPTH = 0.4375;

	private ReaimShaders() {
	}

	/** How many tiles this many pixels need. */
	static int tiles(int pixels) {
		return (pixels + TILE - 1) / TILE;
	}

	/** A shader with the constants put in behind its first line, which is the version. */
	static String withConstants(String shader, String... defined) {
		int line = shader.indexOf('\n') + 1;
		StringBuilder constants = new StringBuilder("#define TILE " + TILE + "\n#define REACH " + REACH
				+ "\n#define MOST_STEPS " + MOST_STEPS + "\n#define HAND_DEPTH " + HAND_DEPTH + "\n");
		for (String name : defined) {
			constants.append("#define ").append(name).append('\n');
		}
		return shader.substring(0, line) + constants + shader.substring(line);
	}

	static String source(String file) {
		try (InputStream stream = ReaimShaders.class.getResourceAsStream("/foreshadow/shaders/" + file)) {
			if (stream == null) {
				throw new IllegalStateException("shaders/" + file + " is not in the jar");
			}
			return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException exception) {
			throw new IllegalStateException("cannot read shaders/" + file, exception);
		}
	}
}
