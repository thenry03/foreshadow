package foreshadow;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

/**
 * The player's switches, one per feature, in {@code config/foreshadow.json}. A file that cannot be read is left as it
 * is until the player changes a switch; then it is kept under another name.
 */
final class Settings {
	static final String FILE_NAME = "foreshadow.json";
	private static final String TEMPORARY_SUFFIX = ".tmp";
	private static final String BROKEN_SUFFIX = ".broken";

	private final Path file;
	private final Map<String, Boolean> switches;
	private String problem;

	/**
	 * @param defaults every known switch with its value for a player who never changed it.
	 */
	Settings(Path file, Map<String, Boolean> defaults) {
		this.file = file;
		this.switches = new LinkedHashMap<>(defaults);
		read();
	}

	/** What was wrong with the file, or null. */
	String problem() {
		return problem;
	}

	synchronized boolean enabled(String key) {
		return switches.getOrDefault(key, false);
	}

	/**
	 * Changes a switch and writes the file.
	 *
	 * @return null, or why the file could not be written.
	 */
	synchronized String set(String key, boolean value) {
		switches.put(key, value);
		JsonObject json = new JsonObject();
		switches.forEach(json::addProperty);
		Path temporary = file.resolveSibling(FILE_NAME + TEMPORARY_SUFFIX);
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(temporary, new GsonBuilder().setPrettyPrinting().create().toJson(json) + "\n",
					StandardCharsets.UTF_8);
			if (problem != null) {
				Files.move(file, file.resolveSibling(FILE_NAME + BROKEN_SUFFIX), StandardCopyOption.REPLACE_EXISTING);
				problem = null;
			}
			Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
			return null;
		} catch (IOException exception) {
			return "Could not save config/" + FILE_NAME + " (" + exception.getClass().getSimpleName()
					+ "). The change lasts until you close the game.";
		}
	}

	private void read() {
		if (!Files.exists(file)) {
			return;
		}
		try {
			JsonObject json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
			for (String key : switches.keySet()) {
				JsonElement value = json.get(key);
				if (value == null) {
					continue;
				}
				if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
					problem = "In config/" + FILE_NAME + ", " + key + " must be true or false. Using the default.";
					continue;
				}
				switches.put(key, value.getAsBoolean());
			}
		} catch (IOException | JsonParseException | IllegalStateException exception) {
			problem = "Could not read config/" + FILE_NAME + " (" + exception.getClass().getSimpleName()
					+ "). Using the defaults.";
		}
	}
}
