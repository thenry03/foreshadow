package foreshadow.module.framegen;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import java.util.stream.Collectors;

import org.lwjgl.system.JNI;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.windows.GDI32;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import foreshadow.Foreshadow;

/**
 * The GPU contexts of this process as the Windows GPU scheduler knows them, and their priority there. Between two
 * contexts of the same priority the GPU changes only at the end of what one has submitted; work of a higher one goes
 * first. So the game's contexts are lowered, which needs no special rights, to let the presenter's short draws in. The
 * price: other programs go ahead of the game too.
 *
 * <p>Uses {@code D3DKMTGetContextSchedulingPriority} and {@code D3DKMTSetContextSchedulingPriority} of
 * {@code gdi32.dll} (Windows Driver Kit, {@code d3dkmthk.h}). OpenGL does not say which handle a context has, so
 * {@link #ofThisProcess()} asks for every handle there could be; one that is no context is refused without effect. A
 * handle is 6 bits of instance, 24 of index and 2 of uniqueness, as in Microsoft's driver for Linux ({@code hmgr.h}).
 * Nothing outlives the process. One thread.
 */
final class GpuContexts {
	private static final Logger LOGGER = LoggerFactory.getLogger(Foreshadow.MOD_ID);
	private static final int LOWEST_PRIORITY = -7;
	// the first handles of a process: a few thousand textures and buffers may lie between
	private static final int INDEXES = 1 << 17;
	private static final int INDEX_SHIFT = 6;
	private static final int UNIQUES = 4;
	private static final int UNIQUE_SHIFT = 30;
	/** Both functions take one struct: the handle, then the priority. */
	private static final int STRUCT_BYTES = 2 * Integer.BYTES;
	private static final int STATUS_SUCCESS = 0;
	/** A lowered priority left alone makes the screen wait about five times a second. */
	private static final long LOWER_AGAIN_NANOS = TimeUnit.MILLISECONDS.toNanos(100);

	/** The two calls of Windows. */
	interface Scheduler {
		/** The priority of a context, or null if there is no such context. */
		Integer priority(int handle);

		/** @return the NTSTATUS, 0 for success. */
		int setPriority(int handle, int priority);
	}

	private final Scheduler scheduler;
	/** Every context that is still there, with the priority it had when found. */
	private final Map<Integer, Integer> found;
	private boolean oneIsGone;
	private boolean lowered;
	private long loweredNanos;
	private String problem;
	private boolean problemLogged;

	GpuContexts(Scheduler scheduler, Map<Integer, Integer> found) {
		this.scheduler = scheduler;
		this.found = new TreeMap<>(found);
	}

	/** The contexts that exist now, or a {@link #problem()}. May take some tenths of a second. */
	static GpuContexts ofThisProcess() {
		try {
			return search();
		} catch (RuntimeException | LinkageError exception) {
			return without(exception.toString());
		}
	}

	private static GpuContexts search() {
		Scheduler scheduler = new WindowsScheduler();
		Map<Integer, Integer> priorities = new TreeMap<>();
		for (int unique = 0; unique < UNIQUES; unique++) {
			for (int index = 0; index < INDEXES; index++) {
				int handle = unique << UNIQUE_SHIFT | index << INDEX_SHIFT;
				Integer priority = scheduler.priority(handle);
				if (priority != null) {
					priorities.put(handle, priority);
				}
			}
		}
		return new GpuContexts(scheduler, priorities);
	}

	/** None, because of a problem. */
	static GpuContexts without(String problem) {
		GpuContexts none = new GpuContexts(null, Map.of());
		none.problem = problem;
		return none;
	}

	/** Why they all keep their own priority, or null. */
	String problem() {
		return problem;
	}

	/** Whether none of them has been destroyed: then the driver has most likely made no others in their place. */
	boolean allThere() {
		return !oneIsGone && found.keySet().stream().allMatch(handle -> scheduler.priority(handle) != null);
	}

	/** @return null, or the first refusal; the others were changed all the same. */
	String lower() {
		String problem = set(handle -> LOWEST_PRIORITY);
		return problem == null && found.isEmpty() ? "no GPU context of the game was found" : problem;
	}

	/**
	 * To be called in every frame: lowers them, and sets that again from time to time. After a {@link #problem()} they all
	 * have their own priority for good: the game and the presenter work without this too.
	 */
	void keepLowered(long now) {
		if (problem == null && !(lowered && now - loweredNanos < LOWER_AGAIN_NANOS)) {
			problem = restore();
			problem = problem == null ? lower() : problem;
			lowered = true;
			loweredNanos = now;
			if (problem != null) {
				restore();
			}
		}
		if (problem != null && !problemLogged) {
			problemLogged = true;
			LOGGER.warn(Foreshadow.LOG_PREFIX + "frame generation runs without a lower priority for the game: {}", problem);
		}
	}

	/**
	 * Gives every context back the priority it was found with.
	 *
	 * @return null, or the first refusal; the others were changed all the same.
	 */
	String restore() {
		lowered = false;
		return set(found::get);
	}

	private String set(IntFunction<Integer> priorityOf) {
		String problem = null;
		for (int handle : List.copyOf(found.keySet())) {
			int priority = priorityOf.apply(handle);
			int status = scheduler.setPriority(handle, priority);
			if (status == STATUS_SUCCESS) {
				continue;
			}
			if (scheduler.priority(handle) == null) {
				// the driver has destroyed it, and its priority with it
				found.remove(handle);
				oneIsGone = true;
			} else if (problem == null) {
				problem = "Windows refused GPU priority " + priority + " (0x" + Integer.toHexString(status) + ")";
			}
		}
		return problem;
	}

	/** How many there are, and the priorities Windows gives for them now. */
	@Override
	public String toString() {
		return found.size() + " GPU contexts, priorities " + found.keySet().stream()
				.map(handle -> String.valueOf(scheduler.priority(handle))).collect(Collectors.joining(" "));
	}

	private static final class WindowsScheduler implements Scheduler {
		private final long get = function("D3DKMTGetContextSchedulingPriority");
		private final long set = function("D3DKMTSetContextSchedulingPriority");

		@Override
		public Integer priority(int handle) {
			try (MemoryStack stack = MemoryStack.stackPush()) {
				long argument = argument(stack, handle, 0);
				return JNI.callPI(argument, get) == STATUS_SUCCESS
						? (Integer) MemoryUtil.memGetInt(argument + Integer.BYTES) : null;
			}
		}

		@Override
		public int setPriority(int handle, int priority) {
			try (MemoryStack stack = MemoryStack.stackPush()) {
				return JNI.callPI(argument(stack, handle, priority), set);
			}
		}

		private static long argument(MemoryStack stack, int handle, int priority) {
			long argument = stack.nmalloc(Integer.BYTES, STRUCT_BYTES);
			MemoryUtil.memPutInt(argument, handle);
			MemoryUtil.memPutInt(argument + Integer.BYTES, priority);
			return argument;
		}

		private static long function(String name) {
			long address = GDI32.getLibrary().getFunctionAddress(name);
			if (address == MemoryUtil.NULL) {
				throw new IllegalStateException("This Windows has no " + name + ".");
			}
			return address;
		}
	}
}
