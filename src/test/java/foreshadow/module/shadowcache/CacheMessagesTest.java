package foreshadow.module.shadowcache;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import org.junit.jupiter.api.Test;

class CacheMessagesTest {
	private static final String OPTION = "The changed shader option X can affect shadows.";
	private static final String OTHER_PACK = "It works only with another pack.";

	private final List<String> said = new ArrayList<>();
	private final CacheMessages messages = new CacheMessages("Cache", text -> said.add("tell: " + text),
			text -> said.add("warn: " + text), problem -> said.add("log: " + problem));

	private void expect(String... lines) {
		assertEquals(List.of(lines), said);
		said.clear();
	}

	@Test
	void aWorkingCacheSaysNothing() {
		messages.onFrame(null);
		messages.onFrame(null);
		expect();
	}

	@Test
	void aProblemIsToldOnceAndSoIsItsEnd() {
		messages.onFrame(OPTION);
		messages.onFrame(OPTION);
		assertEquals(OPTION, messages.problem());
		messages.onFrame(null);
		messages.onFrame(null);
		assertNull(messages.problem());
		expect("warn: Cache is off. " + OPTION, "tell: Cache is on again.");
	}

	@Test
	void theSameProblemInAnotherWorldIsNotToldAgain() {
		messages.onFrame(OPTION);
		messages.forgetProblem();
		assertNull(messages.problem());
		messages.onFrame(OPTION);
		expect("warn: Cache is off. " + OPTION, "log: " + OPTION);
		messages.onFrame(OTHER_PACK);
		expect("warn: Cache is off. " + OTHER_PACK);
	}

	/** Every trip to the Nether would be two messages. */
	@Test
	void aDimensionWithoutShadowsOnlyGoesToTheLog() {
		messages.onFrame(CacheMessages.NO_SHADOW_MAP);
		messages.onFrame(null);
		expect("log: " + CacheMessages.NO_SHADOW_MAP, "log: null");
	}

	@Test
	void theSwitchAlwaysGetsAnAnswer() {
		messages.onSwitched(false, null);
		expect("tell: Cache is off.");
		messages.onSwitched(true, null);
		expect();
		messages.onFrame(null);
		messages.onFrame(null);
		expect("tell: Cache is on.");
		messages.onSwitched(true, null);
		messages.onFrame(CacheMessages.NO_SHADOW_MAP);
		expect("tell: Cache is off. " + CacheMessages.NO_SHADOW_MAP);
	}

	@Test
	void theSwitchAnswersAlsoWithAProblemThatWasToldBefore() {
		messages.onFrame(OPTION);
		messages.onSwitched(true, null);
		messages.onFrame(OPTION);
		expect("warn: Cache is off. " + OPTION, "tell: Cache is off. " + OPTION);
	}

	@Test
	void aFailureIsTheAnswerUntilTheGameRestarts() {
		messages.onSwitched(true, "It failed.");
		assertNull(messages.waiting(false));
		expect("tell: Cache is off until you restart the game. It failed.");
	}

	@Test
	void withoutAShaderPackItSaysOnceThatItWaits() {
		messages.onSwitched(true, null);
		assertEquals("Cache is on and waits for a shader pack.", messages.waiting(false));
		assertNull(messages.waiting(false));
		messages.onFrame(null);
		expect();
	}

	/** Switched on without a pack, and a pack chosen before the chat is seen. */
	@Test
	void itDoesNotSayThatItWaitsWhenThereIsAPackByNow() {
		messages.onSwitched(true, null);
		assertNull(messages.waiting(true));
		messages.onFrame(null);
		assertNull(messages.waiting(false), "answered already");
		expect("tell: Cache is on.");
	}

	@Test
	void switchedOffAgainItDoesNotWait() {
		messages.onSwitched(true, null);
		messages.onSwitched(false, null);
		assertNull(messages.waiting(false));
		expect("tell: Cache is off.");
	}

	@Test
	void theTwoUnusualKindsOfShadowsHaveTheirOwnText() {
		assertNotEquals(CacheMessages.OTHER_CULLING, CacheMessages.SHADOW_COMPUTE);
		assertEquals(CacheMessages.OTHER_CULLING, CacheMessages.reason(CacheMessages.OTHER_CULLING, null));
		assertEquals(CacheMessages.SHADOW_COMPUTE, CacheMessages.reason(CacheMessages.SHADOW_COMPUTE, null));
	}

	@Test
	void theOptionThatCausesThemIsNamedInstead() {
		assertEquals(OPTION, CacheMessages.reason(CacheMessages.OTHER_CULLING, OPTION));
		assertEquals(OPTION, CacheMessages.reason(CacheMessages.SHADOW_COMPUTE, OPTION));
	}

	@Test
	void anOptionThatStoresDataInTheShadowPassIsNamedInstead() {
		assertEquals(CacheMessages.SHADOW_DATA, CacheMessages.reason(CacheMessages.SHADOW_DATA, null));
		assertEquals(OPTION, CacheMessages.reason(CacheMessages.SHADOW_DATA, OPTION));
	}

	@Test
	void theWarningAboutAnUntestedPackIsToldOnceAndOnlyWhenTheCacheWorks() {
		messages.onFrame(OPTION);
		messages.warnOnce("Untested.");
		expect("warn: Cache is off. " + OPTION);
		messages.onFrame(null);
		messages.warnOnce("Untested.");
		messages.warnOnce("Untested.");
		messages.forgetProblem();
		messages.onFrame(null);
		messages.warnOnce("Untested.");
		expect("tell: Cache is on again.", "warn: Untested.");
		messages.warnOnce(null);
		messages.warnOnce("Another one.");
		expect("warn: Another one.");
	}

	@Test
	void anyOtherProblemOfThePipelineComesFirst() {
		assertEquals(OTHER_PACK, CacheMessages.reason(OTHER_PACK, OPTION));
		assertEquals(CacheMessages.NO_SHADOW_MAP, CacheMessages.reason(CacheMessages.NO_SHADOW_MAP, OPTION));
		assertEquals(OPTION, CacheMessages.reason(null, OPTION));
		assertNull(CacheMessages.reason(null, null));
	}
}
