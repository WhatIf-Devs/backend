package com.whatif.domain.ai.service.prompt;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * src/main/resources/ai/의 지시문과 스키마를 읽는다.
 * 배포 이미지에는 저장소의 ai/ 폴더가 없으므로 리소스로 복사한 파일만 읽는다.
 * 서버가 켜질 때 한 번에 모두 읽어서, 파일이 빠졌으면 기동 단계에서 바로 알 수 있게 한다.
 */
@Component
public class PromptLoader {

	private final Map<AiTask, AiPrompt> prompts;

	public PromptLoader() {
		Map<AiTask, AiPrompt> loaded = new EnumMap<>(AiTask.class);
		for (AiTask task : AiTask.values()) {
			loaded.put(task, new AiPrompt(read(task.promptPath()), read(task.schemaPath())));
		}
		this.prompts = Collections.unmodifiableMap(loaded);
	}

	public AiPrompt get(AiTask task) {
		return prompts.get(task);
	}

	private static String read(String path) {
		ClassPathResource resource = new ClassPathResource(path);
		try (InputStream in = resource.getInputStream()) {
			String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
			if (text.isBlank()) {
				throw new IllegalStateException("AI 리소스가 비어 있습니다: " + path);
			}
			return text;
		} catch (IOException e) {
			throw new UncheckedIOException("AI 리소스를 읽지 못했습니다: " + path, e);
		}
	}

}
