package foreshadow.module.framegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class PaceTest {
	private static final long MILLI = 1_000_000;

	@Test
	void itSaysEveryFiveSecondsHowFastItGoes() {
		Pace pace = new Pace();
		assertNull(pace.report(0));
		// 20 ms a frame, but one that takes 100; every frame is shown three times and was begun 4 ms late
		long now = 0;
		for (int frame = 0; frame < 246; frame++) {
			pace.started(now);
			pace.startedLate(4 * MILLI);
			pace.shownFirst(30 * MILLI);
			pace.shown();
			pace.shown();
			pace.shown();
			assertNull(pace.report(now));
			now += frame == 100 ? 100 * MILLI : 20 * MILLI;
		}
		pace.started(now);
		assertEquals("49.4 real and 147.6 shown per second, slowest frame 100.0 ms, 30.0 ms from the mouse to the picture,"
				+ " started 4.0 ms late", pace.report(now));
		assertNull(pace.report(now + MILLI));
	}

	@Test
	void withoutAnyFrameThereIsNothingToSay() {
		Pace pace = new Pace();
		assertNull(pace.report(0));
		assertNull(pace.report(6000 * MILLI));
	}
}
