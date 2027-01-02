package foreshadow.module;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import foreshadow.audit.Hook;

class ModuleRegistryTest {
	private static final String TARGET = "test.Target";

	private final List<String> notices = new ArrayList<>();
	private Hook clock;
	private Hook everyFrame;
	private Hook sometimes;
	private TestModule module;
	private ModuleRegistry registry;

	/**
	 * A module whose every-frame hook is called by the test when it wants.
	 */
	private static final class TestModule extends Module {
		Hook hookNotExpected;

		TestModule(List<Hook> hooks) {
			super("test", "Test", hooks);
		}

		@Override
		protected boolean expectsHookNow(Hook hook) {
			return hook != hookNotExpected;
		}
	}

	private static Hook hook(String id, Hook.Expectation expectation) {
		return new Hook(id, "test.Mixin", TARGET, "method", "()V", "handler", expectation);
	}

	@BeforeEach
	void setUp() {
		ModuleRegistry.clockNeeded = false;
		clock = hook("clock", Hook.Expectation.EVERY_FRAME);
		everyFrame = hook("everyFrame", Hook.Expectation.EVERY_FRAME);
		sometimes = hook("sometimes", Hook.Expectation.SOMETIMES);
		module = new TestModule(List.of(everyFrame, sometimes));
		registry = new ModuleRegistry(clock, notices::add);
		registry.register(module);
		registry.setEnabled("test", true);
	}

	private void applyAll() {
		clock.recordApplyState(Hook.ApplyState.APPLIED);
		everyFrame.recordApplyState(Hook.ApplyState.APPLIED);
		sometimes.recordApplyState(Hook.ApplyState.APPLIED);
	}

	/**
	 * Runs frames in which the module's code calls its every-frame hook only if asked to.
	 */
	private void runFrames(int count, boolean worldFrame, boolean hookRuns) {
		for (int i = 0; i < count; i++) {
			if (hookRuns && module.active()) {
				everyFrame.hit();
			}
			registry.observeFrame(worldFrame);
		}
	}

	@Test
	void aFeatureThePlayerDoesNotUseFailsSilently() {
		registry.setEnabled("test", false);
		clock.recordApplyState(Hook.ApplyState.APPLIED);
		registry.runStartupAudit(className -> false);
		assertEquals(ModuleRegistry.CONFLICT, module.failureReason());
		assertTrue(notices.isEmpty());
	}

	@Test
	void moduleWaitsForTheStartupAudit() {
		applyAll();
		assertFalse(module.active());
		assertFalse(ModuleRegistry.clockNeeded);
		registry.runStartupAudit(name -> true);
		assertTrue(module.active());
		assertTrue(ModuleRegistry.clockNeeded);
		assertTrue(notices.isEmpty());
	}

	@Test
	void aMissingInjectionSwitchesTheModuleOffForGood() {
		applyAll();
		sometimes.recordApplyState(Hook.ApplyState.MISSING_INJECTION);
		registry.runStartupAudit(name -> true);
		assertFalse(module.active());
		assertEquals(1, notices.size());
		registry.setEnabled("test", true);
		assertFalse(module.active());
		assertFalse(ModuleRegistry.clockNeeded);
	}

	@Test
	void aMissingTargetClassIsFoundWithoutLoadingIt() {
		clock.recordApplyState(Hook.ApplyState.APPLIED);
		registry.runStartupAudit(name -> !name.equals(TARGET));
		assertEquals(Hook.ApplyState.MISSING_CLASS, everyFrame.applyState());
		assertFalse(module.active());
	}

	@Test
	void aTargetLoadedLaterIsJudgedWhenItLoads() {
		clock.recordApplyState(Hook.ApplyState.APPLIED);
		registry.runStartupAudit(name -> true);
		assertTrue(module.active());
		everyFrame.recordApplyState(Hook.ApplyState.MISSING_INJECTION);
		registry.onLateApplyResult(everyFrame);
		assertFalse(module.active());
		assertEquals(1, notices.size());
	}

	@Test
	void withoutTheAuditClockNoModuleRuns() {
		everyFrame.recordApplyState(Hook.ApplyState.APPLIED);
		sometimes.recordApplyState(Hook.ApplyState.APPLIED);
		registry.runStartupAudit(name -> true);
		assertFalse(module.active());
		assertEquals(List.of("Test is off. " + ModuleRegistry.CONFLICT), notices);
	}

	@Test
	void aSilentEveryFrameHookSwitchesTheModuleOff() {
		applyAll();
		registry.runStartupAudit(name -> true);
		runFrames(Module.SILENCE_LIMIT_FRAMES - 1, true, false);
		assertTrue(module.active());
		runFrames(1, true, false);
		assertFalse(module.active());
		assertEquals(1, notices.size());
		assertFalse(ModuleRegistry.clockNeeded);
	}

	@Test
	void menusDoNotCountAsSilence() {
		applyAll();
		registry.runStartupAudit(name -> true);
		runFrames(10 * Module.SILENCE_LIMIT_FRAMES, false, false);
		assertTrue(module.active());
		assertTrue(notices.isEmpty());
	}

	@Test
	void aHookTheModuleDoesNotExpectNowDoesNotCountAsSilent() {
		applyAll();
		registry.runStartupAudit(name -> true);
		module.hookNotExpected = everyFrame;
		runFrames(10 * Module.SILENCE_LIMIT_FRAMES, true, false);
		assertTrue(module.active());
		module.hookNotExpected = null;
		runFrames(Module.SILENCE_LIMIT_FRAMES, true, false);
		assertFalse(module.active());
	}

	@Test
	void aWorkingHookAndASometimesHookNeverTrip() {
		applyAll();
		registry.runStartupAudit(name -> true);
		runFrames(10 * Module.SILENCE_LIMIT_FRAMES, true, true);
		assertTrue(module.active());
		assertTrue(notices.isEmpty());
	}

	@Test
	void framesWhileOffDoNotCountAfterSwitchingBackOn() {
		applyAll();
		registry.runStartupAudit(name -> true);
		runFrames(Module.SILENCE_LIMIT_FRAMES - 1, true, false);
		registry.setEnabled("test", false);
		runFrames(10 * Module.SILENCE_LIMIT_FRAMES, true, false);
		registry.setEnabled("test", true);
		runFrames(Module.SILENCE_LIMIT_FRAMES - 1, true, false);
		assertTrue(module.active());
	}

	@Test
	void aSilenceFailureClearsWhenSwitchedOn() {
		applyAll();
		registry.runStartupAudit(name -> true);
		runFrames(Module.SILENCE_LIMIT_FRAMES, true, false);
		assertFalse(module.active());
		registry.setEnabled("test", true);
		assertTrue(module.active());
	}

	@Test
	void severalMissingHooksAreOneMessageWithoutTheirNames() {
		clock.recordApplyState(Hook.ApplyState.APPLIED);
		everyFrame.recordApplyState(Hook.ApplyState.MISSING_INJECTION);
		sometimes.recordApplyState(Hook.ApplyState.MISSING_INJECTION);
		registry.runStartupAudit(name -> true);
		assertEquals(List.of("Test is off. " + ModuleRegistry.CONFLICT), notices);
		assertEquals(ModuleRegistry.CONFLICT, module.failureReason());
	}
}
