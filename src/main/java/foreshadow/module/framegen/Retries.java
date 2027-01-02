package foreshadow.module.framegen;

import java.util.concurrent.TimeUnit;

/**
 * Whether frame generation may start again after a failure. One can come from outside and pass, such as a locked screen
 * or a sleeping computer; one that comes back quickly each time will not go away. Plain logic.
 */
final class Retries {
	private static final int MOST_IN_A_ROW = 3;
	private static final long PAUSE_NANOS = TimeUnit.SECONDS.toNanos(2);
	/** After running well for this long, a failure has nothing to do with the one before. */
	private static final long LONG_NANOS = TimeUnit.MINUTES.toNanos(1);

	private int failures;
	private long failedNanos;

	/**
	 * @param ranNanos how long it had run.
	 * @return whether it may start again after a pause.
	 */
	boolean failed(long now, long ranNanos) {
		failures = ranNanos >= LONG_NANOS ? 1 : failures + 1;
		failedNanos = now;
		return failures <= MOST_IN_A_ROW;
	}

	boolean mayStart(long now) {
		return failures == 0 || now - failedNanos >= PAUSE_NANOS;
	}
}
