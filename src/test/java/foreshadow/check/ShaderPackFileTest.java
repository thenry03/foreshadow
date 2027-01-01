package foreshadow.check;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShaderPackFileTest {
	private static final ShaderOptions NO_OPTIONS = new ShaderOptions(Set.of(), Map.of(), Map.of("A", "1"));
	/** The SHA-256 of "abc" and of "xyz". */
	private static final SupportedPack ABC = new SupportedPack("Pack A v1", "PackA_v",
			"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", 3, NO_OPTIONS);
	private static final SupportedPack XYZ = new SupportedPack("Pack X r1", "PackX_r",
			"3608bca1e44ea6c4d268eb6db02260269892c0b42b86bbf1e77a6fa16c3c9282", 3, NO_OPTIONS);

	@TempDir
	Path directory;

	private ShaderPackFile read(String name) {
		return ShaderPackFile.read(directory, name, List.of(ABC, XYZ));
	}

	@Test
	void eachPackIsFoundByItsContentWhateverItsName() throws IOException {
		Files.writeString(directory.resolve("one.zip"), "abc");
		Files.writeString(directory.resolve("two.zip"), "xyz");
		assertSame(ABC, read("one.zip").pack());
		assertNull(read("one.zip").problem());
		assertNull(read("one.zip").warning());
		assertSame(XYZ, read("two.zip").pack());
	}

	@Test
	void aChangedPackIsNotSupported() throws IOException {
		Files.writeString(directory.resolve("same size.zip"), "abd");
		Files.writeString(directory.resolve("longer.zip"), "abcd");
		assertNull(read("longer.zip").pack());
		assertNull(read("same size.zip").pack());
		assertEquals("It works only with Pack A v1 or Pack X r1, or with other versions of them under their original"
				+ " file names, and this is same size.zip.", read("same size.zip").problem());
	}

	@Test
	void anotherVersionIsFoundByItsNameAndComesWithAWarning() throws IOException {
		for (String name : List.of("PackA_v2.zip", "PackA_v1.10.3.zip", "PackA_v1.3b.zip")) {
			Files.writeString(directory.resolve(name), "abcd");
			assertSame(ABC, read(name).pack(), name);
			assertNull(read(name).problem());
			assertEquals(name + " hasn't been tested with the cache, only Pack A v1. If shadows look wrong, switch the"
					+ " shadow cache off in the video settings.", read(name).warning());
		}
	}

	/** Packs that are made from a known one draw their shadows in their own way. */
	@Test
	void aNameWithAnythingMoreIsNotAnotherVersion() throws IOException {
		for (String name : List.of("PackA_v1 + Patches_2.zip", "PackA_v.zip", "My PackA_v2.zip", "PackA_v2.zip.zip",
				"PackA_r2.zip")) {
			Files.writeString(directory.resolve(name), "abcd");
			assertNull(read(name).pack(), name);
			assertNull(read(name).warning(), name);
		}
	}

	@Test
	void theFilesOfTheSupportedPacksAreFoundByTheirNames() throws IOException {
		Map<String, SupportedPack> names = Map.of("ComplementaryReimagined_r5.9.3.zip", SupportedPack.REIMAGINED,
				"ComplementaryUnbound_r5.11.zip", SupportedPack.UNBOUND, "BSL_v10.1.9.zip", SupportedPack.BSL,
				"photon_v1.3b.zip", SupportedPack.PHOTON);
		for (Map.Entry<String, SupportedPack> entry : names.entrySet()) {
			Files.writeString(directory.resolve(entry.getKey()), "abcd");
			assertSame(entry.getValue(), ShaderPackFile.read(directory, entry.getKey()).pack());
		}
	}

	@Test
	void aFolderOrAMissingFileIsAProblem() throws IOException {
		Files.createDirectory(directory.resolve("folder"));
		assertTrue(read("folder").problem().startsWith("The shader pack is a folder."));
		assertNull(read("folder").pack());
		assertTrue(read("missing.zip").problem().contains("can't be read"));
	}

	@Test
	void everySupportedPackHasItsOwnFile() {
		assertEquals(List.of(SupportedPack.REIMAGINED, SupportedPack.UNBOUND, SupportedPack.BSL, SupportedPack.PHOTON),
				SupportedPack.ALL);
		assertEquals("f40440916515ce17ce51f86a974b3fcbf40b29a776138ab2d31d3a2a6cc5a928", SupportedPack.REIMAGINED.sha256());
		assertEquals("1e0f191d15966f70f5369217a61230b2d6b13975921503ff6dd1cd9f7d2759c4", SupportedPack.UNBOUND.sha256());
		assertEquals("4a4d282e0adbabc5d4eb6dfabc53c035ddbbf237e1f27fa784d840cb4a8923a9", SupportedPack.BSL.sha256());
		assertEquals("da0929b38f5fd99befaaa8cd141cbf60e1fad05b92d916d0eeeee7c79f86c0fd", SupportedPack.PHOTON.sha256());
		assertNotSame(SupportedPack.REIMAGINED.options(), SupportedPack.UNBOUND.options());
	}
}
