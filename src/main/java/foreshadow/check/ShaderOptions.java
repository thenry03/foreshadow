package foreshadow.check;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import net.irisshaders.iris.shaderpack.option.OptionSet;
import net.irisshaders.iris.shaderpack.option.values.MutableOptionValues;
import net.irisshaders.iris.shaderpack.option.values.OptionValues;

/**
 * Finds changed shader options that could break the shadow cache.
 *
 * <p>{@code safe-options.txt} names the options of Complementary Reimagined r5.10.1 that its shadow programs, the
 * files they include and its shadow settings never use, directly or through another definition. Any other option must
 * have its default value: one that is not on the list counts as unsafe.
 */
public final class ShaderOptions {
	private static final String SAFE_OPTIONS = "/foreshadow/safe-options.txt";
	private static final Set<String> SAFE = readSafeOptions();

	private ShaderOptions() {
	}

	/**
	 * @param values the options in use. Some of them can change while playing without a reload of the pack.
	 * @return a sentence that names a changed option that is not known to be safe, or null.
	 */
	public static String problem(OptionValues values) {
		if (!(values instanceof MutableOptionValues changed)) {
			return "Iris doesn't say which shader options are changed.";
		}
		OptionSet options = changed.getOptionSet();
		return problem(changed.getBooleanValues(), changed.getStringValues(),
				name -> options.getBooleanOptions().containsKey(name)
						? options.getBooleanOptions().get(name).getOption().getDefaultValue() : null,
				name -> options.getStringOptions().containsKey(name)
						? options.getStringOptions().get(name).getOption().getDefaultValue() : null);
	}

	static String problem(Map<String, Boolean> switches, Map<String, String> settings,
			Function<String, Boolean> defaultSwitch, Function<String, String> defaultSetting) {
		String first = null;
		int count = 0;
		for (Map.Entry<String, Boolean> entry : switches.entrySet()) {
			if (unsafe(entry, defaultSwitch)) {
				first = earlier(first, entry.getKey());
				count++;
			}
		}
		for (Map.Entry<String, String> entry : settings.entrySet()) {
			if (unsafe(entry, defaultSetting)) {
				first = earlier(first, entry.getKey());
				count++;
			}
		}
		if (first == null) {
			return null;
		}
		return "The changed shader option " + first + (count == 1 ? "" : " (and " + (count - 1) + " more)")
				+ " can affect shadows. Reset it to its default to use the cache.";
	}

	private static <T> boolean unsafe(Map.Entry<String, T> entry, Function<String, T> defaults) {
		return !SAFE.contains(entry.getKey()) && !entry.getValue().equals(defaults.apply(entry.getKey()));
	}

	/** Always the same name for the same options, whatever the order of the map. */
	private static String earlier(String first, String name) {
		return first == null || name.compareTo(first) < 0 ? name : first;
	}

	private static Set<String> readSafeOptions() {
		try (InputStream stream = ShaderOptions.class.getResourceAsStream(SAFE_OPTIONS)) {
			if (stream == null) {
				throw new IllegalStateException(SAFE_OPTIONS + " is missing");
			}
			return new String(stream.readAllBytes(), StandardCharsets.UTF_8).lines().filter(line -> !line.isBlank())
					.collect(Collectors.toUnmodifiableSet());
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}
}
