package foreshadow.module.framegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;

import foreshadow.module.framegen.StepTimes.Step;

class StepTimesTest {
	@Test
	void everyStepCountsFromTheEndOfTheOneBefore() {
		StepTimes times = new StepTimes();
		times.begin(1_000);
		times.end(Step.WAKE, 501_000);
		times.end(Step.SHOW, 2_501_000);
		times.begin(9_000_000);
		times.end(Step.WAKE, 9_100_000);
		assertEquals("wake 0 over 1 ms, longest 500 us; choose 0, 0 us; draw 0, 0 us; check 0, 0 us; show 1, 2000 us",
				times.toString());
	}
}
