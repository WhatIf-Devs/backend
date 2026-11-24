package com.whatif.architecture;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import java.util.Map;
import java.util.Set;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

/**
 * AGENTS.md "패키지 구조"의 의존 규칙. {루트}.domain.{도메인}을 도메인으로, {루트}.global을 공통 코드로 본다.
 * 도메인 코드가 아직 없어도 실패하지 않도록 allowEmptyShould(true)를 둔다.
 */
final class ArchitectureRules {

	private static final DescribedPredicate<JavaClass> ENUM = DescribedPredicate.describe("열거형", JavaClass::isEnum);

	private static final Map<String, Set<String>> ALLOWED_DOMAIN_DEPENDENCIES = Map.of(
		"ai", Set.of("simulation"),
		"scenario", Set.of("simulation"),
		"user", Set.of("scenario")
	);

	private final String domainRoot;
	private final String globalRoot;

	private ArchitectureRules(String root) {
		this.domainRoot = root + ".domain";
		this.globalRoot = root + ".global";
	}

	static ArchitectureRules forRoot(String root) {
		return new ArchitectureRules(root);
	}

	/** 컨트롤러는 서비스만 부른다. 엔티티를 응답으로 내보내지 않는다 (entity 패키지의 열거형은 허용). */
	ArchRule controllersDoNotUseRepositoriesOrEntities() {
		DescribedPredicate<JavaClass> repositoryOrEntityClass = resideInAPackage(layer("repository"))
			.or(resideInAPackage(layer("entity")).and(not(ENUM)))
			.as("repository 패키지의 클래스 또는 entity 패키지의 열거형이 아닌 클래스");
		return noClasses().that().resideInAPackage(layer("controller"))
			.should().dependOnClassesThat(repositoryOrEntityClass)
			.because("컨트롤러는 서비스만 부르고 엔티티를 응답으로 내보내지 않는다")
			.allowEmptyShould(true);
	}

	/** 서비스는 컨트롤러의 요청·응답 객체와 성공 코드를 모른다. */
	ArchRule servicesDoNotUseControllers() {
		return noClasses().that().resideInAPackage(layer("service"))
			.should().dependOnClassesThat().resideInAPackage(layer("controller"))
			.because("컨트롤러의 요청 객체를 서비스에 그대로 넘기지 않고, 성공 코드는 컨트롤러만 쓴다")
			.allowEmptyShould(true);
	}

	ArchRule repositoriesDoNotUseServicesOrControllers() {
		return noClasses().that().resideInAPackage(layer("repository"))
			.should().dependOnClassesThat().resideInAnyPackage(layer("service"), layer("controller"))
			.allowEmptyShould(true);
	}

	ArchRule globalDoesNotUseDomain() {
		return noClasses().that().resideInAPackage(globalRoot + "..")
			.should().dependOnClassesThat().resideInAPackage(domainRoot + "..")
			.because("global은 domain을 참조하지 않는다")
			.allowEmptyShould(true);
	}

	/** 다른 도메인은 그 도메인의 서비스만 부른다. 남의 레포지토리·엔티티를 직접 쓰지 않는다. */
	ArchRule noOtherDomainRepositoriesOrEntities() {
		return classes().that().resideInAPackage(domainRoot + "..")
			.should(notDependOnOtherDomainRepositoriesOrEntities())
			.because("다른 도메인은 그 도메인의 서비스만 부른다 (entity 패키지의 열거형은 허용)")
			.allowEmptyShould(true);
	}

	/** 계산 엔진은 DB·AI·웹 없이 입력만으로 결과를 내는 순수 코드다. 같은 입력이면 항상 같은 결과가 나와야 한다. */
	ArchRule simulationEngineIsPure() {
		return noClasses().that().resideInAPackage(domainRoot + ".simulation.engine..")
			.should().dependOnClassesThat().resideInAnyPackage(
				"org.springframework..", "jakarta.persistence..", "java.sql..", "javax.sql..", globalRoot + "..",
				domainRoot + ".ai..", domainRoot + ".scenario..", domainRoot + ".product..", domainRoot + ".user..")
			.because("계산 엔진은 스프링, DB, 다른 도메인에 의존하지 않는다")
			.allowEmptyShould(true);
	}

	/**
	 * 도메인 호출은 AGENTS.md에 적은 방향만 허용한다 (ai → simulation, scenario → simulation, user → scenario).
	 * 새 방향이 필요하면 문서와 이 목록을 함께 고친다.
	 */
	ArchRule domainsDependOnlyInAllowedDirections() {
		return classes().that().resideInAPackage(domainRoot + "..")
			.should(dependOnlyOnAllowedDomains())
			.because("도메인 호출 방향은 ai → simulation, scenario → simulation, user → scenario만 허용한다")
			.allowEmptyShould(true);
	}

	private ArchCondition<JavaClass> dependOnlyOnAllowedDomains() {
		return new ArchCondition<>("허용된 방향의 도메인에만 의존한다") {
			@Override
			public void check(JavaClass origin, ConditionEvents events) {
				String originDomain = domainOf(origin.getPackageName());
				Set<String> allowed = ALLOWED_DOMAIN_DEPENDENCIES.getOrDefault(originDomain, Set.of());
				for (Dependency dependency : origin.getDirectDependenciesFromSelf()) {
					String targetDomain = domainOf(dependency.getTargetClass().getBaseComponentType().getPackageName());
					if (targetDomain == null || targetDomain.equals(originDomain) || allowed.contains(targetDomain)) {
						continue;
					}
					events.add(SimpleConditionEvent.violated(dependency, dependency.getDescription()));
				}
			}
		};
	}

	private String layer(String name) {
		return domainRoot + ".*." + name + "..";
	}

	private ArchCondition<JavaClass> notDependOnOtherDomainRepositoriesOrEntities() {
		return new ArchCondition<>("다른 도메인의 repository·entity에 의존하지 않는다") {
			@Override
			public void check(JavaClass origin, ConditionEvents events) {
				String originDomain = domainOf(origin.getPackageName());
				for (Dependency dependency : origin.getDirectDependenciesFromSelf()) {
					JavaClass target = dependency.getTargetClass().getBaseComponentType();
					String targetPackage = target.getPackageName();
					String targetDomain = domainOf(targetPackage);
					if (targetDomain == null || targetDomain.equals(originDomain)) {
						continue;
					}
					String targetDomainPackage = domainRoot + "." + targetDomain + ".";
					boolean inRepository = (targetPackage + ".").startsWith(targetDomainPackage + "repository.");
					boolean inEntity = (targetPackage + ".").startsWith(targetDomainPackage + "entity.");
					if (inRepository || (inEntity && !target.isEnum())) {
						events.add(SimpleConditionEvent.violated(dependency, dependency.getDescription()));
					}
				}
			}
		};
	}

	private String domainOf(String packageName) {
		String prefix = domainRoot + ".";
		if (!packageName.startsWith(prefix)) {
			return null;
		}
		String rest = packageName.substring(prefix.length());
		int dot = rest.indexOf('.');
		return dot < 0 ? rest : rest.substring(0, dot);
	}

}
