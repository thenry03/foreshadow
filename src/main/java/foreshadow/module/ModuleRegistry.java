package foreshadow.module;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import foreshadow.audit.Hook;
import foreshadow.audit.SilenceCounter;

/**
 * The modules, their switches and the hook audit (start-up check of every hook, then the silence check per frame).
 *
 * <p>No Minecraft types: the caller decides whether a frame showed a world and passes it to
 * {@link #observeFrame(boolean)}.
 */
public final class ModuleRegistry {
	/**
	 * True while any module is active. The audit clock handler checks only this and returns when it is false, so with
	 * every module off the clock does nothing either.
	 */
	public static volatile boolean clockNeeded;

	/** For the player. Which hook it is stands in the log. */
	static final String CONFLICT =
			"Another mod may change the same part of Minecraft, Iris or Sodium. The log has the details.";
	private static final Logger LOGGER = LoggerFactory.getLogger(ModuleRegistry.class);

	private final Hook auditClock;
	private final NoticeSink notices;
	private final List<Module> modules = new CopyOnWriteArrayList<>();
	private final Map<Hook, Module> owners = new IdentityHashMap<>();
	private volatile boolean startupAuditDone;

	/**
	 * @param auditClock the hook that drives {@link #observeFrame(boolean)}; without it no module may run.
	 * @param notices where warnings go.
	 */
	public ModuleRegistry(Hook auditClock, NoticeSink notices) {
		this.auditClock = auditClock;
		this.notices = notices;
	}

	/**
	 * Adds a module. Call before {@link #runStartupAudit(Predicate)}.
	 */
	public synchronized void register(Module module) {
		if (find(module.id()).isPresent()) {
			throw new IllegalArgumentException("duplicate module id " + module.id());
		}
		for (Hook hook : module.hooks()) {
			owners.put(hook, module);
		}
		module.setActiveChangeListener(this::updateClockNeeded);
		modules.add(module);
	}

	public List<Module> modules() {
		return List.copyOf(modules);
	}

	public Optional<Module> find(String id) {
		return modules.stream().filter(module -> module.id().equals(id)).findFirst();
	}

	/**
	 * Start-up hook audit: a module with a missing hook, or any module if the audit clock is missing, is switched off
	 * for the rest of the session. Hooks whose class is not loaded yet are judged when it loads.
	 *
	 * @param classExists tells whether a class file exists, without loading the class.
	 */
	public void runStartupAudit(Predicate<String> classExists) {
		List<Hook> allHooks = new ArrayList<>(owners.keySet());
		allHooks.add(auditClock);
		for (Hook hook : allHooks) {
			if (hook.applyState() == Hook.ApplyState.NOT_LOADED && !classExists.test(hook.targetClass())) {
				hook.markClassMissing();
			}
		}
		boolean clockApplied = auditClock.applyState() == Hook.ApplyState.APPLIED;
		if (!clockApplied) {
			LOGGER.warn("hook {} at {} is {}", auditClock.id(), auditClock.describeTarget(), auditClock.applyState());
		}
		for (Module module : modules) {
			if (!clockApplied) {
				stop(module, true);
				continue;
			}
			for (Hook hook : module.hooks()) {
				failIfMissing(module, hook);
			}
			module.setAuditPassed(true);
		}
		startupAuditDone = true;
	}

	/**
	 * Called when Mixin transformed a target class after start-up.
	 */
	public void onLateApplyResult(Hook hook) {
		Module owner = owners.get(hook);
		if (startupAuditDone && owner != null) {
			failIfMissing(owner, hook);
		}
	}

	/**
	 * Does the silence check for the frame that just ended. Once per frame on the render thread.
	 *
	 * @param worldFrame whether that frame showed a world with no menu, not paused and the HUD visible.
	 */
	public void observeFrame(boolean worldFrame) {
		for (Module module : modules) {
			if (!module.active()) {
				continue;
			}
			for (Hook hook : module.hooks()) {
				if (hook.expectation() != Hook.Expectation.EVERY_FRAME) {
					continue;
				}
				SilenceCounter counter = module.silenceCounter(hook);
				if (counter.observe(worldFrame && module.expectsHookNow(hook), hook.calls())) {
					LOGGER.warn("hook {} at {} did not run in {} frames", hook.id(), hook.describeTarget(),
							Module.SILENCE_LIMIT_FRAMES);
					stop(module, false);
					break;
				}
			}
		}
	}

	/**
	 * Switches a module on or off while playing. Switching it on clears a failure that is not permanent.
	 */
	public void setEnabled(String id, boolean value) {
		Module module = find(id).orElseThrow(() -> new IllegalArgumentException("unknown module " + id));
		module.clearRecoverableFailure();
		module.setEnabled(value);
	}

	/**
	 * Returns status lines: one per module, then one per hook.
	 */
	public List<String> statusLines() {
		List<String> lines = new ArrayList<>();
		lines.add("audit clock: " + auditClock.applyState() + (clockNeeded ? ", running" : ", idle"));
		for (Module module : modules) {
			lines.add(module.id() + ": " + (module.active() ? "on" : module.failureReason() == null ? "off"
					: "off, " + module.failureReason()));
			for (Hook hook : module.hooks()) {
				SilenceCounter counter = module.silenceCounter(hook);
				lines.add("  " + hook.id() + " " + hook.applyState() + ", " + hook.calls() + " calls"
						+ (hook.expectation() == Hook.Expectation.EVERY_FRAME
								? ", silent " + counter.silentFrames() + "/" + Module.SILENCE_LIMIT_FRAMES
								: ""));
			}
		}
		return lines;
	}

	private void failIfMissing(Module module, Hook hook) {
		if (hook.isMissing()) {
			LOGGER.warn("hook {} at {} is {}", hook.id(), hook.describeTarget(), hook.applyState());
			stop(module, true);
		}
	}

	/** Several missing hooks are one message for the player, and none if they have the module switched off. */
	private void stop(Module module, boolean permanent) {
		if (module.failureReason() == null && module.enabled()) {
			notices.warn(module.name() + " is off. " + CONFLICT);
		}
		module.fail(CONFLICT, permanent);
	}

	private void updateClockNeeded() {
		boolean anyActive = false;
		for (Module module : modules) {
			anyActive |= module.active();
		}
		clockNeeded = anyActive;
	}
}
