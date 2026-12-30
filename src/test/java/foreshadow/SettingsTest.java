package foreshadow;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SettingsTest {
	private static final Map<String, Boolean> DEFAULTS = Map.of("first", true, "second", false);

	@TempDir
	private Path directory;

	private Settings settings() {
		return new Settings(directory.resolve("config").resolve(Settings.FILE_NAME), DEFAULTS);
	}

	private Path write(String text) throws IOException {
		Path file = Files.createDirectories(directory.resolve("config")).resolve(Settings.FILE_NAME);
		return Files.writeString(file, text);
	}

	@Test
	void withoutAFileTheDefaultsCount() {
		Settings settings = settings();
		assertTrue(settings.enabled("first"));
		assertFalse(settings.enabled("second"));
		assertFalse(settings.enabled("unknown"));
		assertNull(settings.problem());
	}

	@Test
	void aChangeIsStillThereAfterARestart() {
		assertNull(settings().set("first", false));
		assertNull(settings().set("second", true));
		assertFalse(settings().enabled("first"));
		assertTrue(settings().enabled("second"));
	}

	@Test
	void aBrokenFileGivesTheDefaultsAndStaysAsItIs() throws IOException {
		for (String broken : new String[] {"{\"first\": fal", "[]", "", "null"}) {
			Path file = write(broken);
			Settings settings = settings();
			assertTrue(settings.enabled("first"), broken);
			assertNotNull(settings.problem(), broken);
			assertFalse(settings.problem().contains(directory.toString()), "no path in a message");
			assertEquals(broken, Files.readString(file));
		}
	}

	@Test
	void aValueThatIsNoSwitchIsReportedAndTheOthersCount() throws IOException {
		write("{\"first\": \"no\", \"second\": true}");
		Settings settings = settings();
		assertTrue(settings.enabled("first"));
		assertTrue(settings.enabled("second"));
		assertTrue(settings.problem().contains("first"));
	}

	@Test
	void aChangeKeepsTheBrokenFileUnderAnotherName() throws IOException {
		Path file = write("{\"first\": fal");
		assertNull(settings().set("first", false));
		assertFalse(settings().enabled("first"));
		assertEquals("{\"first\": fal", Files.readString(file.resolveSibling(Settings.FILE_NAME + ".broken")));
	}
}
