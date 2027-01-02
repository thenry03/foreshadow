package foreshadow.module.framegen;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;

import org.joml.Matrix4d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector4d;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.sdl.SDLError;
import org.lwjgl.sdl.SDLInit;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.system.MemoryUtil;

/**
 * Runs the re-aiming shaders on the real driver without the game: a hidden window, and a made-up scene that a shader
 * draws exactly from any pose, with depth, a hand and a GUI. The scene is captured at one pose, re-aimed to another and
 * compared with the scene drawn there. Not a JUnit test, because it needs a GPU. Every motion prints the mean error
 * of all colour values (of 255) and the share of pixels off by more than 4/255, first for the re-aimed frame and then
 * for the captured one shown unchanged. Without motion the two must be the same picture, bit by bit.
 *
 * <p>Argument: a folder for the pictures of every motion (wanted, re-aimed), or none.
 */
final class ReaimWindowCheck {
	private static final int WIDTH = 1920;
	private static final int HEIGHT = 1200;
	private static final int TOLERANCE = 4;
	private static final double NEAR = 0.05;
	private static final double FAR = 2048;
	private static final int WORLD = 0;
	private static final int FRAME = 1;
	private static final int GUI_BLACK = 2;
	private static final int GUI_WHITE = 3;
	private static final int TIMED_DRAWS = 100;
	/** In pixels: how far "beside the hand" goes, and the strips at the left and right edge. */
	private static final int BESIDE = 96;
	private static final int STRIP = 64;
	/** Magenta and green: what differs outside the hand between the two pictures has been taken from the hand. */
	private static final float[][] HAND_COLOURS = { { 1, 0, 1 }, { 0, 1, 0 } };
	/** An eighth of the hand's colour, and in how many pixels per motion the filter may take that much. */
	private static final int LEAK = 32;
	private static final int MOST_LEAKS = 40;
	/** Every motion must leave less than this share of the error of the unchanged frame. */
	private static final double MOST_LEFT = 0.2;
	/** A turn of 0.8 degrees must leave less than this share of the error of the unchanged frame beside the hand. */
	private static final double MOST_LEFT_BESIDE = 0.2;
	/**
	 * Change between the columns at the edge the same turn goes to, as a share of the true picture's: 0.75 as it should be,
	 * 0.2 to 0.4 if the last column is stretched, 2 if the strip is black.
	 */
	private static final double LEAST_EDGE_DETAIL = 0.55;
	private static final double MOST_EDGE_DETAIL = 1.5;
	/** Rows of ground at the right edge, above the hand. */
	private static final int GROUND_FROM = 420;
	private static final int GROUND_TO = 560;
	private static final int EDGE = 32;
	/** What a pixel may lie outside the range of the true ones around it. */
	private static final int HALO = 6;
	/** In percent of all pixels, for a turn: 0.29 without the limit in worldAt(). */
	private static final double MOST_HALOS = 0.2;
	/** For a fast step aside: 2.36 with lines of the poles' colour in the background they hid. */
	private static final double MOST_AT_POLES = 2.2;
	/** In percent of all pixels: where rounding sends the two versions to different sides of an edge. */
	private static final double MOST_UNLIKE = 0.1;
	/** Around the thin poles in the picture, above the near box and away from the hand. */
	private static final int POLES_LEFT = 200;
	private static final int POLES_RIGHT = 1300;
	private static final int POLES_BOTTOM = 300;
	private static final int POLES_TOP = 760;

	private static final String SCENE_VERTEX = """
			#version 330 core
			void main() {
				gl_Position = vec4(gl_VertexID == 1 ? 3.0 : -1.0, gl_VertexID == 2 ? 3.0 : -1.0, 0.0, 1.0);
			}
			""";

	/** Rays against a ground, boxes from 1.5 to 200 blocks away and poles 5 cm thick; directions reach 1 block ahead. */
	private static final String SCENE_FRAGMENT = """
			#version 330 core
			uniform vec3 eye;
			uniform vec3 corner;
			uniform vec3 right;
			uniform vec3 up;
			uniform vec2 depthToNearness;
			uniform int target;
			uniform vec3 handColor;
			out vec4 color;
			vec3 paint(vec3 at, float distance) {
				float fade = 1.0 / (1.0 + distance * distance * 0.002);
				vec3 wave = sin(at * 7.0) + 0.5 * sin(at.yzx * 17.0 + 1.0);
				return 0.45 + fade * 0.2 * vec3(wave.x + wave.z, wave.y - wave.z, wave.x * wave.y) + 0.1 * sin(at * 0.3);
			}
			void box(vec3 ray, vec3 low, vec3 high, vec3 tint, inout float nearest, inout vec3 found) {
				vec3 one = (low - eye) / ray;
				vec3 other = (high - eye) / ray;
				vec3 entries = min(one, other);
				vec3 exits = max(one, other);
				float entry = max(entries.x, max(entries.y, entries.z));
				if (entry > 0.05 && entry < nearest && entry <= min(exits.x, min(exits.y, exits.z))) {
					nearest = entry;
					found = paint(eye + ray * entry, entry) * tint;
				}
			}
			void main() {
				vec2 place = gl_FragCoord.xy / vec2(1920.0, 1200.0);
				vec3 ray = corner + place.x * right + place.y * up;
				vec3 found = mix(vec3(0.75, 0.85, 0.95), vec3(0.3, 0.5, 0.9), clamp(normalize(ray).y * 2.0, 0.0, 1.0));
				float nearest = 1e9;
				if (ray.y < 0.0) {
					nearest = -eye.y / ray.y;
					found = mix(paint(eye + ray * nearest, nearest), found, clamp(nearest / 400.0, 0.0, 1.0));
				}
				box(ray, vec3(-1.2, 0.0, -3.0), vec3(-0.4, 1.2, -2.2), vec3(1.2, 0.8, 0.7), nearest, found);
				box(ray, vec3(1.0, 0.0, -6.0), vec3(2.5, 3.0, -4.5), vec3(0.7, 1.1, 0.8), nearest, found);
				box(ray, vec3(-6.0, 0.0, -14.0), vec3(-2.0, 5.0, -10.0), vec3(0.8, 0.8, 1.2), nearest, found);
				box(ray, vec3(8.0, 0.0, -40.0), vec3(20.0, 16.0, -30.0), vec3(1.1, 1.1, 0.7), nearest, found);
				box(ray, vec3(-60.0, 0.0, -200.0), vec3(-20.0, 40.0, -160.0), vec3(1.0, 0.7, 0.9), nearest, found);
				for (int i = 0; i < 8; i++) {
					float x = -2.0 + 0.6 * float(i);
					box(ray, vec3(x, 0.0, -4.0), vec3(x + 0.05, 1.8, -3.95), vec3(0.4, 0.9, 0.3), nearest, found);
				}
				float depth = nearest > 1e8 ? 1.0 : (depthToNearness.y / nearest - depthToNearness.x) * 0.5 + 0.5;
				// a torch's glow stays with the hand
				vec2 toTip = (place - vec2(0.85, 0.35)) * vec2(1920.0, 1200.0);
				found += 0.5 * vec3(1.0, 0.7, 0.2) * exp(-length(toTip) / 80.0);
				if (place.x > 0.7 && place.y < 0.35 - 0.5 * abs(place.x - 0.85)) {
					depth = 0.52;
					found = handColor;
				}
				// reversed, as the game keeps it
				gl_FragDepth = 1.0 - depth;
				// as on a render target of 8 bits, which is what a GUI is blended with
				vec3 under = target == 2 ? vec3(0.0) : target == 3 ? vec3(1.0) : round(clamp(found, 0.0, 1.0) * 255.0) / 255.0;
				if (target > 0) {
					if (place.y < 0.08 && abs(place.x - 0.5) < 0.2) {
						under = mix(under, vec3(0.2, 0.2, 0.25), 0.6);
					}
					if (max(abs(place.x - 0.5) * 1.6, abs(place.y - 0.5)) < 0.008) {
						under = 1.0 - under;
					}
				}
				color = vec4(under, 1.0);
			}
			""";

	private static int sceneProgram;
	private static int[] textures;
	private static int depthTexture;
	private static int depthCopy;
	private static int depthFramebuffer;
	private static int[] framebuffers;

	private ReaimWindowCheck() {
	}

	/** A camera as the game has it: with a shader pack, view bobbing is part of the view and moves the eye. */
	private record Shot(Vector3d camera, Matrix4d view, Matrix4d projection) {
		CameraPose pose() {
			Quaterniond rotation = new Quaterniond().setFromNormalized(view);
			Vector3d shift = rotation.transformInverse(view.getTranslation(new Vector3d()));
			return new CameraPose(0, 0, new Vector3d(camera).sub(shift), rotation, projection);
		}
	}

	private record Motion(String name, double yaw, double pitch, double x, double y, double z, double bob) {
	}

	public static void main(String[] arguments) throws IOException {
		if (!SDLInit.SDL_Init(SDLInit.SDL_INIT_VIDEO)) {
			throw new IllegalStateException(SDLError.SDL_GetError());
		}
		SDLVideo.SDL_GL_SetAttribute(SDLVideo.SDL_GL_CONTEXT_MAJOR_VERSION, 3);
		SDLVideo.SDL_GL_SetAttribute(SDLVideo.SDL_GL_CONTEXT_MINOR_VERSION, 3);
		SDLVideo.SDL_GL_SetAttribute(SDLVideo.SDL_GL_CONTEXT_PROFILE_MASK, SDLVideo.SDL_GL_CONTEXT_PROFILE_CORE);
		long window = SDLVideo.SDL_CreateWindow("Foreshadow re-aim check", 64, 64,
				SDLVideo.SDL_WINDOW_OPENGL | SDLVideo.SDL_WINDOW_HIDDEN);
		long context = SDLVideo.SDL_GL_CreateContext(window);
		SDLVideo.SDL_GL_SetAttribute(SDLVideo.SDL_GL_SHARE_WITH_CURRENT_CONTEXT, 1);
		long secondContext = SDLVideo.SDL_GL_CreateContext(window);
		if (context == 0 || secondContext == 0 || !SDLVideo.SDL_GL_MakeCurrent(window, context)) {
			throw new IllegalStateException(SDLError.SDL_GetError());
		}
		GL.createCapabilities();
		String renderer = GL33C.glGetString(GL33C.GL_RENDERER);
		System.out.println(renderer + ", " + WIDTH + "x" + HEIGHT);
		makeTargets();
		System.out.printf(Locale.ROOT, "copy of a picture %.3f ms, of the depth %.3f ms%n", millis(() -> {
			GL33C.glBindFramebuffer(GL33C.GL_READ_FRAMEBUFFER, framebuffers[WORLD]);
			GL33C.glBindFramebuffer(GL33C.GL_DRAW_FRAMEBUFFER, framebuffers[FRAME]);
			GL33C.glBlitFramebuffer(0, 0, WIDTH, HEIGHT, 0, 0, WIDTH, HEIGHT, GL33C.GL_COLOR_BUFFER_BIT, GL33C.GL_NEAREST);
		}), millis(ReaimWindowCheck::copyDepth));
		sceneProgram = sceneProgram();
		ReaimGl reaimGl = new ReaimGl();
		reaimGl.create();

		// 8 ms: 100 degrees/s and 400 degrees/s, sprinting (5.6 blocks/s) and flying fast (22 blocks/s)
		List<Motion> motions = List.of(new Motion("none", 0, 0, 0, 0, 0, 0), new Motion("turn", 0.8, 0.2, 0, 0, 0, 0),
				new Motion("flick", 3.2, 1, 0, 0, 0, 0), new Motion("flick-left", -3.2, -1, 0, 0, 0, 0),
				new Motion("spin", 14, 0, 0, 0, 0, 0), new Motion("strafe", 0, 0, 0.045, 0, 0, 0),
				new Motion("strafe-fast", 0, 0, 0.18, 0, 0, 0), new Motion("forward", 0, 0, 0, 0, -0.045, 0),
				new Motion("forward-fast", 0, 0, 0, 0, -0.18, 0), new Motion("backward-fast", 0, 0, 0, 0, 0.18, 0),
				new Motion("rise", 0, 0, 0, 0.06, 0, 0), new Motion("all", 0.8, 0.2, 0.045, 0.01, -0.045, 0.01));
		boolean stillIsExact = false;
		boolean sameFromSecond = true;
		boolean sharesFit = true;
		long mostLeaks = 0;
		boolean allFit = true;
		boolean besideFits = false;
		boolean edgeFits = false;
		boolean cleanAtOutlines = true;
		boolean twinFits = true;
		ReaimVulkanTwin[] twins = { new ReaimVulkanTwin(renderer, WIDTH, HEIGHT, false),
				new ReaimVulkanTwin(renderer, WIDTH, HEIGHT, true) };
		// in steps that leave numbers below it for the timed draws
		long frame = 0;
		for (Motion motion : motions) {
			Shot captured = shot(new Motion("", 5, -4, 0.1, 1.62, 0, 0.02));
			Shot wanted = shot(new Motion("", 5 + motion.yaw, -4 + motion.pitch, 0.1 + motion.x,
					1.62 + motion.y, motion.z, 0.02 + motion.bob));
			for (int target = WORLD; target <= GUI_WHITE; target++) {
				drawScene(target, target, captured, true);
			}
			byte[] unchanged = read(FRAME);
			copyDepth();
			ReaimGl.Textures source = new ReaimGl.Textures(textures[FRAME], textures[WORLD], depthCopy,
					textures[GUI_BLACK], textures[GUI_WHITE]);
			GL33C.glDisable(GL33C.GL_DEPTH_TEST);
			Reaim reaim = Reaim.of(captured.pose(), wanted.pose());
			long timedFrame = frame += 2 * TIMED_DRAWS;
			double again = millis(() -> reaimGl.draw(framebuffers[4], WIDTH, HEIGHT, timedFrame, source, true, reaim));
			// a new frame every time: the tiles are made again
			double first = millis(new Runnable() {
				private long next = timedFrame;

				@Override
				public void run() {
					reaimGl.draw(framebuffers[4], WIDTH, HEIGHT, --next, source, true, reaim);
				}
			});
			// the first count has no result yet
			reaimGl.count();
			ReaimGl.Shares shares = reaimGl.count();
			sharesFit &= shares.hand() > 5 && shares.hand() < 15 && shares.sky() > 20 && shares.sky() < 60
					&& (motion.name.equals("none") ? shares.moved() == 0 : shares.moved() > 40) && shares.kept() < 0.1;
			byte[] aimed = read(4);
			GL33C.glFinish();
			require(SDLVideo.SDL_GL_MakeCurrent(window, secondContext));
			drawFromSecondContext(source, reaim);
			require(SDLVideo.SDL_GL_MakeCurrent(window, context));
			sameFromSecond &= Arrays.equals(aimed, read(4));
			List<byte[]> pictures = List.of(unchanged, read(WORLD), readDepth(), read(GUI_BLACK), read(GUI_WHITE));
			String[] likeness = new String[twins.length];
			for (int i = 0; i < twins.length; i++) {
				byte[] twin = twins[i].draw(pictures, i == 1, reaim);
				double unlike = percentUnlike(aimed, twin);
				twinFits &= motion.name.equals("none") ? Arrays.equals(aimed, twin) : unlike < MOST_UNLIKE;
				likeness[i] = String.format(Locale.ROOT, "%s, more than 1 off %.3f %%", difference(aimed, twin), unlike);
			}
			drawScene(5, FRAME, wanted, false);
			byte[] truth = read(5);
			stillIsExact |= motion.name.equals("none") && Arrays.equals(aimed, truth);
			System.out.printf(Locale.ROOT, "%-14s re-aimed %s | unchanged %s | %.3f ms, as a new frame %.3f%n", motion.name,
					difference(aimed, truth), difference(unchanged, truth), again, first);
			System.out.printf(Locale.ROOT, "%14s %s%n", "", shares);
			System.out.printf(Locale.ROOT, "%14s Vulkan against OpenGL: %s | as BGRA: %s%n", "", likeness[0], likeness[1]);
			for (int target = WORLD; target <= GUI_WHITE; target++) {
				drawScene(target, target, captured, true, HAND_COLOURS[1]);
			}
			GL33C.glDisable(GL33C.GL_DEPTH_TEST);
			reaimGl.draw(framebuffers[4], WIDTH, HEIGHT, frame++, source, true, reaim);
			long leaks = leaksOutsideTheHand(aimed, read(4));
			mostLeaks = Math.max(mostLeaks, leaks);
			allFit &= motion.name.equals("none")
					|| mean(aimed, truth, i -> true) < MOST_LEFT * mean(unchanged, truth, i -> true);
			double beside = meanBeside(aimed, truth) / meanBeside(unchanged, truth);
			besideFits |= motion.name.equals("turn") && beside < MOST_LEFT_BESIDE;
			double detail = edgeDetail(aimed) / edgeDetail(truth);
			edgeFits |= motion.name.equals("turn") && detail > LEAST_EDGE_DETAIL && detail < MOST_EDGE_DETAIL;
			double halos = halos(aimed, truth);
			double atPoles = meanAtPoles(aimed, truth);
			cleanAtOutlines &= !(motion.name.equals("turn") && halos > MOST_HALOS)
					&& !(motion.name.equals("strafe-fast") && atPoles > MOST_AT_POLES);
			System.out.printf(Locale.ROOT, "%14s beside the hand %.2f, unchanged %.2f | left and right edge %.2f, unchanged %.2f"
					+ " | edge detail %.2f | taken from the hand: %d pixels | halos %.3f %% | at the poles %.2f%n", "", meanBeside(aimed, truth),
					meanBeside(unchanged, truth), meanAtEdges(aimed, truth), meanAtEdges(unchanged, truth), detail, leaks,
					halos, atPoles);
			if (arguments.length > 0) {
				save(truth, new File(arguments[0], motion.name + "-wanted.png"));
				save(aimed, new File(arguments[0], motion.name + "-reaimed.png"));
			}
		}
		boolean timerFits = timerFits();
		reaimGl.delete();
		int error = GL33C.glGetError();
		System.out.printf(Locale.ROOT, "Vulkan on %s: %.3f ms, as a new frame %.3f%n", twins[0].card, twins[0].againMillis(),
				twins[0].asNewMillis());
		System.out.println("without motion identical: " + stillIsExact + ", from the second context the same: "
				+ sameFromSecond + ", shares as expected: " + sharesFit + ", most pixels taken from the hand: " + mostLeaks
				+ ", every motion " + (allFit ? "right" : "WRONG")
				+ ", beside the hand " + (besideFits ? "right" : "WRONG") + ", edge " + (edgeFits ? "right" : "WRONG")
				+ ", outlines " + (cleanAtOutlines ? "right" : "WRONG") + ", timer " + (timerFits ? "right" : "WRONG")
				+ ", Vulkan " + (twinFits ? "right" : "WRONG") + ", GL error " + error);
		SDLVideo.SDL_DestroyWindow(window);
		SDLInit.SDL_Quit();
		boolean pictureFits = allFit && mostLeaks <= MOST_LEAKS && besideFits && edgeFits && cleanAtOutlines && timerFits
				&& twinFits;
		System.exit(stillIsExact && sameFromSecond && sharesFit && pictureFits && error == GL33C.GL_NO_ERROR ? 0 : 1);
	}

	/** {@link GpuTimer} against the other kind of query. */
	private static boolean timerFits() {
		GpuTimer timer = new GpuTimer();
		double expected = millis(ReaimWindowCheck::copyDepth);
		for (int i = 0; i < TIMED_DRAWS; i++) {
			timer.begin();
			copyDepth();
			timer.end();
			GL33C.glFinish();
		}
		timer.begin();
		timer.delete();
		return timer.meanMillis() > 0.5 * expected && timer.meanMillis() < 2 * expected;
	}

	/** The median time the GPU takes. */
	private static double millis(Runnable work) {
		double[] millis = new double[TIMED_DRAWS];
		int query = GL33C.glGenQueries();
		// the first ones only wake the GPU up
		for (int i = -TIMED_DRAWS; i < TIMED_DRAWS; i++) {
			GL33C.glBeginQuery(GL33C.GL_TIME_ELAPSED, query);
			work.run();
			GL33C.glEndQuery(GL33C.GL_TIME_ELAPSED);
			millis[Math.max(i, 0)] = GL33C.glGetQueryObjectui64(query, GL33C.GL_QUERY_RESULT) / 1e6;
		}
		GL33C.glDeleteQueries(query);
		Arrays.sort(millis);
		return millis[TIMED_DRAWS / 2];
	}

	private static void require(boolean worked) {
		if (!worked) {
			throw new IllegalStateException(SDLError.SDL_GetError());
		}
	}

	/** As the presenter does: a context that only shares the textures, with a renderer of its own. */
	private static void drawFromSecondContext(ReaimGl.Textures source, Reaim reaim) {
		int framebuffer = GL33C.glGenFramebuffers();
		GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, framebuffer);
		GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_COLOR_ATTACHMENT0, GL33C.GL_TEXTURE_2D,
				textures[4], 0);
		GL33C.glClear(GL33C.GL_COLOR_BUFFER_BIT);
		ReaimGl own = new ReaimGl();
		own.create();
		own.draw(framebuffer, WIDTH, HEIGHT, 0, source, true, reaim);
		own.delete();
		GL33C.glDeleteFramebuffers(framebuffer);
		GL33C.glFinish();
		int error = GL33C.glGetError();
		if (error != GL33C.GL_NO_ERROR) {
			throw new IllegalStateException("OpenGL error " + error + " in the second context");
		}
	}

	private static Shot shot(Motion place) {
		Matrix4d view = new Matrix4d().translate(place.bob, -place.bob, 0).rotateZ(place.bob)
				.rotateX(Math.toRadians(-place.pitch)).rotateY(Math.toRadians(place.yaw));
		return new Shot(new Vector3d(place.x, place.y, place.z), view,
				new Matrix4d().perspective(Math.toRadians(70), (double) WIDTH / HEIGHT, NEAR, FAR));
	}

	/** On its own way from the pose to the rays, through the inverse of the whole matrix. */
	private static void drawScene(int framebuffer, int target, Shot shot, boolean withDepth) {
		drawScene(framebuffer, target, shot, withDepth, HAND_COLOURS[0]);
	}

	private static void drawScene(int framebuffer, int target, Shot shot, boolean withDepth, float[] handColour) {
		Matrix4d inverse = new Matrix4d(shot.projection).mul(shot.view).invert();
		Vector4d eye = inverse.transform(new Vector4d(0, 0, 1, 0));
		Vector3d eyePlace = new Vector3d(eye.x, eye.y, eye.z).div(eye.w);
		Vector3d ahead = unproject(inverse, 0, 0).sub(eyePlace);
		Vector3d corner = unproject(inverse, -1, -1).sub(eyePlace);
		Vector3d right = unproject(inverse, 1, -1).sub(eyePlace).sub(corner);
		Vector3d up = unproject(inverse, -1, 1).sub(eyePlace).sub(corner);
		// the points lie on one plane across the view; scaled to 1 block ahead
		double distance = ahead.length();
		Vector3d world = new Vector3d(shot.camera).add(eyePlace);
		GL33C.glUseProgram(sceneProgram);
		uniform("eye", world);
		uniform("corner", corner.div(distance));
		uniform("right", right.div(distance));
		uniform("up", up.div(distance));
		GL33C.glUniform2f(GL33C.glGetUniformLocation(sceneProgram, "depthToNearness"),
				(float) (-(FAR + NEAR) / (FAR - NEAR)), (float) (-2 * FAR * NEAR / (FAR - NEAR)));
		GL33C.glUniform1i(GL33C.glGetUniformLocation(sceneProgram, "target"), target);
		GL33C.glUniform3fv(GL33C.glGetUniformLocation(sceneProgram, "handColor"), handColour);
		GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, framebuffers[framebuffer]);
		GL33C.glViewport(0, 0, WIDTH, HEIGHT);
		if (withDepth) {
			GL33C.glEnable(GL33C.GL_DEPTH_TEST);
			GL33C.glDepthFunc(GL33C.GL_ALWAYS);
		}
		GL33C.glDrawArrays(GL33C.GL_TRIANGLES, 0, 3);
	}

	private static Vector3d unproject(Matrix4d inverse, double x, double y) {
		Vector4d point = inverse.transform(new Vector4d(x, y, 0, 1));
		return new Vector3d(point.x, point.y, point.z).div(point.w);
	}

	private static void uniform(String name, Vector3d value) {
		GL33C.glUniform3f(GL33C.glGetUniformLocation(sceneProgram, name), (float) value.x, (float) value.y,
				(float) value.z);
	}

	private static void makeTargets() {
		GL33C.glBindVertexArray(GL33C.glGenVertexArrays());
		depthTexture = texture(GL33C.GL_DEPTH_COMPONENT32F, GL33C.GL_DEPTH_COMPONENT, GL33C.GL_FLOAT);
		depthCopy = texture(GL33C.GL_DEPTH_COMPONENT32F, GL33C.GL_DEPTH_COMPONENT, GL33C.GL_FLOAT);
		depthFramebuffer = GL33C.glGenFramebuffers();
		GL33C.glBindFramebuffer(GL33C.GL_DRAW_FRAMEBUFFER, depthFramebuffer);
		GL33C.glFramebufferTexture2D(GL33C.GL_DRAW_FRAMEBUFFER, GL33C.GL_DEPTH_ATTACHMENT, GL33C.GL_TEXTURE_2D,
				depthCopy, 0);
		GL33C.glDrawBuffer(GL33C.GL_NONE);
		textures = new int[6];
		framebuffers = new int[6];
		for (int i = 0; i < textures.length; i++) {
			textures[i] = texture(GL33C.GL_RGBA8, GL33C.GL_RGBA, GL33C.GL_UNSIGNED_BYTE);
			framebuffers[i] = GL33C.glGenFramebuffers();
			GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, framebuffers[i]);
			GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_COLOR_ATTACHMENT0, GL33C.GL_TEXTURE_2D,
					textures[i], 0);
			if (i == WORLD) {
				GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_DEPTH_ATTACHMENT, GL33C.GL_TEXTURE_2D,
						depthTexture, 0);
			}
		}
	}

	/** The shaders read a copy, as in the game. */
	private static void copyDepth() {
		GL33C.glBindFramebuffer(GL33C.GL_READ_FRAMEBUFFER, framebuffers[WORLD]);
		GL33C.glBindFramebuffer(GL33C.GL_DRAW_FRAMEBUFFER, depthFramebuffer);
		GL33C.glBlitFramebuffer(0, 0, WIDTH, HEIGHT, 0, 0, WIDTH, HEIGHT, GL33C.GL_DEPTH_BUFFER_BIT, GL33C.GL_NEAREST);
	}

	private static int texture(int internalFormat, int format, int type) {
		int texture = GL33C.glGenTextures();
		GL33C.glBindTexture(GL33C.GL_TEXTURE_2D, texture);
		GL33C.glTexImage2D(GL33C.GL_TEXTURE_2D, 0, internalFormat, WIDTH, HEIGHT, 0, format, type, (ByteBuffer) null);
		return texture;
	}

	private static int sceneProgram() {
		int program = GL33C.glCreateProgram();
		List<Integer> shaders = new ArrayList<>();
		shaders.add(shader(GL33C.GL_VERTEX_SHADER, SCENE_VERTEX));
		shaders.add(shader(GL33C.GL_FRAGMENT_SHADER, SCENE_FRAGMENT));
		shaders.forEach(shader -> GL33C.glAttachShader(program, shader));
		GL33C.glLinkProgram(program);
		if (GL33C.glGetProgrami(program, GL33C.GL_LINK_STATUS) == GL33C.GL_FALSE) {
			throw new IllegalStateException(shaders.stream().map(GL33C::glGetShaderInfoLog).toList().toString());
		}
		return program;
	}

	private static int shader(int type, String source) {
		int shader = GL33C.glCreateShader(type);
		GL33C.glShaderSource(shader, source);
		GL33C.glCompileShader(shader);
		return shader;
	}

	private static byte[] read(int framebuffer) {
		ByteBuffer buffer = MemoryUtil.memAlloc(WIDTH * HEIGHT * 4);
		try {
			GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, framebuffers[framebuffer]);
			GL33C.glReadPixels(0, 0, WIDTH, HEIGHT, GL33C.GL_RGBA, GL33C.GL_UNSIGNED_BYTE, buffer);
			byte[] pixels = new byte[buffer.capacity()];
			buffer.get(0, pixels);
			return pixels;
		} finally {
			MemoryUtil.memFree(buffer);
		}
	}

	/** Top of the range 1, as the game keeps it. */
	private static byte[] readDepth() {
		ByteBuffer buffer = MemoryUtil.memAlloc(WIDTH * HEIGHT * Float.BYTES);
		try {
			GL33C.glBindFramebuffer(GL33C.GL_READ_FRAMEBUFFER, depthFramebuffer);
			GL33C.glReadPixels(0, 0, WIDTH, HEIGHT, GL33C.GL_DEPTH_COMPONENT, GL33C.GL_FLOAT, buffer);
			byte[] depths = new byte[buffer.capacity()];
			buffer.get(0, depths);
			return depths;
		} finally {
			MemoryUtil.memFree(buffer);
		}
	}

	private static double percentUnlike(byte[] one, byte[] other) {
		return 100.0 * IntStream.range(0, WIDTH * HEIGHT).filter(i -> IntStream.range(0, 3)
				.anyMatch(channel -> Math.abs((one[i * 4 + channel] & 0xff) - (other[i * 4 + channel] & 0xff)) > 1))
				.count() / (WIDTH * HEIGHT);
	}

	private static String difference(byte[] one, byte[] other) {
		long sum = 0;
		long off = 0;
		for (int pixel = 0; pixel < one.length; pixel += 4) {
			int worst = 0;
			for (int channel = 0; channel < 3; channel++) {
				int error = Math.abs((one[pixel + channel] & 0xff) - (other[pixel + channel] & 0xff));
				sum += error;
				worst = Math.max(worst, error);
			}
			off += worst > TOLERANCE ? 1 : 0;
		}
		int pixels = one.length / 4;
		return String.format(Locale.ROOT, "mean %.3f, off %.2f %%", sum / (3.0 * pixels), 100.0 * off / pixels);
	}

	/** As the scene draws it, from the bottom left. */
	private static boolean isHand(int x, int y) {
		double across = (x + 0.5) / WIDTH;
		return x < WIDTH && y >= 0 && across > 0.7 && (y + 0.5) / HEIGHT < 0.35 - 0.5 * Math.abs(across - 0.85);
	}

	private static boolean isBesideHand(int x, int y) {
		if (isHand(x, y)) {
			return false;
		}
		for (int away = BESIDE / 6; away <= BESIDE; away += BESIDE / 6) {
			if (isHand(x + away, y) || isHand(x - away, y) || isHand(x, y - away)) {
				return true;
			}
		}
		return false;
	}

	private static long leaksOutsideTheHand(byte[] one, byte[] other) {
		return IntStream.range(0, WIDTH * HEIGHT).filter(i -> !isHand(i % WIDTH, i / WIDTH) && IntStream.range(0, 3)
				.anyMatch(channel -> Math.abs((one[i * 4 + channel] & 0xff) - (other[i * 4 + channel] & 0xff)) > LEAK))
				.count();
	}

	/** Mean change from one column to the next in the strip at the right edge. */
	private static double edgeDetail(byte[] picture) {
		return IntStream.range(GROUND_FROM * WIDTH, GROUND_TO * WIDTH).filter(i -> i % WIDTH >= WIDTH - EDGE)
				.mapToDouble(i -> Math.abs((picture[i * 4] & 0xff) - (picture[i * 4 - 4] & 0xff))).average().orElse(0);
	}

	private static double meanBeside(byte[] one, byte[] other) {
		return mean(one, other, i -> isBesideHand(i % WIDTH, i / WIDTH));
	}

	private static double meanAtEdges(byte[] one, byte[] other) {
		return mean(one, other, i -> (i % WIDTH < STRIP || i % WIDTH >= WIDTH - STRIP) && !isHand(i % WIDTH, i / WIDTH));
	}

	/** Pixels clearly brighter or darker than everything around them in the true picture: halos of the filter. */
	private static double halos(byte[] aimed, byte[] truth) {
		return 100.0 * IntStream.range(0, WIDTH * HEIGHT).parallel().filter(i -> {
			int x = i % WIDTH;
			int y = i / WIDTH;
			if (x < BESIDE || y < 2 || x >= WIDTH - BESIDE || y >= HEIGHT - 2 || isHand(x, y) || isBesideHand(x, y)) {
				return false;
			}
			for (int channel = 0; channel < 3; channel++) {
				int least = 255;
				int most = 0;
				for (int near = 0; near < 25; near++) {
					int value = truth[(i + (near / 5 - 2) * WIDTH + near % 5 - 2) * 4 + channel] & 0xff;
					least = Math.min(least, value);
					most = Math.max(most, value);
				}
				int value = aimed[i * 4 + channel] & 0xff;
				if (value > most + HALO || value < least - HALO) {
					return true;
				}
			}
			return false;
		}).count() / (WIDTH * HEIGHT);
	}

	/** Around the thin poles, where what they hid comes into view. */
	private static double meanAtPoles(byte[] one, byte[] other) {
		return mean(one, other, i -> i % WIDTH >= POLES_LEFT && i % WIDTH < POLES_RIGHT && i / WIDTH >= POLES_BOTTOM
				&& i / WIDTH < POLES_TOP);
	}

	private static double mean(byte[] one, byte[] other, IntPredicate chosen) {
		return IntStream.range(0, WIDTH * HEIGHT).filter(chosen).mapToDouble(i -> {
			double sum = 0;
			for (int channel = 0; channel < 3; channel++) {
				sum += Math.abs((one[i * 4 + channel] & 0xff) - (other[i * 4 + channel] & 0xff)) / 3.0;
			}
			return sum;
		}).average().orElse(0);
	}

	private static void save(byte[] pixels, File file) throws IOException {
		BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
		for (int y = 0; y < HEIGHT; y++) {
			for (int x = 0; x < WIDTH; x++) {
				int at = (y * WIDTH + x) * 4;
				image.setRGB(x, HEIGHT - 1 - y, (pixels[at] & 0xff) << 16 | (pixels[at + 1] & 0xff) << 8
						| pixels[at + 2] & 0xff);
			}
		}
		ImageIO.write(image, "png", file);
	}
}
