package com.openkindlerss.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.OpenKindleRssApplication;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ModuleArchitectureTest {

    private static final String ROOT = "com.openkindlerss";
    private static final List<String> MODULES = List.of(
            "identity",
            "catalog",
            "subscription",
            "ingestion",
            "content",
            "library",
            "delivery",
            "epub",
            "mail",
            "operations");
    private static final JavaClasses PRODUCTION_CLASSES = new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages(ROOT);

    @Test
    void importsOnlyProductionClasses() {
        List<String> classNames = new ArrayList<>();
        for (JavaClass javaClass : PRODUCTION_CLASSES) {
            classNames.add(javaClass.getName());
        }

        assertThat(classNames).contains(OpenKindleRssApplication.class.getName());
        assertThat(classNames).doesNotContain(ModuleArchitectureTest.class.getName());
    }

    @Test
    void productionCodeLivesInKnownModulesOrFoundationalPackages() {
        List<String> allowedPackages = new ArrayList<>(List.of(ROOT + ".config..", ROOT + ".common.."));
        for (String module : MODULES) {
            String moduleRoot = ROOT + "." + module;
            allowedPackages.add(moduleRoot + ".domain..");
            allowedPackages.add(moduleRoot + ".application..");
            allowedPackages.add(moduleRoot + ".adapter..");
        }

        classes()
                .that().resideInAPackage(ROOT + "..")
                .and().doNotHaveFullyQualifiedName(OpenKindleRssApplication.class.getName())
                .should().resideInAnyPackage(allowedPackages.toArray(String[]::new))
                .because("业务代码必须位于 docs/03 定义的模块分层，共享代码只允许放入受限的 common/config")
                .allowEmptyShould(true)
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void modulesAreFreeOfCycles() {
        slices()
                .matching(ROOT + ".(*)..")
                .should().beFreeOfCycles()
                .because("模块化单体不得形成跨模块循环依赖")
                .allowEmptyShould(true)
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void crossModuleDependenciesTargetApplicationPackagesOnly() {
        for (String module : MODULES) {
            String moduleRoot = ROOT + "." + module;
            noClasses()
                    .that().resideInAPackage(ROOT + "..")
                    .and().resideOutsideOfPackage(moduleRoot + "..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage(moduleRoot + ".domain..", moduleRoot + ".adapter..")
                    .because("其他模块只能通过 " + moduleRoot + ".application 协作，不能直接访问领域或适配器")
                    .allowEmptyShould(true)
                    .check(PRODUCTION_CLASSES);
        }
    }

    @Test
    void domainDependsOnlyOnJavaAndOwnDomainOrCommon() {
        for (String module : MODULES) {
            String domainPackage = ROOT + "." + module + ".domain..";
            classes()
                    .that().resideInAPackage(domainPackage)
                    .should().onlyDependOnClassesThat()
                    .resideInAnyPackage("java..", ROOT + "." + module + ".domain..", ROOT + ".common..")
                    .because("领域对象不能依赖 Spring、ORM、抓取库或其他模块实现")
                    .allowEmptyShould(true)
                    .check(PRODUCTION_CLASSES);
        }
    }

    @Test
    void applicationDoesNotDependOnAdapters() {
        for (String module : MODULES) {
            String moduleRoot = ROOT + "." + module;
            noClasses()
                    .that().resideInAPackage(moduleRoot + ".application..")
                    .should().dependOnClassesThat().resideInAPackage(moduleRoot + ".adapter..")
                    .because("依赖方向必须为 adapter -> application -> domain")
                    .allowEmptyShould(true)
                    .check(PRODUCTION_CLASSES);
        }
    }

    @Test
    void foundationalPackagesDoNotDependOnBusinessModules() {
        String[] modulePackages = MODULES.stream()
                .map(module -> ROOT + "." + module + "..")
                .toArray(String[]::new);

        noClasses()
                .that().resideInAnyPackage(ROOT + ".config..", ROOT + ".common..")
                .should().dependOnClassesThat().resideInAnyPackage(modulePackages)
                .because("config 与 common 不应反向依赖业务模块")
                .allowEmptyShould(true)
                .check(PRODUCTION_CLASSES);
    }
}
