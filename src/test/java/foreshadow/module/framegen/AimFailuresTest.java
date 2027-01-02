package foreshadow.module.framegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;

class AimFailuresTest {
	private static final RuntimeException ERROR = new IllegalStateException("made by a test");

	private int ended;
	private final AimFailures failures = new AimFailures(() -> ended++);

	private void fail(int times) {
		for (int i = 0; i < times; i++) {
			failures.failed("a frame failed", ERROR);
		}
	}

	@Test
	void oneFailedFrameChangesNothing() {
		fail(1);
		assertEquals(0, ended);
	}

	@Test
	void manyInARowEndItOnce() {
		fail(AimFailures.MOST_IN_A_ROW - 1);
		assertEquals(0, ended);
		fail(1);
		assertEquals(1, ended);
		fail(AimFailures.MOST_IN_A_ROW);
		assertEquals(1, ended);
	}

	@Test
	void aFrameThatWorksStartsTheCountAgain() {
		for (int i = 0; i < 5; i++) {
			fail(AimFailures.MOST_IN_A_ROW - 1);
			failures.worked();
		}
		assertEquals(0, ended);
	}
}
