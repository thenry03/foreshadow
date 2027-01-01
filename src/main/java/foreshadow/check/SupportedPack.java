package foreshadow.check;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A shader pack whose shadow programs are known, with its own list of options that are safe with the cache.
 *
 * @param name for the player.
 * @param fileStart how the file names of all its versions start, up to the number.
 * @param sha256 of the zip as its author publishes it.
 * @param bytes the size of that zip.
 */
public record SupportedPack(String name, String fileStart, String sha256, long bytes, ShaderOptions options) {
	/** The shadow settings of the profile MEDIUM, the same in both Complementary packs. HIGH is the default. */
	private static final Map<String, Set<String>> MEDIUM = Map.of("shadowDistance", Set.of("128.0"),
			"ENTITY_SHADOW", Set.of("-1"), "LIGHTSHAFT_QUALI_DEFINE", Set.of("1"));
	/** Those of LOW. The cache works with it, but its shadows are so cheap that hardly anything is gained. */
	private static final Map<String, String> LOW = Map.of("SHADOW_QUALITY", "0", "shadowDistance", "96.0",
			"ENTITY_SHADOW", "-1", "LIGHTSHAFT_QUALI_DEFINE", "0");

	static final SupportedPack REIMAGINED = new SupportedPack("Complementary Reimagined r5.10.1",
			"ComplementaryReimagined_r",
			"f40440916515ce17ce51f86a974b3fcbf40b29a776138ab2d31d3a2a6cc5a928", 567_666,
			ShaderOptions.read("/foreshadow/safe-options-reimagined.txt", MEDIUM, LOW));
	static final SupportedPack UNBOUND = new SupportedPack("Complementary Unbound r5.10.1", "ComplementaryUnbound_r",
			"1e0f191d15966f70f5369217a61230b2d6b13975921503ff6dd1cd9f7d2759c4", 567_670,
			ShaderOptions.read("/foreshadow/safe-options-unbound.txt", MEDIUM, LOW));

	static final SupportedPack BSL = new SupportedPack("BSL v10.1.10", "BSL_v",
			"4a4d282e0adbabc5d4eb6dfabc53c035ddbbf237e1f27fa784d840cb4a8923a9", 1_137_708,
			ShaderOptions.read("/foreshadow/safe-options-bsl.txt",
					Map.of("shadowMapResolution", Set.of("1536"), "shadowDistance", Set.of("192.0"),
							"SHADOW_COLOR", Set.of("false")),
					Map.of("shadowMapResolution", "1024", "shadowDistance", "128.0", "SHADOW_COLOR", "false")));
	static final SupportedPack PHOTON = new SupportedPack("Photon v1.4", "photon_v",
			"da0929b38f5fd99befaaa8cd141cbf60e1fad05b92d916d0eeeee7c79f86c0fd", 3_857_333,
			ShaderOptions.read("/foreshadow/safe-options-photon.txt",
					Map.of("SHADOW_COLOR", Set.of("false"), "ENTITY_SHADOWS", Set.of("false")),
					Map.of("shadowMapResolution", "1024", "SHADOW_COLOR", "false", "ENTITY_SHADOWS", "false")));

	static final List<SupportedPack> ALL = List.of(REIMAGINED, UNBOUND, BSL, PHOTON);
}
