package foreshadow.check;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Recognises the shader packs the mod knows by the SHA-256 of their zip. The file is only read, never changed.
 *
 * @param pack the supported pack, or null.
 * @param problem a sentence that says why it is none, or null. Holds no path, only the file's name.
 */
public record ShaderPackFile(SupportedPack pack, String problem) {
	private static final int BUFFER_BYTES = 1 << 16;

	public static ShaderPackFile read(Path directory, String packName) {
		return read(directory, packName, SupportedPack.ALL);
	}

	static ShaderPackFile read(Path directory, String packName, List<SupportedPack> supported) {
		String names = supported.stream().map(SupportedPack::name).collect(Collectors.joining(" or "));
		Path pack = directory.resolve(packName);
		if (Files.isDirectory(pack)) {
			return new ShaderPackFile(null,
					"The shader pack is a folder. It works only with the original zip of " + names + ".");
		}
		try {
			long bytes = Files.size(pack);
			for (SupportedPack known : supported) {
				// the size first: a large pack takes long to read
				if (bytes == known.bytes() && sha256(pack).equals(known.sha256())) {
					return new ShaderPackFile(known, null);
				}
			}
			return new ShaderPackFile(null,
					"It works only with the unchanged " + names + ", and this is " + packName + ".");
		} catch (IOException exception) {
			return new ShaderPackFile(null,
					"The shader pack " + packName + " can't be read (" + exception.getClass().getSimpleName() + ").");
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
