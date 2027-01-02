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
	/** The end of a wait is spent watching the clock: a timer returns late. */
	private static final long SPIN_NANOS = TimeUnit.MILLISECONDS.toNanos(1);
	private static final double LATE_SLOTS = 1.2;

	private final FrameHandover handover = new FrameHandover();
	private final Thread thread = new Thread(this::run, "foreshadow-presenter");
	private final CountDownLatch attached = new CountDownLatch(1);
	private final long slotNanos;

	// Render thread
	private FrameHandover.Copy reserved;
	private FrameHandover.Copy writing;
	private long frames;
	private long framesWithoutCopy;

	private volatile boolean stopping;
	private volatile boolean outdated;
	private volatile String failure;
	// Presenter thread; read by others only after its end
	private final StepTimes times = new StepTimes();
	private long lastShownNanos;
	private long presents;
	private long late;
	private long longestGapNanos;

	Presenter(long slotNanos) {
		this.slotNanos = slotNanos;
		thread.setDaemon(true);
		// as the game's render thread: a late wake-up is a late frame
		thread.setPriority(Thread.MAX_PRIORITY);
	}

	// Render thread

	/** Copies the finished frame and sets {@code into.drawn} to the mark at which the GPU has done that. */
	protected abstract void copy(CommandEncoderBackend encoder, GpuTexture frame, FrameHandover.Copy into);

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
		thread.start();
		try {
			attached.await(ATTACH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
		}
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
		frames++;
		writing = reserved == null ? handover.beginWrite(this::isShown) : reserved;
		reserved = null;
		if (writing == null) {
			framesWithoutCopy++;
		} else {
			copy(encoder, frame, writing);
		}
	}

	/** In place of the game's present, after its submission. */
	final void handOver() {
		if (writing == null) {
			return;
		}
		writing = null;
		handover.handOver();
		if (!handover.awaitRoom(this::isDrawn, () -> failure == null && !outdated, ROOM_TIMEOUT_NANOS)) {
			failure = "no frame was shown for " + TimeUnit.NANOSECONDS.toMillis(ROOM_TIMEOUT_NANOS) + " ms";
		}
	}

	/** Ends the thread and gives the window back to the game. */
	final void stop() {
		stopping = true;
		try {
			thread.join();
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
		}
		free();
	}

	/** After {@link #stop()}. */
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
			sleeper.sleep(slot - System.nanoTime() - SPIN_NANOS);
			while (System.nanoTime() < slot) {
				Thread.onSpinWait();
			}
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
