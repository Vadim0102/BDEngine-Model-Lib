package io.github.skubiak0903.bdengine;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Converts a BDEngine PRJ2 project file into a readable model JSON file.
 */
public final class BDProjectConverter {
	private static final byte[] PRJ2_MAGIC = "PRJ2".getBytes(StandardCharsets.US_ASCII);
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private BDProjectConverter() {}

	public static void main(String[] args) {
		if (args.length < 1 || args.length > 3) {
			System.err.println("Usage: java -jar bdengine-model-lib.jar <input.bdengine|model.json> [output.json] [project-entry.json]");
			System.exit(2);
			return;
		}

		try {
			Path input = Path.of(args[0]);
			Path output = args.length >= 2 ? Path.of(args[1]) : defaultOutput(input);
			String entry = args.length == 3 ? args[2] : null;
			convert(input, output, entry);
			System.out.println("Model JSON written to " + output.toAbsolutePath());
		} catch (Exception exception) {
			System.err.println("Conversion failed: " + exception.getMessage());
			System.exit(1);
		}
	}

	public static void convert(Path input, Path output) throws IOException {
		convert(input, output, null);
	}

	public static void convert(Path input, Path output, String projectEntry) throws IOException {
		java.util.Objects.requireNonNull(output, "output");
		String project = readProject(input, projectEntry);
		JsonElement parsed = JsonParser.parseString(project);
		Path parent = output.toAbsolutePath().getParent();
		if (parent != null) Files.createDirectories(parent);
		Files.writeString(output, GSON.toJson(parsed) + System.lineSeparator(), StandardCharsets.UTF_8);
	}

	/**
	 * Reads and validates a BDEngine project JSON file or PRJ2 {@code .bdengine} container.
	 */
	public static String readProject(Path input) throws IOException {
		return readProject(input, null);
	}

	/**
	 * Reads a BDEngine project, selecting an archive entry when the container has multiple projects.
	 */
	public static String readProject(Path input, String projectEntry) throws IOException {
		java.util.Objects.requireNonNull(input, "input");
		byte[] source = Files.readAllBytes(input);
		byte[] json;
		if (startsWith(source, new byte[] { 0x1f, (byte) 0x8b })) {
			json = findProjectJson(readPrj2(source), projectEntry);
		} else {
			if (projectEntry != null) {
				throw new IllegalArgumentException("A project entry can only be selected from a .bdengine container.");
			}
			json = source;
		}

		JsonElement parsed;
		try {
			parsed = JsonParser.parseString(new String(json, StandardCharsets.UTF_8));
		} catch (RuntimeException exception) {
			throw new IOException("The selected project entry is not valid JSON.", exception);
		}
		if (!containsProject(parsed)) {
			throw new IOException("The JSON does not contain a BDEngine project (isCollection: true).");
		}
		return new String(json, StandardCharsets.UTF_8);
	}

	private static Path defaultOutput(Path input) {
		String fileName = input.getFileName().toString();
		int extension = fileName.lastIndexOf('.');
		String outputName = extension > 0 ? fileName.substring(0, extension) + ".json" : fileName + ".json";
		return input.resolveSibling(outputName);
	}

	private static List<ArchiveEntry> readPrj2(byte[] compressed) throws IOException {
		byte[] data;
		try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(compressed));
			 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			gzip.transferTo(output);
			data = output.toByteArray();
		}

		ByteBuffer buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
		requireRemaining(buffer, 9);
		for (byte magicByte : PRJ2_MAGIC) {
			if (buffer.get() != magicByte) throw new IOException("GZIP content is not a PRJ2 container.");
		}
		int version = Byte.toUnsignedInt(buffer.get());
		long fileCount = Integer.toUnsignedLong(buffer.getInt());
		if (fileCount > Integer.MAX_VALUE || fileCount > buffer.remaining() / 6L) {
			throw new IOException("Invalid PRJ2 file count: " + fileCount);
		}

		List<ArchiveEntry> entries = new ArrayList<>((int) fileCount);
		for (long index = 0; index < fileCount; index++) {
			requireRemaining(buffer, 2);
			int nameLength = Short.toUnsignedInt(buffer.getShort());
			requireRemaining(buffer, nameLength + 4);
			byte[] nameBytes = new byte[nameLength];
			buffer.get(nameBytes);
			String name = new String(nameBytes, StandardCharsets.UTF_8);

			long contentLength = Integer.toUnsignedLong(buffer.getInt());
			if (contentLength > buffer.remaining() || contentLength > Integer.MAX_VALUE) {
				throw new IOException("Invalid content length for PRJ2 entry: " + name);
			}
			byte[] content = new byte[(int) contentLength];
			buffer.get(content);
			entries.add(new ArchiveEntry(name, content));
		}
		if (entries.isEmpty()) throw new IOException("PRJ2 container contains no files (version " + version + ").");
		return entries;
	}

	private static byte[] findProjectJson(List<ArchiveEntry> entries, String selectedEntry) throws IOException {
		List<ArchiveEntry> candidates = new ArrayList<>();
		for (ArchiveEntry entry : entries) {
			if (!entry.name().toLowerCase(Locale.ROOT).endsWith(".json")) continue;
			if (selectedEntry != null && !entry.name().equals(selectedEntry)) continue;
			try {
				if (containsProject(JsonParser.parseString(new String(entry.content(), StandardCharsets.UTF_8)))) {
					candidates.add(entry);
				}
			} catch (RuntimeException ignored) {
				// Non-project JSON resources in a container are not model candidates.
			}
		}

		if (selectedEntry != null && candidates.isEmpty()) {
			throw new IOException("No BDEngine project JSON found at archive entry '" + selectedEntry + "'.");
		}
		if (candidates.isEmpty()) throw new IOException("No BDEngine project JSON found in the PRJ2 container.");
		if (candidates.size() > 1) {
			String names = candidates.stream().map(ArchiveEntry::name).reduce((a, b) -> a + ", " + b).orElse("");
			throw new IOException("Multiple project JSON entries found (" + names + "). Specify the third argument to select one.");
		}
		return candidates.get(0).content();
	}

	private static boolean containsProject(JsonElement element) {
		if (element.isJsonObject()) {
			JsonObject object = element.getAsJsonObject();
			return object.has("isCollection") && object.get("isCollection").isJsonPrimitive()
					&& object.get("isCollection").getAsBoolean();
		}
		if (element.isJsonArray()) {
			for (JsonElement child : element.getAsJsonArray()) {
				if (containsProject(child)) return true;
			}
		}
		return false;
	}

	private static boolean startsWith(byte[] value, byte[] prefix) {
		if (value.length < prefix.length) return false;
		for (int index = 0; index < prefix.length; index++) {
			if (value[index] != prefix[index]) return false;
		}
		return true;
	}

	private static void requireRemaining(ByteBuffer buffer, int count) throws IOException {
		if (count < 0 || buffer.remaining() < count) throw new IOException("Truncated PRJ2 container.");
	}

	private record ArchiveEntry(String name, byte[] content) {}
}
