package foreshadow.check;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Recognises the shader packs the mod knows: the tested versions by the SHA-256 of their zip, others by their file name.
 * The file is only read, never changed.
 *
 * @param pack the supported pack, or null.
 * @param warning a sentence for the player if this version of the pack has not been tested, or null.
 * @param problem a sentence that says why it is none, or null. Holds no path, only the file's name.
 */
public record ShaderPackFile(SupportedPack pack, String warning, String problem) {
	private static final int BUFFER_BYTES = 1 << 16;
	/** What follows {@link SupportedPack#fileStart}. Anything more could be a pack made from a known one. */
	private static final Pattern VERSION = Pattern.compile("\\d+(\\.\\d+)*[a-z]?\\.zip");

	public static ShaderPackFile read(Path directory, String packName) {
		return read(directory, packName, SupportedPack.ALL);
	}

	static ShaderPackFile read(Path directory, String packName, List<SupportedPack> supported) {
		String names = supported.stream().map(SupportedPack::name).collect(Collectors.joining(" or "));
		Path pack = directory.resolve(packName);
		if (Files.isDirectory(pack)) {
			return new ShaderPackFile(null, null,
					"The shader pack is a folder. It works only with the original zip of " + names + ".");
		}
		try {
			long bytes = Files.size(pack);
			for (SupportedPack known : supported) {
				// the size first: a large pack takes long to read
				if (bytes == known.bytes() && sha256(pack).equals(known.sha256())) {
					return new ShaderPackFile(known, null, null);
				}
			}
			for (SupportedPack known : supported) {
				if (packName.startsWith(known.fileStart())
						&& VERSION.matcher(packName.substring(known.fileStart().length())).matches()) {
					return new ShaderPackFile(known, packName + " hasn't been tested with the cache, only " + known.name()
							+ ". If shadows look wrong, switch the shadow cache off in the video settings.", null);
				}
			}
			return new ShaderPackFile(null, null, "It works only with " + names
					+ ", or with other versions of them under their original file names, and this is " + packName + ".");
		} catch (IOException exception) {
			return new ShaderPackFile(null, null,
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
