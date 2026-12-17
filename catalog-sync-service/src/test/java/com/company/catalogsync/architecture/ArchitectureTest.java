package com.company.catalogsync.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Keeps the layered package layout honest:
 * controller -> service (interfaces) -> service.impl -> repository -> entity, with dto/enums/model shared.
 */
@AnalyzeClasses(packages = "com.company.catalogsync", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final String P = "com.company.catalogsync.";

    @ArchTest
    static final ArchRule nothingDependsOnControllers = noClasses().that().resideOutsideOfPackage(P + "controller..")
            .should().dependOnClassesThat().resideInAPackage(P + "controller..");

    @ArchTest
    static final ArchRule controllersUseServicesNotRepositories = noClasses().that().resideInAPackage(P + "controller..")
            .should().dependOnClassesThat().resideInAnyPackage(P + "repository..", P + "entity..", P + "service.impl..");

    @ArchTest
    static final ArchRule onlyImplementationsUseImplClasses = noClasses().that().resideOutsideOfPackages(P + "service.impl..", P + "config..")
            .should().dependOnClassesThat().resideInAPackage(P + "service.impl..");

    @ArchTest
    static final ArchRule serviceFolderHoldsInterfaces = classes().that().resideInAPackage(P + "service")
            .should().beInterfaces();

    @ArchTest
    static final ArchRule implementationsAreNamedImpl = classes().that().resideInAPackage(P + "service.impl")
            .and().areTopLevelClasses().should().haveSimpleNameEndingWith("Impl");

    @ArchTest
    static final ArchRule sharedTypesStayPlain = noClasses()
            .that().resideInAnyPackage(P + "enums..", P + "model..", P + "dto..", P + "entity..")
            .should().dependOnClassesThat().resideInAnyPackage(P + "service..", P + "repository..", P + "controller..",
                    P + "ingestion..", P + "integration..");

    @ArchTest
    static final ArchRule repositoriesDoNotCallServices = noClasses().that().resideInAPackage(P + "repository..")
            .should().dependOnClassesThat().resideInAnyPackage(P + "service..", P + "controller..", P + "ingestion..");

    @ArchTest
    static final ArchRule validationIsFrameworkFree = noClasses().that().resideInAnyPackage(P + "validation..", P + "enums..")
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta.persistence..");
}
