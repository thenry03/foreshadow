package foreshadow.module.shadowcache;

import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import net.irisshaders.iris.shaderpack.loading.ProgramArrayId;
import net.irisshaders.iris.shaderpack.loading.ProgramGroup;
import net.irisshaders.iris.shaderpack.loading.ProgramId;
import net.irisshaders.iris.shaderpack.programs.ProgramSet;
import net.irisshaders.iris.shaderpack.programs.ProgramSource;

/**
 * Checks the programs of a pack version nobody has tested. In a reuse frame the opaque terrain is not drawn, so the
 * shadow pass may do nothing but draw the map, and nothing may change the map afterwards.
 */
final class ShadowPrograms {
	private static final Pattern COMMENT = Pattern.compile("//[^\\n]*|/\\*.*?\\*/", Pattern.DOTALL);
	/** A write to an image, or the declaration of a storage buffer. */
	private static final Pattern STORES = Pattern
			.compile("\\bimage(?:Store|Atomic\\w+)\\s*\\(|\\bbuffer\\s+\\w+\\s*\\{");

	private ShadowPrograms() {
	}

	/**
	 * @param programs of this dimension, with the player's options applied.
	 * @return why the cache can't work with them, as a sentence for the player, or null.
	 */
	static String problem(ProgramSet programs) {
		if (Arrays.stream(programs.getComposite(ProgramArrayId.ShadowComposite))
				.anyMatch(program -> program != null && program.isValid())
				|| Arrays.stream(programs.getCompute(ProgramArrayId.ShadowComposite)).flatMap(Arrays::stream)
						.anyMatch(Objects::nonNull)) {
			return CacheMessages.SHADOW_COMPUTE;
		}
		boolean stores = Arrays.stream(ProgramId.values()).filter(id -> id.getGroup() == ProgramGroup.Shadow)
				.map(programs::get).flatMap(Optional::stream).flatMap(ShadowPrograms::sources)
				.anyMatch(ShadowPrograms::storesData);
		return stores ? CacheMessages.SHADOW_DATA : null;
	}

	private static Stream<String> sources(ProgramSource program) {
		return Stream.of(program.getVertexSource(), program.getGeometrySource(), program.getTessControlSource(),
				program.getTessEvalSource(), program.getFragmentSource()).flatMap(Optional::stream);
	}

	static boolean storesData(String source) {
		return STORES.matcher(COMMENT.matcher(source).replaceAll(" ")).find();
	}
}
