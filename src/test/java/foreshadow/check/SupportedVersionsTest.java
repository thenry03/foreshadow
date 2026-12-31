package foreshadow.check;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import org.junit.jupiter.api.Test;

class SupportedVersionsTest {
	private static String problemWith(String modId, String version) {
		Map<String, String> installed = new HashMap<>(Map.of("minecraft", "26.3", "iris", "1.12.3+mc26.3", "sodium",
				"0.9.3+mc26.3"));
		installed.put(modId, version);
		return SupportedVersions.problem(id -> Optional.ofNullable(installed.get(id)));
	}

	@Test
	void theSupportedVersionsHaveNoProblemWhateverTheirBuildMetadata() {
		assertNull(problemWith("iris", "1.12.3+mc26.3"));
		assertNull(problemWith("iris", "1.12.3"));
		assertNull(problemWith("sodium", "0.9.3+mc26.3"));
		assertNull(problemWith("sodium", "0.9.4+mc26.3"));
	}

	@Test
	void anyOtherVersionIsNamed() {
		assertEquals("It needs Iris 1.12.3, but 1.12.4+mc26.3 is installed.", problemWith("iris", "1.12.4+mc26.3"));
		assertEquals("It needs Sodium 0.9.3 or 0.9.4, but 0.9.30 is installed.", problemWith("sodium", "0.9.30"));
		assertEquals("It needs Sodium 0.9.3 or 0.9.4, but 0.9.5+mc26.3 is installed.",
				problemWith("sodium", "0.9.5+mc26.3"));
		assertEquals("It needs Iris 1.12.3, but 1.12.3-beta.1 is installed.", problemWith("iris", "1.12.3-beta.1"));
		assertEquals("It needs Minecraft 26.3, but 26.3.1 is installed.", problemWith("minecraft", "26.3.1"));
	}

	@Test
	void aMissingModIsNamed() {
		assertEquals("Sodium isn't installed.", problemWith("sodium", null));
	}
}
