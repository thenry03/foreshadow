package foreshadow.module.framegen;

import java.util.Locale;
import java.util.StringJoiner;

/** Where the presenter thread loses time: how often a step took longer than it ever should, and its longest time. */
final class StepTimes {
	enum Step {
		WAKE, CHOOSE, DRAW, CHECK, SHOW
	}

	private static final long LONG_NANOS = 1_000_000;

	private final int[] tooLong = new int[Step.values().length];
	private final long[] longestNanos = new long[Step.values().length];
	private long last;

	void begin(long now) {
		last = now;
	}

	void end(Step step, long now) {
		long nanos = now - last;
		last = now;
		if (nanos > LONG_NANOS) {
			tooLong[step.ordinal()]++;
		}
		longestNanos[step.ordinal()] = Math.max(longestNanos[step.ordinal()], nanos);
	}

	@Override
	public String toString() {
		StringJoiner text = new StringJoiner("; ");
		for (Step step : Step.values()) {
			boolean first = step.ordinal() == 0;
			text.add(step.name().toLowerCase(Locale.ROOT) + " " + tooLong[step.ordinal()]
					+ (first ? " over 1 ms, longest " : ", ") + longestNanos[step.ordinal()] / 1000 + " us");
		}
		return text.toString();
	}
}
