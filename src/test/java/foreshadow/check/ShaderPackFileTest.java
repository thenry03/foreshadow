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
	private static final SupportedPack ABC = new SupportedPack("Pack A",
			"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", 3, NO_OPTIONS);
	private static final SupportedPack XYZ = new SupportedPack("Pack X",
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
		assertSame(XYZ, read("two.zip").pack());
	}

	@Test
	void aChangedPackIsNotSupported() throws IOException {
		Files.writeString(directory.resolve("same size.zip"), "abd");
		Files.writeString(directory.resolve("longer.zip"), "abcd");
		assertNull(read("longer.zip").pack());
		assertNull(read("same size.zip").pack());
		assertEquals("It works only with the unchanged Pack A or Pack X, and this is same size.zip.",
				read("same size.zip").problem());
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
