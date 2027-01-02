package foreshadow.module.framegen;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import foreshadow.Foreshadow;

/**
 * Shows the newest finished frame at every slot of a {@link SlotClock}, from a thread of its own. While it lives, only it
 * shows anything in the window: the render thread copies its frames and hands them over. How that is done is different
 * with OpenGL and with Vulkan. Mistakes are exceptions; the first one on the presenter thread ends it.
 *
 * <p>A mark is a number that stands for a moment of the GPU's work.
 */
public abstract class Presenter {
	static final int NO_COPY = -1;
	private static final Logger LOGGER = LoggerFactory.getLogger(Foreshadow.MOD_ID);
	private static final long ROOM_TIMEOUT_NANOS = TimeUnit.MILLISECONDS.toNanos(250);
	private static final long ATTACH_TIMEOUT_SECONDS = 5;
	private static final long STOP_TIMEOUT_MILLIS = 2000;
	/** The end of a wait is spent watching the clock: a timer returns late. */
	private static final long SPIN_NANOS = TimeUnit.MILLISECONDS.toNanos(1);
	private static final double LATE_SLOTS = 1.2;
	/** So much of the wait for the GPU stays at the end of a frame, for frames that take a little longer. */
	private static final long LATE_START_MARGIN_NANOS = TimeUnit.MILLISECONDS.toNanos(1);

	private final FrameHandover handover = new FrameHandover();
	private final Thread thread = new Thread(this::run, "foreshadow-presenter");
	private final CountDownLatch attached = new CountDownLatch(1);
	private final long slotNanos;
	private final Pace pace = new Pace();

	// Render thread
	/** The game's, whose priority is lowered while this presenter lives; null for none. */
	private GpuContexts gameContexts;
	private FrameHandover.Copy reserved;
	private FrameHandover.Copy writing;
	private long frames;
	private long framesWithoutCopy;
	private final LateStart lateStart = new LateStart(LATE_START_MARGIN_NANOS);
	private PreciseSleep sleeper;
	private long frameBegun;
	private long submittedNanos;
	/** For the benchmark: starts frames late in every other stretch of time, to compare. */
	private final boolean comparing;
	private boolean startingLate = true;

	private volatile boolean stopping;
	private volatile boolean outdated;
	private volatile String failure;
	// Presenter thread; read by others only after its end
	private final StepTimes times = new StepTimes();
	private long lastShownNanos;
	private long presents;
	private long late;
	private long longestGapNanos;

	Presenter(long slotNanos, boolean comparing) {
		this.slotNanos = slotNanos;
		this.comparing = comparing;
		thread.setDaemon(true);
		// as the game's render thread: a late wake-up is a late frame
		thread.setPriority(Thread.MAX_PRIORITY);
	}

	// Render thread

	/** Copies the finished frame and sets {@code into.drawn} to the mark at which the GPU has done that. */
	protected abstract void copy(CommandEncoderBackend encoder, GpuTexture frame, FrameHandover.Copy into);

	/** Lets this presenter's work go ahead of the game's. */
	protected final void lower(GpuContexts contexts) {
		gameContexts = contexts;
	}

	private void restorePriority() {
		if (gameContexts == null) {
			return;
		}
		String lowered = gameContexts.toString();
		String problem = gameContexts.restore();
		LOGGER.info(Foreshadow.LOG_PREFIX + "frame generation: {}, then {}", lowered,
				problem == null ? gameContexts : problem);
	}

	/** Frees everything, after the end of the presenter thread. */
	protected abstract void free();

	// Either thread

	/** Ends the thread; the game gets its window back before its next frame. */
	protected final void fail(String problem) {
		failure = problem;
	}

	/** Whether the GPU has passed a mark of {@link #copy}. */
	protected abstract boolean isDrawn(long mark);

	/** Whether the GPU has passed a mark of {@link #present}, or 0. */
	protected abstract boolean isShown(long mark);

	// Presenter thread

	protected abstract void attach();

	/**
	 * Shows a copy and sets {@code copy.shown} to the mark at which the GPU no longer needs it.
	 *
	 * @param slotStart when the slot starts, {@code System.nanoTime}.
	 * @param first whether this is the first showing of that frame.
	 * @return whether it was shown.
	 */
	protected abstract boolean present(FrameHandover.Copy copy, long slotStart, boolean first);

	/** Also after an {@link #attach()} that failed. */
	protected abstract void detach();

	/** The window needs new images, because its size has changed for example. */
	protected final void outdate() {
		outdated = true;
	}

	/** A part of {@link #present} is done. */
	protected final void done(StepTimes.Step step) {
		times.end(step, System.nanoTime());
	}

	// Render thread

	/** Waits for the thread to be ready: a slow start is not a thread that shows nothing. */
	final void start() {
		sleeper = new PreciseSleep();
		thread.start();
		try {
			attached.await(ATTACH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
		}
	}

	/** The game has just read the mouse and the keys for its next frame. */
	final void frameStarts() {
		frameBegun = System.nanoTime();
		pace.started(frameBegun);
		String report = pace.report(frameBegun);
		if (report != null) {
			// shortcut: too much for a player's log, take it out before the release
			LOGGER.info(Foreshadow.LOG_PREFIX + "frame generation: {}", report);
			startingLate = !comparing || !startingLate;
		}
	}

	/** Real and shown frames of the last second, or null before there was one. */
	final String framesPerSecond() {
		return pace.lastSecond();
	}

	/** What went wrong, or null. */
	final String failure() {
		return failure;
	}

	final boolean outdated() {
		return outdated;
	}

	/**
	 * Takes the copy for the frame that is still being drawn, so that parts of it can be captured on the way. It is not lost
	 * if that frame never comes.
	 *
	 * @return its index, or {@link #NO_COPY} if all of them are still needed.
	 */
	final int reserveCopy() {
		reserved = handover.beginWrite(this::isShown);
		return reserved == null ? NO_COPY : reserved.index;
	}

	/** In place of the game's copy into the window. */
	final void copyFrame(CommandEncoderBackend encoder, GpuTexture frame) {
		// the game takes the window back before its next frame
		if (failure != null) {
			return;
		}
		frames++;
		try {
			FrameHandover.Copy into = reserved == null ? handover.beginWrite(this::isShown) : reserved;
			reserved = null;
			if (into == null) {
				framesWithoutCopy++;
				return;
			}
			String problem = gameContexts == null ? null : gameContexts.keepLowered(System.nanoTime());
			if (problem != null) {
				fail(problem);
			}
			copy(encoder, frame, into);
			into.begun = frameBegun;
			writing = into;
			submittedNanos = System.nanoTime();
		} catch (RuntimeException | LinkageError exception) {
			fail("a frame could not be copied", exception);
		}
	}

	private void fail(String what, Throwable exception) {
		LOGGER.error(Foreshadow.LOG_PREFIX + "frame generation: {}", what, exception);
		failure = exception.toString();
	}

	/** The game has sent its frame to the GPU and now waits until that is done with the one before. */
	final void submitted() {
		submittedNanos = System.nanoTime();
	}

	/** In place of the game's present, after its submission. The game reads the mouse for its next frame right after. */
	final void handOver() {
		if (writing == null) {
			lateStart.forget();
			return;
		}
		writing = null;
		long now = System.nanoTime();
		lateStart.frameEnded(now, now - submittedNanos);
		handover.handOver();
		try {
			if (!handover.awaitRoom(this::isDrawn, () -> failure == null && !outdated, ROOM_TIMEOUT_NANOS)) {
				failure = "no frame was shown for " + TimeUnit.NANOSECONDS.toMillis(ROOM_TIMEOUT_NANOS) + " ms";
			}
		} catch (RuntimeException | LinkageError exception) {
			fail("the presenter thread could not be waited for", exception);
		}
		if (failure == null && startingLate && sleeper != null && sleeper.isPrecise()) {
			startLate();
		}
	}

	private void startLate() {
		long now = System.nanoTime();
		long delay = lateStart.delayNanos();
		if (delay > 0) {
			waitUntil(sleeper, now + delay);
		}
		long waited = delay > 0 ? System.nanoTime() - now : 0;
		lateStart.started(waited);
		pace.startedLate(waited);
	}

	private static void waitUntil(PreciseSleep sleeper, long moment) {
		sleeper.sleep(moment - System.nanoTime() - SPIN_NANOS);
		while (System.nanoTime() < moment) {
			Thread.onSpinWait();
		}
	}

	/**
	 * Ends the thread and gives the window back to the game.
	 *
	 * @return false if the thread hangs in the graphics driver. It is left behind then, with all it may still use.
	 */
	final boolean stop() {
		try {
			// first, so that the game is not left with it if the thread hangs
			restorePriority();
			stopping = true;
			thread.join(STOP_TIMEOUT_MILLIS);
			if (thread.isAlive()) {
				return false;
			}
			free();
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			return false;
		} catch (RuntimeException | LinkageError exception) {
			fail("not everything could be freed", exception);
		} finally {
			stopping = true;
			if (sleeper != null) {
				sleeper.close();
				sleeper = null;
			}
		}
		return true;
	}

	/** After a {@link #stop()} that ended the thread. */
	String counts() {
		return frames + " frames drawn, " + presents + " shown, " + late + " of them late, " + handover.skipped()
				+ " skipped, " + framesWithoutCopy + " without a copy, longest gap " + longestGapNanos / 1000 + " us; "
				+ times;
	}

	// Presenter thread

	private void run() {
		try (PreciseSleep sleeper = new PreciseSleep()) {
			attach();
			attached.countDown();
			showFrames(sleeper);
		} catch (RuntimeException | LinkageError exception) {
			failure = exception.toString();
			LOGGER.error(Foreshadow.LOG_PREFIX + "the presenter thread stopped", exception);
		} finally {
			attached.countDown();
			detach();
		}
	}

	private void showFrames(PreciseSleep sleeper) {
		SlotClock clock = new SlotClock(slotNanos);
		while (!stopping && !outdated && failure == null) {
			long slot = clock.next(System.nanoTime());
			waitUntil(sleeper, slot);
			showNewest(slot);
		}
	}

	private void showNewest(long slot) {
		times.begin(slot);
		done(StepTimes.Step.WAKE);
		FrameHandover.Copy copy = handover.takeNewest(this::isDrawn);
		done(StepTimes.Step.CHOOSE);
		try {
			if (copy != null && present(copy, slot, !copy.presented)) {
				if (!copy.presented && copy.begun != 0) {
					pace.shownFirst(slot - copy.begun);
				}
				pace.shown();
				copy.presented = true;
				long now = System.nanoTime();
				long gap = lastShownNanos == 0 ? 0 : now - lastShownNanos;
				longestGapNanos = Math.max(longestGapNanos, gap);
				late += gap > LATE_SLOTS * slotNanos ? 1 : 0;
				lastShownNanos = now;
				presents++;
			}
		} finally {
			handover.release();
		}
	}
}
