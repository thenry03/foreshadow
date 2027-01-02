package foreshadow.module.framegen;

import java.util.Arrays;

/**
 * How much later the game may start its next frame. The render thread is done with a frame long before the GPU is done
 * with the one before, and then waits for it. Mouse and keys read for the next frame are fresher if that wait comes
 * before the frame instead of behind it.
 *
 * <p>The slack of a frame is the wait at its end plus the delay it started with: without its own delay added back the
 * next one would be shorter by it, and the two would swing against each other. The delay is the smallest slack of the
 * last {@link #FRAMES} frames less a margin, so one long frame does not raise it, and a frame that did not wait at all
 * lowers it by the margin at least. Render thread. No clock here.
 */
final class LateStart {
	/** The delay follows the smallest slack of so many frames, and there is none before so many are known. */
	static final int FRAMES = 4;

	private final long marginNanos;
	private final long[] slackNanos = new long[FRAMES];
	private int frames;
	private long previousEndNanos;
	private long periodNanos;
	private long startDelayNanos;

	/** @param marginNanos how much of the wait stays at the end of the frame. */
	LateStart(long marginNanos) {
		this.marginNanos = marginNanos;
	}

	/** What was measured before does not count any more. */
	void forget() {
		frames = 0;
		startDelayNanos = 0;
	}

	/**
	 * A frame is handed over.
	 *
	 * @param nanos when.
	 * @param waitedNanos how long the render thread waited for the GPU just before.
	 */
	void frameEnded(long nanos, long waitedNanos) {
		slackNanos[frames++ % FRAMES] = waitedNanos + startDelayNanos;
		periodNanos = nanos - previousEndNanos;
		previousEndNanos = nanos;
		// the next frame has none unless started() says so
		startDelayNanos = 0;
	}

	/** How long the next frame should wait before it starts: 0 to half of the last frame's period. */
	long delayNanos() {
		if (frames < FRAMES) {
			return 0;
		}
		long smallest = Arrays.stream(slackNanos).min().getAsLong();
		return Math.clamp(smallest - marginNanos, 0, periodNanos / 2);
	}

	/** The next frame starts after a wait that really took this long. */
	void started(long delayedNanos) {
		startDelayNanos = delayedNanos;
	}
}
