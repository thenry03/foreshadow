package foreshadow.module.framegen;

import org.lwjgl.opengl.GL33C;

/**
 * How long the GPU works on a part of a frame, without ever waiting for it: two time stamps around the part, read some
 * frames later. All calls in the context that made it, which must be current.
 */
final class GpuTimer {
	private static final int KEPT = 64;
	private static final double NANOS_PER_MILLI = 1e6;

	private final int[] begins = new int[KEPT];
	private final int[] ends = new int[KEPT];
	private long begun;
	private long read;
	private long nanos;
	private boolean running;

	GpuTimer() {
		GL33C.glGenQueries(begins);
		GL33C.glGenQueries(ends);
	}

	void begin() {
		collect();
		running = begun - read < KEPT;
		if (running) {
			GL33C.glQueryCounter(begins[(int) (begun % KEPT)], GL33C.GL_TIMESTAMP);
		}
	}

	void end() {
		if (running) {
			GL33C.glQueryCounter(ends[(int) (begun++ % KEPT)], GL33C.GL_TIMESTAMP);
			running = false;
		}
	}

	private void collect() {
		while (read < begun) {
			int turn = (int) (read % KEPT);
			if (GL33C.glGetQueryObjecti(ends[turn], GL33C.GL_QUERY_RESULT_AVAILABLE) == GL33C.GL_FALSE) {
				return;
			}
			nanos += GL33C.glGetQueryObjecti64(ends[turn], GL33C.GL_QUERY_RESULT)
					- GL33C.glGetQueryObjecti64(begins[turn], GL33C.GL_QUERY_RESULT);
			read++;
		}
	}

	/** The mean time of a part, or 0 before the first result. Any thread, once the timer is no longer used. */
	double meanMillis() {
		return read == 0 ? 0 : nanos / NANOS_PER_MILLI / read;
	}

	void delete() {
		GL33C.glDeleteQueries(begins);
		GL33C.glDeleteQueries(ends);
	}
}
