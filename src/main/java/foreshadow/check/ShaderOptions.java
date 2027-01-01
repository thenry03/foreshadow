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
 * <p>The safe options of a pack are those that its shadow programs, the files they include and its shadow settings
 * never use, directly or through another definition. Any other option must have its default value or one that is known
 * to work: an option that is not on the list counts as unsafe.
 */
public final class ShaderOptions {
	private final Set<String> safe;
	private final Map<String, Set<String>> safeValues;
	private final Map<String, String> low;

	/**
	 * @param safe the options that may have any value.
	 * @param safeValues for other options, the values that work besides the default, "true" or "false" for a switch.
	 * @param low the shadow settings of the profile LOW, which is not supported.
	 */
	ShaderOptions(Set<String> safe, Map<String, Set<String>> safeValues, Map<String, String> low) {
		this.safe = safe;
		this.safeValues = safeValues;
		this.low = low;
	}

	/**
	 * @param resource a file in the jar with one safe option per line.
	 */
	static ShaderOptions read(String resource, Map<String, Set<String>> safeValues, Map<String, String> low) {
		try (InputStream stream = ShaderOptions.class.getResourceAsStream(resource)) {
			if (stream == null) {
				throw new IllegalStateException(resource + " is missing");
			}
			return new ShaderOptions(new String(stream.readAllBytes(), StandardCharsets.UTF_8).lines()
					.filter(line -> !line.isBlank()).collect(Collectors.toUnmodifiableSet()), safeValues, low);
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}

	/**
	 * @param values the options in use. Some of them can change while playing without a reload of the pack.
	 * @return a sentence that names the profile LOW or a changed option that is not known to be safe, or null.
	 */
	public String problem(OptionValues values) {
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

	String problem(Map<String, Boolean> switches, Map<String, String> settings,
			Function<String, Boolean> defaultSwitch, Function<String, String> defaultSetting) {
		if (low.entrySet().stream().allMatch(entry -> entry.getValue().equals(settings.get(entry.getKey()))
				|| entry.getValue().equals(String.valueOf(switches.get(entry.getKey()))))) {
			return "The shader profile LOW isn't supported. Choose HIGH or MEDIUM to use the cache.";
		}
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

	private <T> boolean unsafe(Map.Entry<String, T> entry, Function<String, T> defaults) {
		String name = entry.getKey();
		return !safe.contains(name) && !entry.getValue().equals(defaults.apply(name))
				&& !safeValues.getOrDefault(name, Set.of()).contains(entry.getValue().toString());
	}

	/** Always the same name for the same options, whatever the order of the map. */
	private static String earlier(String first, String name) {
		return first == null || name.compareTo(first) < 0 ? name : first;
	}
}
