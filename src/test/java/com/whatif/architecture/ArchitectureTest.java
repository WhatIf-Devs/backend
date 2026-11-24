package com.whatif.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** 운영 코드(src/main)에 의존 규칙을 적용한다. 규칙이 깨지면 테스트가 아니라 구조를 고친다. */
@AnalyzeClasses(packages = "com.whatif", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

	private static final ArchitectureRules RULES = ArchitectureRules.forRoot("com.whatif");

	@ArchTest
	static final ArchRule 컨트롤러는_레포지토리와_엔티티를_쓰지_않는다 = RULES.controllersDoNotUseRepositoriesOrEntities();

	@ArchTest
	static final ArchRule 서비스는_컨트롤러를_쓰지_않는다 = RULES.servicesDoNotUseControllers();

	@ArchTest
	static final ArchRule 레포지토리는_서비스와_컨트롤러를_쓰지_않는다 = RULES.repositoriesDoNotUseServicesOrControllers();

	@ArchTest
	static final ArchRule global은_domain을_참조하지_않는다 = RULES.globalDoesNotUseDomain();

	@ArchTest
	static final ArchRule 다른_도메인의_레포지토리와_엔티티를_직접_쓰지_않는다 = RULES.noOtherDomainRepositoriesOrEntities();

	@ArchTest
	static final ArchRule 도메인은_정해진_방향으로만_호출한다 = RULES.domainsDependOnlyInAllowedDirections();

	@ArchTest
	static final ArchRule 계산_엔진은_순수_코드다 = RULES.simulationEngineIsPure();

}
