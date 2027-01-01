package foreshadow.check;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class ShaderOptionsTest {
	private static final Map<String, Boolean> DEFAULT_SWITCHES = Map.of("WAVING_FOLIAGE", true, "ATMOSPHERIC_FOG", true);
	private static final Map<String, String> DEFAULT_SETTINGS = Map.of("SHADOW_QUALITY", "2", "shadowDistance", "192.0",
			"ATM_FOG_MULT", "1.00", "ENTITY_SHADOW", "1", "LIGHTSHAFT_QUALI_DEFINE", "2", "COLORED_LIGHTING", "0",
			"FXAA_DEFINE", "1", "BLOCK_REFLECT_QUALITY", "3");
	/** What Complementary's profiles change compared with HIGH, its default. */
	private static final Map<String, String> MEDIUM = Map.of("shadowDistance", "128.0", "BLOCK_REFLECT_QUALITY", "1",
			"LIGHTSHAFT_QUALI_DEFINE", "1", "ENTITY_SHADOW", "-1");
	private static final Map<String, String> LOW = Map.of("SHADOW_QUALITY", "0", "shadowDistance", "96.0",
			"BLOCK_REFLECT_QUALITY", "1", "LIGHTSHAFT_QUALI_DEFINE", "0", "FXAA_DEFINE", "-1", "ENTITY_SHADOW", "-1");
	private static final String LOW_TEXT = "The shader profile LOW isn't supported. Choose HIGH or MEDIUM to use the cache.";

	private static String problem(Map<String, Boolean> switches, Map<String, String> settings) {
		return problem(SupportedPack.REIMAGINED, switches, settings);
	}

	private static String problem(SupportedPack pack, Map<String, Boolean> switches, Map<String, String> settings) {
		return pack.options().problem(switches, settings, DEFAULT_SWITCHES::get, DEFAULT_SETTINGS::get);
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

	@Test
	void reimaginedWorksWithHighAndMediumButNotLow() {
		checkProfiles(SupportedPack.REIMAGINED);
	}

	@Test
	void unboundWorksWithHighAndMediumButNotLow() {
		checkProfiles(SupportedPack.UNBOUND);
	}

	@Test
	void bslWorksWithHighAndMediumButNotLow() {
		checkProfiles(SupportedPack.BSL, Map.of("SHADOW_COLOR", false),
				Map.of("shadowMapResolution", "1536", "shadowDistance", "192.0"),
				Map.of("SHADOW_COLOR", false, "AO", false),
				Map.of("shadowMapResolution", "1024", "shadowDistance", "128.0"));
	}

	@Test
	void photonWorksWithHighAndMediumButNotLow() {
		Map<String, Boolean> switches = Map.of("SHADOW_COLOR", false, "ENTITY_SHADOWS", false, "SHADOW_SSRT", false);
		checkProfiles(SupportedPack.PHOTON, switches, Map.of(), switches, Map.of("shadowMapResolution", "1024"));
	}

	/** What writes into the pack's voxels from the shadow pass would be missing in a reused frame. */
	@Test
	void colouredLightOfBslAndPhotonIsUnsafe() {
		for (Map.Entry<SupportedPack, String> light : Map.of(SupportedPack.BSL, "MULTICOLORED_BLOCKLIGHT",
				SupportedPack.PHOTON, "COLORED_LIGHTS").entrySet()) {
			String found = problem(light.getKey(), Map.of(light.getValue(), true), Map.of());
			assertTrue(found != null && found.contains(light.getValue()), light.getValue());
		}
	}

	/** One setting of LOW, chosen by hand, is not the profile. */
	@Test
	void aSmallerMapInPhotonIsNamedAsAnOption() {
		assertTrue(problem(SupportedPack.PHOTON, Map.of(), Map.of("shadowMapResolution", "1024"))
				.contains("option shadowMapResolution can"));
	}

	private static void checkProfiles(SupportedPack pack, Map<String, Boolean> mediumSwitches,
			Map<String, String> mediumSettings, Map<String, Boolean> lowSwitches, Map<String, String> lowSettings) {
		assertNull(problem(pack, Map.of(), Map.of()), "HIGH");
		assertNull(problem(pack, mediumSwitches, mediumSettings), "MEDIUM");
		assertEquals(LOW_TEXT, problem(pack, lowSwitches, lowSettings), "LOW");
	}

	private static void checkProfiles(SupportedPack pack) {
		assertNull(problem(pack, Map.of(), Map.of()), "HIGH");
		assertNull(problem(pack, Map.of(), MEDIUM), "MEDIUM");
		assertEquals(LOW_TEXT, problem(pack, Map.of(), LOW), "LOW");
	}

	/** Its own message names the profile, which the player chose, and not its options, which they never saw. */
	@Test
	void lowWithOtherChangesIsStillLow() {
		Map<String, String> changed = new HashMap<>(LOW);
		changed.put("FXAA_DEFINE", "1");
		changed.put("ATM_FOG_MULT", "0.50");
		assertEquals(LOW_TEXT, problem(Map.of("WAVING_FOLIAGE", false), changed));
	}

	@Test
	void aSingleSettingOfLowIsNamedAsAnOption() {
		assertTrue(problem(Map.of(), Map.of("SHADOW_QUALITY", "0")).contains("option SHADOW_QUALITY can"));
		assertTrue(problem(Map.of(), Map.of("shadowDistance", "96.0")).contains("option shadowDistance can"));
	}

	@Test
	void valuesOfNoSupportedProfileAreNot() {
		Map<String, List<String>> values = Map.of("SHADOW_QUALITY", List.of("-1", "0", "1", "3", "4", "5"),
				"shadowDistance", List.of("64.0", "96.0", "112.0", "160.0", "224.0", "256.0"), "ENTITY_SHADOW", List.of("2"),
				"LIGHTSHAFT_QUALI_DEFINE", List.of("0", "3", "4"), "COLORED_LIGHTING", List.of("192"));
		values.forEach((name, list) -> list.forEach(value -> {
			String found = problem(Map.of(), Map.of(name, value));
			assertTrue(found != null && found.contains(name), name + "=" + value);
		}));
	}

	@Test
	void aChangeOnTopOfAProfileIsTheOnlyOneNamed() {
		String found = problem(Map.of("WAVING_FOLIAGE", false), MEDIUM);
		assertTrue(found.contains("option WAVING_FOLIAGE can"), found);
	}

	@Test
	void eachPackHasItsOwnList() {
		ShaderOptions other = new ShaderOptions(Set.of("SAFE_THERE"), Map.of("SHADOW_QUALITY", Set.of("3")), Map.of("A", "1"));
		assertNull(other.problem(Map.of(), Map.of("SAFE_THERE", "5", "SHADOW_QUALITY", "3"), DEFAULT_SWITCHES::get,
				DEFAULT_SETTINGS::get));
		assertTrue(problem(Map.of(), Map.of("SAFE_THERE", "5")).contains("SAFE_THERE"));
		assertTrue(other.problem(Map.of(), LOW, DEFAULT_SWITCHES::get, DEFAULT_SETTINGS::get).contains("more)"));
	}
}
