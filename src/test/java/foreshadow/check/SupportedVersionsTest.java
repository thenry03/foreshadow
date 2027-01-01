package foreshadow.check;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import org.junit.jupiter.api.Test;

class SupportedVersionsTest {
	private static String problemWith(String modId, String version) {
		Map<String, String> installed = new HashMap<>(Map.of("minecraft", "26.4.1", "iris", "1.12.5+mc26.4.1", "sodium",
				"0.9.4+mc26.4"));
		installed.put(modId, version);
		return SupportedVersions.problem(id -> Optional.ofNullable(installed.get(id)));
	}

	@Test
	void theSupportedVersionsHaveNoProblemWhateverTheirBuildMetadata() {
		assertNull(problemWith("iris", "1.12.5+mc26.4.1"));
		assertNull(problemWith("iris", "1.12.5"));
		assertNull(problemWith("sodium", "0.9.4+mc26.4"));
	}

	@Test
	void anyOtherVersionIsNamed() {
		assertEquals("It needs Iris 1.12.5, but 1.12.4+mc26.4 is installed.", problemWith("iris", "1.12.4+mc26.4"));
		assertEquals("It needs Sodium 0.9.4, but 0.9.40 is installed.", problemWith("sodium", "0.9.40"));
		assertEquals("It needs Sodium 0.9.4, but 0.9.5+mc26.4 is installed.", problemWith("sodium", "0.9.5+mc26.4"));
		assertEquals("It needs Iris 1.12.5, but 1.12.5-beta.1 is installed.", problemWith("iris", "1.12.5-beta.1"));
		assertEquals("It needs Minecraft 26.4.1, but 26.4.2 is installed.", problemWith("minecraft", "26.4.2"));
	}

	@Test
	void aMissingModIsNamed() {
		assertEquals("Sodium isn't installed.", problemWith("sodium", null));
	}
}
