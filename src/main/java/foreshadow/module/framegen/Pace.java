package foreshadow.module.framegen;

import java.util.Locale;

/** How many real and shown frames there were in the last second. Any thread. */
final class Pace {
	private static final double NANOS_PER_SECOND = 1e9;

	private long secondStart;
	private long real;
	private long shown;
	private String lastSecond;

	/** The game begins a frame. */
	synchronized void started(long now) {
		if (secondStart == 0 || now - secondStart >= NANOS_PER_SECOND) {
			double seconds = (now - secondStart) / NANOS_PER_SECOND;
			lastSecond = secondStart == 0 ? null
					: String.format(Locale.ROOT, "%.0f real, %.0f shown", real / seconds, shown / seconds);
			secondStart = now;
			real = 0;
			shown = 0;
		}
		real++;
	}

	/** Frames of the last second for the player, or null before there was one. */
	synchronized String lastSecond() {
		return lastSecond;
	}

	synchronized void shown() {
		shown++;
	}
}
