package foreshadow.module.framegen;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import org.lwjgl.system.APIUtil;
import org.lwjgl.system.JNI;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.Platform;
import org.lwjgl.system.SharedLibrary;

/**
 * Sleeps of parts of a millisecond on Windows, where Java's own sleep may take far longer: a waitable timer of the high
 * resolution kind (Windows 10, version 1803). Everywhere else, and without it, Java's sleep has to do. One thread.
 */
final class PreciseSleep implements AutoCloseable {
	// synchapi.h
	private static final int CREATE_WAITABLE_TIMER_HIGH_RESOLUTION = 2;
	private static final int TIMER_ALL_ACCESS = 0x1F0003;
	/** Of the due time; a negative one counts from now. */
	private static final long NANOS_PER_TICK = 100;
	private static final int FALSE = 0;
	/** The wait must end by itself if the timer does not. */
	private static final int EXTRA_WAIT_MILLIS = 20;

	private final SharedLibrary kernel32;
	private final long setTimer;
	private final long waitFor;
	private long timer;

	PreciseSleep() {
		kernel32 = Platform.get() == Platform.WINDOWS ? APIUtil.apiCreateLibrary("kernel32.dll") : null;
		if (kernel32 == null) {
			setTimer = MemoryUtil.NULL;
			waitFor = MemoryUtil.NULL;
			return;
		}
		setTimer = kernel32.getFunctionAddress("SetWaitableTimer");
		waitFor = kernel32.getFunctionAddress("WaitForSingleObject");
		long create = kernel32.getFunctionAddress("CreateWaitableTimerExW");
		if (setTimer != MemoryUtil.NULL && waitFor != MemoryUtil.NULL && create != MemoryUtil.NULL) {
			timer = JNI.invokePPP(MemoryUtil.NULL, MemoryUtil.NULL, CREATE_WAITABLE_TIMER_HIGH_RESOLUTION,
					TIMER_ALL_ACCESS, create);
		}
	}

	/** Whether a sleep ends less than a millisecond late. */
	boolean isPrecise() {
		return timer != MemoryUtil.NULL || Platform.get() != Platform.WINDOWS;
	}

	/** Sleeps about that long; with the exact timer it may return about half a millisecond late. */
	void sleep(long nanos) {
		if (nanos <= 0) {
			return;
		}
		if (timer != MemoryUtil.NULL) {
			try (MemoryStack stack = MemoryStack.stackPush()) {
				long due = MemoryUtil.memAddress(stack.longs(-nanos / NANOS_PER_TICK));
				if (JNI.invokePPPPI(timer, due, 0, MemoryUtil.NULL, MemoryUtil.NULL, FALSE, setTimer) != FALSE) {
					JNI.invokePI(timer, (int) TimeUnit.NANOSECONDS.toMillis(nanos) + EXTRA_WAIT_MILLIS, waitFor);
					return;
				}
			}
		}
		LockSupport.parkNanos(nanos);
	}

	@Override
	public void close() {
		if (kernel32 == null) {
			return;
		}
		if (timer != MemoryUtil.NULL) {
			JNI.invokePI(timer, kernel32.getFunctionAddress("CloseHandle"));
			timer = MemoryUtil.NULL;
		}
		kernel32.free();
	}
}
