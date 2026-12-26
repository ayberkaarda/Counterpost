package dev.counterpost;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.importer.ImportOption.DoNotIncludeTests;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

@AnalyzeClasses(packages = "dev.counterpost", importOptions = DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule packagesHaveNoCycles =
            slices().matching("dev.counterpost.(*)..").should().beFreeOfCycles();

    @ArchTest
    static final ArchRule accountsDoNotKnowWhoMovesMoney = noClasses()
            .that()
            .resideInAPackage("dev.counterpost.accounts..")
            .should()
            .dependOnClassesThat()
            .resideInAPackage("dev.counterpost.ledger..");

    /** The consumer could move to another process: it knows events, not the code that writes the ledger. */
    @ArchTest
    static final ArchRule theConsumerKnowsOnlyEvents = noClasses()
            .that()
            .resideInAPackage("dev.counterpost.activity..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("dev.counterpost.ledger..", "dev.counterpost.payments..", "dev.counterpost.balances..");
}
