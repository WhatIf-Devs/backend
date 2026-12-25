package com.whatif.global.client.gemini;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import com.whatif.global.client.gemini.GeminiProperties.Mode;

/**
 * application.yml의 gemini 기본값이 GeminiProperties로 그대로 들어가는지 확인한다.
 * 스프링 컨텍스트 없이 yml 파일만 읽는다. 환경 변수는 넣지 않으므로 키는 빈 값, 모델은 yml 기본값이 된다.
 */
class GeminiPropertiesTest {

	private static GeminiProperties bindApplicationYml() throws IOException {
		List<PropertySource<?>> sources = new YamlPropertySourceLoader()
			.load("application.yml", new ClassPathResource("application.yml"));
		Binder binder = new Binder(ConfigurationPropertySources.from(sources),
			new PropertySourcesPlaceholdersResolver(sources));
		return binder.bind("gemini", GeminiProperties.class).get();
	}

	@Test
	@DisplayName("yml 기본값: real 모드, 연결 3초, 읽기 20초, 모델 gemini-4-hydrogen")
	void defaults() throws IOException {
		GeminiProperties properties = bindApplicationYml();

		assertThat(properties.mode()).isEqualTo(Mode.REAL);
		assertThat(properties.baseUrl()).isEqualTo("https://generativelanguage.googleapis.com/v1beta");
		assertThat(properties.interpretModel()).isEqualTo("gemini-4-hydrogen");
		assertThat(properties.answerModel()).isEqualTo("gemini-4-hydrogen");
		assertThat(properties.connectTimeout()).isEqualTo(Duration.ofSeconds(3));
		assertThat(properties.readTimeout()).isEqualTo(Duration.ofSeconds(20));
	}

	@Test
	@DisplayName("GEMINI_API_KEY가 없으면 키는 빈 값으로 묶이고 toString에도 키 자리가 '(없음)'으로 나온다")
	void emptyKeyWhenEnvMissing() throws IOException {
		GeminiProperties properties = bindApplicationYml();

		assertThat(properties.hasApiKey()).isFalse();
		assertThat(properties.toString()).contains("apiKey=(없음)");
	}

}
