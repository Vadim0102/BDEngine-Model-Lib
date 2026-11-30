package io.github.skubiak0903.bdengine;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonParser;

class BDProjectConverterTest {
	@TempDir
	Path tempDir;

	@Test
	void convertsPrj2AndKeepsUnknownModelData() throws Exception {
		String project = """
				[{"isCollection":true,"name":"Проект","uuid":"project-id","children":[
				  {"isMarker":true,"name":"Marker","tag":"custom-tag"},
				  {"isInteraction":true,"name":"Seat","seat":true,"commandsBefore":"say hi"}
				],"customMetadata":{"key":"value"}}]
				""";
		Path input = tempDir.resolve("model.bdengine");
		Path output = tempDir.resolve("converted.json");
		writePrj2(input, "assets/model.json", project);

		BDProjectConverter.convert(input, output);

		assertEquals(project, BDProjectConverter.readProject(input));
		assertEquals(JsonParser.parseString(project),
				JsonParser.parseString(Files.readString(output, StandardCharsets.UTF_8)));
	}

	@Test
	void selectsProjectEntryWhenContainerHasMoreThanOneModel() throws Exception {
		String first = """
				{"isCollection":true,"name":"First","children":[]}
				""";
		String second = """
				{"isCollection":true,"name":"Second","children":[]}
				""";
		Path input = tempDir.resolve("models.bdengine");
		Path output = tempDir.resolve("selected.json");
		writePrj2(input, "first.json", first, "second.json", second);

		BDProjectConverter.convert(input, output, "second.json");

		assertEquals(JsonParser.parseString(second),
				JsonParser.parseString(BDProjectConverter.readProject(input, "second.json")));
		assertEquals("Second", JsonParser.parseString(Files.readString(output))
				.getAsJsonObject().get("name").getAsString());
	}

	@Test
	void readsPlainProjectJsonWithoutRewritingIt() throws Exception {
		String project = """
				{"isCollection":true,"name":"Plain","children":[]}
				""";
		Path input = tempDir.resolve("scene.json");
		Files.writeString(input, project, StandardCharsets.UTF_8);

		assertEquals(project, BDProjectConverter.readProject(input));
	}

	private static void writePrj2(Path output, String... nameAndJson) throws Exception {
		ByteArrayOutputStream raw = new ByteArrayOutputStream();
		try (DataOutputStream data = new DataOutputStream(raw)) {
			data.write(new byte[] { 'P', 'R', 'J', '2' });
			data.writeByte(1);
			writeLittleEndianInt(data, nameAndJson.length / 2);
			for (int index = 0; index < nameAndJson.length; index += 2) {
				byte[] name = nameAndJson[index].getBytes(StandardCharsets.UTF_8);
				byte[] content = nameAndJson[index + 1].getBytes(StandardCharsets.UTF_8);
				writeLittleEndianShort(data, name.length);
				data.write(name);
				writeLittleEndianInt(data, content.length);
				data.write(content);
			}
		}
		try (GZIPOutputStream gzip = new GZIPOutputStream(Files.newOutputStream(output))) {
			gzip.write(raw.toByteArray());
		}
	}

	private static void writeLittleEndianInt(DataOutputStream output, int value) throws Exception {
		output.writeByte(value);
		output.writeByte(value >>> 8);
		output.writeByte(value >>> 16);
		output.writeByte(value >>> 24);
	}

	private static void writeLittleEndianShort(DataOutputStream output, int value) throws Exception {
		output.writeByte(value);
		output.writeByte(value >>> 8);
	}
}
