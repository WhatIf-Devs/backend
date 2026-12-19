package com.whatif.domain.ai.service.prompt;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 저장소의 ai/ 원본과 src/main/resources/ai/ 복사본이 같은지 확인한다.
 * 원본을 고치고 복사본을 안 고치면 여기서 실패한다. 테스트는 프로젝트 루트에서 돈다.
 */
class PromptResourceSyncTest {

	private static final Path SOURCE = Path.of("ai");
	private static final Path COPY = Path.of("src/main/resources/ai");

	@Test
	@DisplayName("프롬프트 4종의 복사본이 원본과 같다")
	void promptsAreInSync() throws IOException {
		assertSameFiles("prompts", ".system.txt", 4);
	}

	@Test
	@DisplayName("Gemini 스키마 5종의 복사본이 원본과 같다")
	void geminiSchemasAreInSync() throws IOException {
		assertSameFiles("schema/gemini", ".response-schema.json", 5);
	}

	private static void assertSameFiles(String dir, String suffix, int expectedCount) throws IOException {
		List<String> sourceNames = fileNames(SOURCE.resolve(dir), suffix);
		List<String> copyNames = fileNames(COPY.resolve(dir), suffix);

		assertThat(sourceNames).hasSize(expectedCount);
		assertThat(copyNames).as("복사본 목록").containsExactlyElementsOf(sourceNames);
		for (String name : sourceNames) {
			assertThat(read(COPY.resolve(dir).resolve(name)))
				.as("%s/%s 복사본", dir, name)
				.isEqualTo(read(SOURCE.resolve(dir).resolve(name)));
		}
	}

	// Windows에서 받으면 줄 끝이 CRLF일 수 있어서 LF로 맞춰 비교한다
	private static String read(Path file) throws IOException {
		return Files.readString(file).replace("\r\n", "\n");
	}

	private static List<String> fileNames(Path dir, String suffix) throws IOException {
		try (Stream<Path> files = Files.list(dir)) {
			return files.map(path -> path.getFileName().toString())
				.filter(name -> name.endsWith(suffix))
				.sorted()
				.toList();
		}
	}

}
