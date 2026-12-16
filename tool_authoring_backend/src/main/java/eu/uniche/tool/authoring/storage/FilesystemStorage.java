package eu.uniche.tool.authoring.storage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import eu.uniche.tool.authoring.AppProperties;

/** {@link FileStorage} on a directory, which is a mounted volume in every deployment. */
@Component
class FilesystemStorage implements FileStorage {

	// Lower-case segments of letters, digits and hyphens, separated by single slashes. No dots, so
	// a key can never climb out of the root with "..".
	private static final Pattern KEY = Pattern.compile("[a-z0-9-]+(/[a-z0-9-]+)*");

	private final Path root;

	FilesystemStorage(AppProperties properties) {
		this.root = properties.storage().dir().toAbsolutePath().normalize();
	}

	@Override
	public void save(String key, byte[] bytes) {
		Path target = resolve(key);
		try {
			Files.createDirectories(target.getParent());
			// Write beside the target and move it into place, so a reader never sees half a file.
			Path temporary = Files.createTempFile(target.getParent(), "upload-", ".tmp");
			Files.write(temporary, bytes);
			Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Could not store " + key, ex);
		}
	}

	@Override
	public Optional<byte[]> load(String key) {
		try {
			return Optional.of(Files.readAllBytes(resolve(key)));
		}
		catch (NoSuchFileException ex) {
			return Optional.empty();
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Could not read " + key, ex);
		}
	}

	@Override
	public void delete(String key) {
		try {
			Files.deleteIfExists(resolve(key));
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Could not delete " + key, ex);
		}
	}

	private Path resolve(String key) {
		if (key == null || !KEY.matcher(key).matches()) {
			throw new IllegalArgumentException("Invalid storage key");
		}
		Path path = root.resolve(key).normalize();
		if (!path.startsWith(root)) {
			throw new IllegalArgumentException("Invalid storage key");
		}
		return path;
	}

}
