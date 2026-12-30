package foreshadow.check;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Recognises the one shader pack the mod knows by the SHA-256 of its zip. The file is only read, never changed.
 */
public final class ShaderPackFile {
	static final String SUPPORTED_NAME = "Complementary Reimagined r5.10.1";
	/** Of ComplementaryReimagined_r5.10.1.zip as its author publishes it. */
	private static final String SUPPORTED_SHA_256 = "f40440916515ce17ce51f86a974b3fcbf40b29a776138ab2d31d3a2a6cc5a928";
	private static final long SUPPORTED_BYTES = 567_666;
	private static final int BUFFER_BYTES = 1 << 16;

	private ShaderPackFile() {
	}

	/**
	 * @return a sentence that says why this is not the supported pack, or null. Holds no path, only the file's name.
	 */
	public static String problem(Path directory, String packName) {
		Path pack = directory.resolve(packName);
		if (Files.isDirectory(pack)) {
			return "The shader pack is a folder. It works only with the original zip of " + SUPPORTED_NAME + ".";
		}
		try {
			// the size first: a large pack takes long to read
			return Files.size(pack) == SUPPORTED_BYTES && sha256(pack).equals(SUPPORTED_SHA_256) ? null
					: "It works only with the unchanged " + SUPPORTED_NAME + ", and this is " + packName + ".";
		} catch (IOException exception) {
			return "The shader pack " + packName + " can't be read (" + exception.getClass().getSimpleName() + ").";
		}
	}

	private static String sha256(Path file) throws IOException {
		MessageDigest digest;
		try {
			digest = MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 missing from the JVM", exception);
		}
		byte[] buffer = new byte[BUFFER_BYTES];
		try (InputStream stream = Files.newInputStream(file)) {
			int read;
			while ((read = stream.read(buffer)) > 0) {
				digest.update(buffer, 0, read);
			}
		}
		return HexFormat.of().formatHex(digest.digest());
	}
}
