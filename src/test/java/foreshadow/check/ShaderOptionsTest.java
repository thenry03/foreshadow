package foreshadow.check;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class ShaderOptionsTest {
	private static final Map<String, Boolean> DEFAULT_SWITCHES = Map.of("WAVING_FOLIAGE", true, "ATMOSPHERIC_FOG", true);
	private static final Map<String, String> DEFAULT_SETTINGS = Map.of("SHADOW_QUALITY", "2", "shadowDistance", "192.0",
			"ATM_FOG_MULT", "1.00");

	private static String problem(Map<String, Boolean> switches, Map<String, String> settings) {
		return ShaderOptions.problem(switches, settings, DEFAULT_SWITCHES::get, DEFAULT_SETTINGS::get);
	}

	@Test
	void unchangedOptionsAreFine() {
		assertNull(problem(Map.of(), Map.of()));
		assertNull(problem(Map.of("WAVING_FOLIAGE", true), Map.of("SHADOW_QUALITY", "2")));
	}

	@Test
	void aChangedOptionThatNeverReachesTheShadowsIsFine() {
		assertNull(problem(Map.of("ATMOSPHERIC_FOG", false), Map.of("ATM_FOG_MULT", "0.50")));
	}

	@Test
	void aChangedShadowOptionIsNamed() {
		assertTrue(problem(Map.of(), Map.of("SHADOW_QUALITY", "3")).contains("SHADOW_QUALITY"));
		assertTrue(problem(Map.of("WAVING_FOLIAGE", false), Map.of()).contains("WAVING_FOLIAGE"));
		String several = problem(Map.of("WAVING_FOLIAGE", false), Map.of("SHADOW_QUALITY", "3", "shadowDistance", "64.0"));
		assertTrue(several.contains("SHADOW_QUALITY (and 2 more)"), several);
	}

	@Test
	void anUnknownOptionCountsAsUnsafe() {
		assertTrue(problem(Map.of("SOMETHING_NEW", true), Map.of()).contains("SOMETHING_NEW"));
		assertTrue(problem(Map.of(), Map.of("SOMETHING_ELSE", "1")).contains("SOMETHING_ELSE"));
	}
}
