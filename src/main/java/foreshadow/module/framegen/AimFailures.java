package foreshadow.module.framegen;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import foreshadow.Foreshadow;

/** Tells a frame that could not be adjusted to the camera from a computer that can't do it. One thread. */
final class AimFailures {
	/** Less than a second of frames. */
	static final int MOST_IN_A_ROW = 60;
	private static final Logger LOGGER = LoggerFactory.getLogger(Foreshadow.MOD_ID);

	private final Runnable keepsFailing;
	private int inARow;
	private boolean logged;

	/** @param keepsFailing called once, after so many failures in a row. */
	AimFailures(Runnable keepsFailing) {
		this.keepsFailing = keepsFailing;
	}

	/** A frame is shown as it is because of an error. Only the first one is logged. */
	void failed(String what, RuntimeException exception) {
		if (!logged) {
			logged = true;
			LOGGER.error(Foreshadow.LOG_PREFIX + "frame generation: {}, so it is shown as it is", what, exception);
		}
		if (++inARow == MOST_IN_A_ROW) {
			keepsFailing.run();
		}
	}

	void worked() {
		inARow = 0;
	}
}
