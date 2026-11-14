package dev.ledgerflow;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** Module boundaries of the modular monolith, enforced at build time. */
@AnalyzeClasses(packages = "dev.ledgerflow", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule modulesHaveNoCycles =
            slices().matching("dev.ledgerflow.(*)..").should().beFreeOfCycles();

    @ArchTest
    static final ArchRule lowerModulesDoNotKnowAboutTransfers =
            noClasses().that().resideInAnyPackage("dev.ledgerflow.account..", "dev.ledgerflow.ledger..",
                            "dev.ledgerflow.outbox..", "dev.ledgerflow.common..")
                    .should().dependOnClassesThat().resideInAPackage("dev.ledgerflow.transfer..");

    @ArchTest
    static final ArchRule onlyTheOutboxTalksToKafka =
            noClasses().that().resideOutsideOfPackage("dev.ledgerflow.outbox..")
                    .should().dependOnClassesThat().resideInAPackage("org.springframework.kafka..");

    @ArchTest
    static final ArchRule controllersDoNotUseRepositoriesDirectly =
            noClasses().that().haveSimpleNameEndingWith("Controller")
                    .should().dependOnClassesThat().haveSimpleNameEndingWith("Repository")
                    .because("controllers translate HTTP; business rules and queries live in services");
}
