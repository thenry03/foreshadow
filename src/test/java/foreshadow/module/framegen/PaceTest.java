package foreshadow.module.framegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class PaceTest {
	private static final long MILLI = 1_000_000;

	@Test
	void itKnowsTheFramesOfTheLastSecond() {
		Pace pace = new Pace();
		for (int frame = 0; frame <= 120; frame++) {
			if (frame == 50) {
				assertNull(pace.lastSecond());
			}
			// the clock does not start at 0; in the second second nothing is shown between the real frames
			pace.started((1000 + 20 * frame) * MILLI);
			pace.shown();
			if (frame < 50) {
				pace.shown();
				pace.shown();
			}
			if (frame == 50) {
				assertEquals("50 real, 150 shown", pace.lastSecond());
			}
		}
		assertEquals("50 real, 50 shown", pace.lastSecond());
	}
}
