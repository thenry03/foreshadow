package foreshadow.module.framegen;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryUtil;

/**
 * Draws a captured frame as seen from another pose, with one full-screen triangle ({@code shaders/reaim.glsl}). Lives
 * in the presenter thread's context, where nobody else draws: no state is put back. OpenGL 3.3 core only.
 *
 * <p>Every pixel looks its own source up: it follows its ray from the nearest surface around it to infinity over the
 * captured depth and stops at the first surface. A mesh pushed forward would have to have a vertex per pixel to keep
 * the edges of leaves and grass straight. {@code shaders/nearest.frag} and {@code shaders/around.frag} find the nearest
 * surface around every tile once per captured frame, so that a pixel with nothing close by needs one or two steps.
 */
final class ReaimGl {
	/** OpenGL names. frame: as the game shows it; world: before the GUI; the GUI alone over black and over white. */
	record Textures(int frame, int world, int depth, int guiBlack, int guiWhite) {
	}

	/** In percent of all pixels: hand, sky, taken from another place, kept because the GUI capture did not fit. */
	record Shares(double hand, double sky, double moved, double kept) {
		@Override
		public String toString() {
			return String.format(Locale.ROOT, "%.1f %% hand, %.1f %% sky, %.1f %% moved, %.1f %% kept for the GUI", hand,
					sky, moved, kept);
		}
	}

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
	/** In a count one pixel stands for a square of this side. */
	private static final int COUNT_STRIDE = 16;
	private static final int CHANNELS = 4;
	private static final double PERCENT_OF_BYTE = 100.0 / 255;
	private static final String VERSION = "#version 330 core\n";
	private static final String[] SAMPLERS = { "frame", "world", "depth", "guiBlack", "guiWhite", "nearest", "around" };
	private static final int NEAREST_UNIT = 5;
	private static final int AROUND_UNIT = 6;

	private int vertexArray;
	private int nearestSampler;
	private int linearSampler;
	private int nearestProgram;
	private int aroundProgram;
	private int reaimProgram;
	private int nearestTexture;
	private int nearestFramebuffer;
	private int aroundTexture;
	private int aroundFramebuffer;
	private int countTexture;
	private int countFramebuffer;
	private int countBuffer;
	private boolean countWaiting;
	private int width;
	private int height;
	/** The captured frame the tiles belong to. */
	private long tiledFrame = -1;

	/**
	 * Compiles the shaders and makes the objects. The context stays as it is but for the program and the vertex array.
	 *
	 * @throws IllegalStateException with the driver's message if a shader does not compile.
	 */
	void create() {
		vertexArray = GL33C.glGenVertexArrays();
		nearestSampler = sampler(GL33C.GL_NEAREST);
		linearSampler = sampler(GL33C.GL_LINEAR);
		nearestProgram = program("nearest.frag", source("nearest.frag"));
		reaimProgram = program("reaim.frag", source("reaim.frag") + source("reaim.glsl"));
		nearestTexture = GL33C.glGenTextures();
		nearestFramebuffer = GL33C.glGenFramebuffers();
		aroundProgram = program("around.frag", source("around.frag"));
		aroundTexture = GL33C.glGenTextures();
		aroundFramebuffer = GL33C.glGenFramebuffers();
		countTexture = GL33C.glGenTextures();
		countFramebuffer = GL33C.glGenFramebuffers();
		countBuffer = GL33C.glGenBuffers();
	}

	/**
	 * Draws into the whole of a framebuffer that has the size of the captured frame.
	 *
	 * @param frame number of the captured frame, never the same for another content of the textures.
	 * @param gui whether the GUI was captured; without it the frame has none.
	 */
	void draw(int framebuffer, int newWidth, int newHeight, long frame, Textures textures, boolean gui, Reaim reaim) {
		GL33C.glBindVertexArray(vertexArray);
		int[] names = { textures.frame, textures.world, textures.depth, textures.guiBlack, textures.guiWhite,
				nearestTexture, aroundTexture };
		if (newWidth != width || newHeight != height) {
			resize(newWidth, newHeight);
		}
		for (int unit = 0; unit < names.length; unit++) {
			// bound again every time: that is what makes the other context's changes to a texture visible here
			GL33C.glActiveTexture(GL33C.GL_TEXTURE0 + unit);
			GL33C.glBindTexture(GL33C.GL_TEXTURE_2D, names[unit]);
			GL33C.glBindSampler(unit, unit <= 1 ? linearSampler : nearestSampler);
		}
		if (frame != tiledFrame) {
			tiledFrame = frame;
			GL33C.glViewport(0, 0, tiles(width), tiles(height));
			GL33C.glBindFramebuffer(GL33C.GL_DRAW_FRAMEBUFFER, nearestFramebuffer);
			GL33C.glUseProgram(nearestProgram);
			depthUniform(nearestProgram, reaim);
			GL33C.glDrawArrays(GL33C.GL_TRIANGLES, 0, 3);
			GL33C.glBindFramebuffer(GL33C.GL_DRAW_FRAMEBUFFER, aroundFramebuffer);
			GL33C.glUseProgram(aroundProgram);
			GL33C.glDrawArrays(GL33C.GL_TRIANGLES, 0, 3);
		}
		GL33C.glBindFramebuffer(GL33C.GL_DRAW_FRAMEBUFFER, framebuffer);
		GL33C.glViewport(0, 0, width, height);
		GL33C.glUseProgram(reaimProgram);
		depthUniform(reaimProgram, reaim);
		GL33C.glUniform1i(GL33C.glGetUniformLocation(reaimProgram, "gui"), gui ? 1 : 0);
		GL33C.glUniformMatrix3fv(GL33C.glGetUniformLocation(reaimProgram, "homography"), false, reaim.homography());
		GL33C.glUniform3fv(GL33C.glGetUniformLocation(reaimProgram, "translation"), reaim.translation());
		GL33C.glUniform1i(GL33C.glGetUniformLocation(reaimProgram, "stride"), 1);
		GL33C.glDrawArrays(GL33C.GL_TRIANGLES, 0, 3);
	}

	/**
	 * Counts what became of the pixels of the last {@link #draw}, right after it, on a coarse grid. The result is that
	 * of the count before, so that nothing waits for the GPU: leave some frames between two.
	 *
	 * @return the shares of the count before this one, or null for the first.
	 */
	Shares count() {
		int columns = width / COUNT_STRIDE;
		int rows = height / COUNT_STRIDE;
		GL33C.glBindBuffer(GL33C.GL_PIXEL_PACK_BUFFER, countBuffer);
		Shares before = countWaiting ? shares(columns * rows) : null;
		GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, countFramebuffer);
		GL33C.glViewport(0, 0, columns, rows);
		GL33C.glUniform1i(GL33C.glGetUniformLocation(reaimProgram, "stride"), COUNT_STRIDE);
		GL33C.glDrawArrays(GL33C.GL_TRIANGLES, 0, 3);
		GL33C.glReadPixels(0, 0, columns, rows, GL33C.GL_RGBA, GL33C.GL_UNSIGNED_BYTE, 0);
		GL33C.glBindBuffer(GL33C.GL_PIXEL_PACK_BUFFER, 0);
		countWaiting = true;
		return before;
	}

	private static Shares shares(int pixels) {
		byte[] bytes = new byte[pixels * CHANNELS];
		ByteBuffer read = MemoryUtil.memAlloc(bytes.length);
		try {
			GL33C.glGetBufferSubData(GL33C.GL_PIXEL_PACK_BUFFER, 0, read);
			read.get(0, bytes);
		} finally {
			MemoryUtil.memFree(read);
		}
		double[] sums = new double[CHANNELS];
		for (int i = 0; i < bytes.length; i++) {
			sums[i % CHANNELS] += (bytes[i] & 0xff) * PERCENT_OF_BYTE / pixels;
		}
		return new Shares(sums[0], sums[1], sums[2], sums[3]);
	}

	private static void depthUniform(int program, Reaim reaim) {
		GL33C.glUniform2f(GL33C.glGetUniformLocation(program, "depthToNearness"), reaim.depthOffset(),
				reaim.depthScale());
	}

	private static int tiles(int pixels) {
		return (pixels + TILE - 1) / TILE;
	}

	private void resize(int newWidth, int newHeight) {
		width = newWidth;
		height = newHeight;
		tiledFrame = -1;
		target(AROUND_UNIT, countTexture, countFramebuffer, GL33C.GL_RGBA8, width / COUNT_STRIDE, height / COUNT_STRIDE);
		target(NEAREST_UNIT, nearestTexture, nearestFramebuffer, GL33C.GL_RGBA16F, tiles(width), tiles(height));
		target(AROUND_UNIT, aroundTexture, aroundFramebuffer, GL33C.GL_RGBA16F, tiles(width), tiles(height));
		GL33C.glBindBuffer(GL33C.GL_PIXEL_PACK_BUFFER, countBuffer);
		GL33C.glBufferData(GL33C.GL_PIXEL_PACK_BUFFER,
				(long) (width / COUNT_STRIDE) * (height / COUNT_STRIDE) * CHANNELS, GL33C.GL_STREAM_READ);
		GL33C.glBindBuffer(GL33C.GL_PIXEL_PACK_BUFFER, 0);
		countWaiting = false;
	}

	private static void target(int unit, int texture, int framebuffer, int format, int columns, int rows) {
		GL33C.glActiveTexture(GL33C.GL_TEXTURE0 + unit);
		GL33C.glBindTexture(GL33C.GL_TEXTURE_2D, texture);
		GL33C.glTexImage2D(GL33C.GL_TEXTURE_2D, 0, format, columns, rows, 0, GL33C.GL_RGBA, GL33C.GL_FLOAT,
				(ByteBuffer) null);
		GL33C.glBindFramebuffer(GL33C.GL_DRAW_FRAMEBUFFER, framebuffer);
		GL33C.glFramebufferTexture2D(GL33C.GL_DRAW_FRAMEBUFFER, GL33C.GL_COLOR_ATTACHMENT0, GL33C.GL_TEXTURE_2D,
				texture, 0);
	}

	private static int sampler(int filter) {
		int sampler = GL33C.glGenSamplers();
		GL33C.glSamplerParameteri(sampler, GL33C.GL_TEXTURE_MIN_FILTER, filter);
		GL33C.glSamplerParameteri(sampler, GL33C.GL_TEXTURE_MAG_FILTER, filter);
		// the filter reaches a little beyond the edge of the captured frame: its last row or column goes on there
		GL33C.glSamplerParameteri(sampler, GL33C.GL_TEXTURE_WRAP_S, GL33C.GL_CLAMP_TO_EDGE);
		GL33C.glSamplerParameteri(sampler, GL33C.GL_TEXTURE_WRAP_T, GL33C.GL_CLAMP_TO_EDGE);
		return sampler;
	}

	/** Compiles a fragment shader with the full-screen triangle and ties its samplers to their texture units. */
	private static int program(String fragmentFile, String fragmentSource) {
		String constants = VERSION + "#define TILE " + TILE + "\n#define REACH " + REACH + "\n#define MOST_STEPS "
				+ MOST_STEPS + "\n#define HAND_DEPTH " + HAND_DEPTH + "\n";
		int vertex = shader(GL33C.GL_VERTEX_SHADER, "fullscreen.vert", source("fullscreen.vert"));
		int fragment = shader(GL33C.GL_FRAGMENT_SHADER, fragmentFile, fragmentSource.replace(VERSION, constants));
		int program = GL33C.glCreateProgram();
		GL33C.glAttachShader(program, vertex);
		GL33C.glAttachShader(program, fragment);
		GL33C.glLinkProgram(program);
		GL33C.glDeleteShader(vertex);
		GL33C.glDeleteShader(fragment);
		if (GL33C.glGetProgrami(program, GL33C.GL_LINK_STATUS) == GL33C.GL_FALSE) {
			throw new IllegalStateException(fragmentFile + " does not link: " + GL33C.glGetProgramInfoLog(program));
		}
		GL33C.glUseProgram(program);
		for (int unit = 0; unit < SAMPLERS.length; unit++) {
			// -1 for one this shader does not use, which OpenGL ignores
			GL33C.glUniform1i(GL33C.glGetUniformLocation(program, SAMPLERS[unit]), unit);
		}
		return program;
	}

	private static int shader(int type, String file, String source) {
		int shader = GL33C.glCreateShader(type);
		GL33C.glShaderSource(shader, source);
		GL33C.glCompileShader(shader);
		if (GL33C.glGetShaderi(shader, GL33C.GL_COMPILE_STATUS) == GL33C.GL_FALSE) {
			throw new IllegalStateException(file + " does not compile: " + GL33C.glGetShaderInfoLog(shader));
		}
		return shader;
	}

	private static String source(String file) {
		try (InputStream stream = ReaimGl.class.getResourceAsStream("/foreshadow/shaders/" + file)) {
			if (stream == null) {
				throw new IllegalStateException("shaders/" + file + " is not in the jar");
			}
			return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException exception) {
			throw new IllegalStateException("cannot read shaders/" + file, exception);
		}
	}

	/** Frees everything, in the context that made it. */
	void delete() {
		GL33C.glDeleteProgram(nearestProgram);
		GL33C.glDeleteProgram(reaimProgram);
		GL33C.glDeleteSamplers(nearestSampler);
		GL33C.glDeleteSamplers(linearSampler);
		GL33C.glDeleteProgram(aroundProgram);
		GL33C.glDeleteTextures(nearestTexture);
		GL33C.glDeleteTextures(aroundTexture);
		GL33C.glDeleteTextures(countTexture);
		GL33C.glDeleteFramebuffers(countFramebuffer);
		GL33C.glDeleteBuffers(countBuffer);
		GL33C.glDeleteFramebuffers(nearestFramebuffer);
		GL33C.glDeleteFramebuffers(aroundFramebuffer);
		GL33C.glDeleteVertexArrays(vertexArray);
	}
}
