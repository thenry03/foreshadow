package foreshadow.module;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import foreshadow.audit.Hook;
import foreshadow.audit.SilenceCounter;

/**
 * A switchable part of the mod: an id, a name for the player, an {@code enabled} switch and its hooks.
 *
 * <p>Every handler of a module starts with {@code if (!Module.active()) return;}: a single read of a volatile boolean.
 * The module is active only if it is enabled, passed the start-up hook audit and has not failed.
 * When it is not active, nothing else of the mod runs in its hooks, so the game behaves like stock.
 */
public abstract class Module {
	/** Eligible frames a hook that should run every frame may stay silent before its module is switched off. */
	public static final int SILENCE_LIMIT_FRAMES = 600;

	private final String id;
	private final String name;
	private final List<Hook> hooks;
	private final Map<Hook, SilenceCounter> silenceCounters = new IdentityHashMap<>();

	private volatile boolean active;
	private boolean enabled;
	private boolean auditPassed;
	private String failureReason;
	private boolean failurePermanent;
	private Runnable activeChangeListener = () -> {
	};

	protected Module(String id, String name, List<Hook> hooks) {
		this.id = id;
		this.name = name;
		this.hooks = List.copyOf(hooks);
		for (Hook hook : this.hooks) {
			silenceCounters.put(hook, new SilenceCounter(SILENCE_LIMIT_FRAMES));
		}
	}

	/**
	 * The one check every handler makes first.
	 */
	public final boolean active() {
		return active;
	}

	public final String id() {
		return id;
	}

	/** What the player calls it. */
	public final String name() {
		return name;
	}

	public final List<Hook> hooks() {
		return hooks;
	}

	public final synchronized boolean enabled() {
		return enabled;
	}

	public final synchronized String failureReason() {
		return failureReason;
	}

	public final synchronized boolean failurePermanent() {
		return failurePermanent;
	}

	/**
	 * Extra condition for the silence check, on top of "a world is shown": whether this every-frame hook should have
	 * run in the frame that just ended (for example only while a shader pack is in use). Render thread.
	 */
	protected boolean expectsHookNow(Hook hook) {
		return true;
	}

	/**
	 * Called on the thread that changed the state, after {@link #active()} changed.
	 */
	protected void onActiveChanged(boolean nowActive) {
	}

	/**
	 * Called on the render thread after the player switched the module, to tell them what came of it.
	 */
	public void onSwitched(boolean on) {
	}

	/**
	 * Switches the module off because of a problem it found itself. A permanent failure lasts until the game restarts;
	 * any other is cleared by switching the module on again.
	 */
	protected final void failSelf(String reason, boolean permanent) {
		fail(reason, permanent);
	}

	final synchronized void setEnabled(boolean value) {
		enabled = value;
		updateActive();
	}

	final synchronized void setAuditPassed(boolean value) {
		auditPassed = value;
		updateActive();
	}

	final synchronized void fail(String reason, boolean permanent) {
		if (failureReason == null || permanent) {
			failureReason = reason;
			failurePermanent = permanent;
		}
		updateActive();
	}

	/**
	 * Clears a silence failure; a missing hook stays a failure until the game restarts.
	 */
	final synchronized void clearRecoverableFailure() {
		if (failureReason != null && !failurePermanent) {
			failureReason = null;
			updateActive();
		}
	}

	final synchronized void setActiveChangeListener(Runnable listener) {
		activeChangeListener = listener;
	}

	final SilenceCounter silenceCounter(Hook hook) {
		return silenceCounters.get(hook);
	}

	private void updateActive() {
		boolean nowActive = enabled && auditPassed && failureReason == null;
		if (nowActive == active) {
			return;
		}
		if (nowActive) {
			for (Hook hook : hooks) {
				silenceCounters.get(hook).reset(hook.calls());
			}
		}
		active = nowActive;
		onActiveChanged(nowActive);
		activeChangeListener.run();
	}
}
