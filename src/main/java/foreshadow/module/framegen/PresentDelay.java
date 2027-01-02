package foreshadow.module.framegen;

import java.util.Arrays;

/**
 * How far behind the camera the picture runs: the time from taking a frame's pose to the slot that shows it first. It
 * should be the same for every slot, or the picture would move unevenly. So it follows the median of the last first
 * showings, and so slowly that nobody sees it: while it changes, the picture runs at most one percent faster or slower
 * than the camera. Only the first few showings set it at once. It belongs to the game's pace and not to the scene, so a
 * cut leaves it alone. Plain logic, presenter thread.
 */
final class PresentDelay {
	private static final int SAMPLES = 64;
	/** Before that many showings the median itself still moves too much to follow it slowly. */
	private static final int FIRST_SAMPLES = 16;
	private static final double FASTEST_CHANGE = 0.01;
	/** Further away than this the delay jumps: the picture was cut or stood still anyway. */
	private static final long JUMP_NANOS = 50_000_000L;

	private final long[] samples = new long[SAMPLES];
	private int count;
	private long delayNanos;
	private long lastSlotNanos;

	/**
	 * Tells about the first showing of a real frame.
	 */
	void shown(long poseNanos, long slotNanos) {
		samples[count++ % SAMPLES] = slotNanos - poseNanos;
	}

	boolean isKnown() {
		return count > 0;
	}

	/**
	 * The delay for a slot, later than the one asked for before. Only after a first showing.
	 */
	long at(long slotNanos) {
		long median = median();
		long most = Math.round((slotNanos - lastSlotNanos) * FASTEST_CHANGE);
		if (count < FIRST_SAMPLES || Math.abs(median - delayNanos) > JUMP_NANOS) {
			delayNanos = median;
		} else {
			delayNanos += Math.clamp(median - delayNanos, -most, most);
		}
		lastSlotNanos = slotNanos;
		return delayNanos;
	}

	private long median() {
		long[] sorted = Arrays.copyOf(samples, Math.min(count, SAMPLES));
		Arrays.sort(sorted);
		return sorted[sorted.length / 2];
	}
}
