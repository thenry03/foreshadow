package foreshadow.check;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;

import net.fabricmc.loader.api.FabricLoader;

/**
 * The exact versions the mod was made for. It hooks into private code of Minecraft, Iris and Sodium, so with any other
 * version none of its mixins is applied. Loads no class of the game: the mixin plugin asks before there is one.
 */
public final class SupportedVersions {
	/** Mod ids and versions, without build metadata such as {@code +mc26.3}. */
	static final Map<String, List<String>> VERSIONS = Map.of("minecraft", List.of("26.3"), "iris", List.of("1.12.3"),
			"sodium", List.of("0.9.3", "0.9.4"));
	private static final Map<String, String> NAMES = Map.of("minecraft", "Minecraft", "iris", "Iris", "sodium",
			"Sodium");

	private SupportedVersions() {
	}

	/** Why nothing of the mod may run with the installed versions, or null. */
	public static String problem() {
		return problem(SupportedVersions::installed);
	}

	static String problem(Function<String, Optional<String>> installedVersion) {
		for (Map.Entry<String, List<String>> supported : new TreeMap<>(VERSIONS).entrySet()) {
			String name = NAMES.get(supported.getKey());
			Optional<String> installed = installedVersion.apply(supported.getKey());
			if (installed.isEmpty()) {
				return name + " isn't installed.";
			}
			if (!supported.getValue().contains(installed.get().split("\\+", 2)[0])) {
				return "It needs " + name + " " + String.join(" or ", supported.getValue()) + ", but " + installed.get()
						+ " is installed.";
			}
		}
		return null;
	}

	private static Optional<String> installed(String modId) {
		return FabricLoader.getInstance().getModContainer(modId)
				.map(container -> container.getMetadata().getVersion().getFriendlyString());
	}
}
