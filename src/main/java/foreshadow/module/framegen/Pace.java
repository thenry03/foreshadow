package foreshadow.module.framegen;

import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** How fast frames come and how old they are when they are shown, over the last seconds. Any thread. */
final class Pace {
	private static final long REPORT_NANOS = TimeUnit.SECONDS.toNanos(5);
	private static final double NANOS_PER_SECOND = 1e9;
	private static final double NANOS_PER_MILLI = 1e6;

	private boolean running;
	private long since;
	private long lastStart;
	private long slowest;
	private long real;
	private long shown;
	private long lateStarts;
	private long lateNanos;
	private long firstShowings;
	private long delayNanos;
	private long secondStart;
	private long realThisSecond;
	private long shownThisSecond;
	private String lastSecond;

	/** The game begins a frame and has just read the mouse. */
	synchronized void started(long now) {
		slowest = lastStart == 0 ? 0 : Math.max(slowest, now - lastStart);
		lastStart = now;
		real++;
		if (secondStart == 0 || now - secondStart >= NANOS_PER_SECOND) {
			double seconds = (now - secondStart) / NANOS_PER_SECOND;
			lastSecond = secondStart == 0 ? null : String.format(Locale.ROOT, "%.0f real, %.0f shown",
					realThisSecond / seconds, shownThisSecond / seconds);
			secondStart = now;
			realThisSecond = 0;
			shownThisSecond = 0;
		}
		realThisSecond++;
	}

	/** Frames of the last second for the player, or null before there was one. */
	synchronized String lastSecond() {
		return lastSecond;
	}

	synchronized void startedLate(long nanos) {
		lateStarts++;
		lateNanos += nanos;
	}

	/** @param nanos from the start of the frame to its first showing. */
	synchronized void shownFirst(long nanos) {
		firstShowings++;
		delayNanos += nanos;
	}

	synchronized void shown() {
		shown++;
		shownThisSecond++;
	}

	/** @return a line for the log every few seconds, otherwise null. */
	synchronized String report(long now) {
		if (!running) {
			running = true;
			since = now;
			return null;
		}
		if (now - since < REPORT_NANOS) {
			return null;
		}
		double seconds = (now - since) / NANOS_PER_SECOND;
		String line = real == 0 ? null : String.format(Locale.ROOT, "%.1f real and %.1f shown per second, slowest frame"
				+ " %.1f ms, %.1f ms from the mouse to the picture, started %.1f ms late", real / seconds, shown / seconds,
				slowest / NANOS_PER_MILLI, mean(delayNanos, firstShowings), mean(lateNanos, lateStarts));
		since = now;
		slowest = 0;
		real = 0;
		shown = 0;
		lateStarts = 0;
		lateNanos = 0;
		firstShowings = 0;
		delayNanos = 0;
		return line;
	}

	private static double mean(long nanos, long count) {
		return count == 0 ? 0 : nanos / NANOS_PER_MILLI / count;
	}
}
