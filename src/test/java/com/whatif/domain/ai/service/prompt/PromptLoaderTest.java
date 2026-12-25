package com.whatif.domain.ai.service.prompt;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class PromptLoaderTest {

	private final PromptLoader loader = new PromptLoader();
	private final JsonMapper jsonMapper = JsonMapper.builder().build();

	@Test
	@DisplayName("작업 5가지의 지시문과 스키마를 모두 읽고, 스키마는 JSON 객체다")
	void loadsAllTasks() {
		for (AiTask task : AiTask.values()) {
			AiPrompt prompt = loader.get(task);

			assertThat(prompt.systemInstruction()).as("%s 지시문", task).isNotBlank();
			JsonNode schema = jsonMapper.readTree(prompt.responseSchema());
			assertThat(schema.isObject()).as("%s 스키마", task).isTrue();
		}
	}

	@Test
	@DisplayName("설명 작업 2가지는 같은 지시문을 쓰고 스키마만 다르다")
	void explainTasksShareInstruction() {
		AiPrompt change = loader.get(AiTask.EXPLAIN_CHANGE);
		AiPrompt answer = loader.get(AiTask.EXPLAIN_ANSWER);

		assertThat(change.systemInstruction()).isEqualTo(answer.systemInstruction());
		assertThat(change.responseSchema()).isNotEqualTo(answer.responseSchema());
	}

}
