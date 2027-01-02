package foreshadow.module.framegen;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

class RetriesTest {
	private static final long SECOND = TimeUnit.SECONDS.toNanos(1);

	private final Retries retries = new Retries();

	@Test
	void itStartsAgainAfterAPause() {
		assertTrue(retries.mayStart(5 * SECOND));
		assertTrue(retries.failed(10 * SECOND, SECOND));
		assertFalse(retries.mayStart(11 * SECOND));
		assertTrue(retries.mayStart(12 * SECOND));
	}

	@Test
	void theFourthQuickFailureIsTheLast() {
		for (int i = 0; i < 3; i++) {
			assertTrue(retries.failed(i * 5 * SECOND, SECOND));
		}
		assertFalse(retries.failed(20 * SECOND, SECOND));
	}

	@Test
	void aFailureAfterALongTimeCountsAsTheFirst() {
		for (int i = 0; i < 10; i++) {
			assertTrue(retries.failed(i * 100 * SECOND, 90 * SECOND));
		}
	}
}
