package foreshadow.module.framegen;

/**
 * The moments at which a frame goes to the screen: evenly spaced, and after a late one counted from there. The presenter
 * thread only.
 */
final class SlotClock {
	private static final double NANOS_PER_SECOND = 1e9;
	private static final double UNKNOWN_SCREEN_HERTZ = 60;
	/** A little slower than the screen, or frames would pile up in front of it. */
	private static final double SHARE_OF_REFRESH_RATE = 0.98;

	private final long slotNanos;
	private boolean started;
	private long slot;

	SlotClock(long slotNanos) {
		this.slotNanos = slotNanos;
	}

	/**
	 * @param hertz the refresh rate of the screen, or 0 if it is not known.
	 */
	static long slotNanos(double hertz) {
		return Math.round(NANOS_PER_SECOND / ((hertz > 0 ? hertz : UNKNOWN_SCREEN_HERTZ) * SHARE_OF_REFRESH_RATE));
	}

	/** When the next frame is due: now, if that moment has passed. */
	long next(long now) {
		slot = started ? Math.max(slot + slotNanos, now) : now;
		started = true;
		return slot;
	}
}
