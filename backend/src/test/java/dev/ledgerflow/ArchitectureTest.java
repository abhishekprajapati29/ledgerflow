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
    static final ArchRule onlyMessagingModulesTalkToKafka =
            noClasses().that().resideOutsideOfPackages("dev.ledgerflow.outbox..", "dev.ledgerflow.notification..")
                    .should().dependOnClassesThat().resideInAnyPackage("org.springframework.kafka..", "org.apache.kafka..")
                    .because("producers go through the outbox and consumers live in notification");

    @ArchTest
    static final ArchRule consumersDoNotDependOnProducerClasses =
            noClasses().that().resideInAPackage("dev.ledgerflow.notification..")
                    .should().dependOnClassesThat().resideInAPackage("dev.ledgerflow.transfer..")
                    .because("consumers read events through their own message types (tolerant reader)");

    @ArchTest
    static final ArchRule controllersDoNotUseRepositoriesDirectly =
            noClasses().that().haveSimpleNameEndingWith("Controller")
                    .should().dependOnClassesThat().haveSimpleNameEndingWith("Repository")
                    .because("controllers translate HTTP; business rules and queries live in services");
}
