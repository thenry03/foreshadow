package foreshadow;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

/**
 * Checks {@code fabric.mod.json} with Fabric Loader's own parser. Other versions of Iris and Sodium must load, so that
 * the mod can switch itself off with a reason instead of stopping the game.
 */
class FabricModJsonTest {
	private static JsonObject modJson() throws IOException {
		try (InputStream stream = FabricModJsonTest.class.getResourceAsStream("/fabric.mod.json")) {
			assertNotNull(stream);
			return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
		}
	}

	private static boolean accepts(String modId, String version) throws IOException, VersionParsingException {
		String range = modJson().getAsJsonObject("depends").get(modId).getAsString();
		return VersionPredicate.parse(range).test(Version.parse(version));
	}

	@Test
	void theGameStartsWithSupportedAndOtherVersions() throws IOException, VersionParsingException {
		assertTrue(accepts("iris", "1.12.5+mc26.4.1"));
		assertTrue(accepts("iris", "1.12.6+mc26.4.1"));
		assertTrue(accepts("sodium", "0.9.4+mc26.4"));
		assertTrue(accepts("sodium", "0.9.5+mc26.4"));
		assertTrue(accepts("minecraft", "26.4.1"));
		assertTrue(accepts("minecraft", "26.4.2"));
		assertFalse(accepts("minecraft", "26.3"));
	}

	@Test
	void itIsAClientModUnderTheLgpl() throws IOException {
		assertEquals("client", modJson().get("environment").getAsString());
		assertEquals("LGPL-3.0-only", modJson().get("license").getAsString());
	}

	@Test
	void everyEntryPointExists() throws IOException {
		modJson().getAsJsonObject("entrypoints").asMap().forEach((kind, classes) -> classes.getAsJsonArray()
				.forEach(name -> assertNotNull(FabricModJsonTest.class.getClassLoader()
						.getResource(name.getAsString().replace('.', '/') + ".class"), kind)));
	}
}
