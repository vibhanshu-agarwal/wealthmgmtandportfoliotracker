package com.wealth.market;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "com.wealth.market", importOptions = ImportOption.DoNotIncludeTests.class)
class HexagonalArchitectureTest {

    private static final String ROOT = "com.wealth.market.";

    @ArchTest
    static final ArchRule domainIsPlainJava = classes().that().resideInAPackage(ROOT + "domain..")
            .should().onlyDependOnClassesThat().resideInAnyPackage(
                    "java..", "com.wealth.catalog..", "com.wealth.market.events..", ROOT + "domain..");

    @ArchTest
    static final ArchRule applicationUsesOnlyPorts = classes().that().resideInAPackage(ROOT + "application..")
            .should().onlyDependOnClassesThat().resideInAnyPackage(
                    "java..", "com.wealth.catalog..", "com.wealth.market.events..", ROOT + "domain..", ROOT + "application..",
                    "org.slf4j..", "io.micrometer..", "org.springframework.stereotype..",
                    "org.springframework.transaction..", "org.springframework.cache.annotation..",
                    "org.springframework.beans.factory.annotation..",
                    "org.springframework.boot.context.properties..");

    /** The one exception is a manually started, one-off repair that works on MongoDB directly (ADR-006). */
    @ArchTest
    static final ArchRule inboundAdaptersCallInPorts = noClasses().that().resideInAPackage(ROOT + "adapter.in..")
            .and().doNotHaveFullyQualifiedName(ROOT + "adapter.in.job.MarketDataRepairJobRunner")
            .should().dependOnClassesThat().resideInAnyPackage(
                    ROOT + "adapter.out..", ROOT + "application.port.out..", ROOT + "application.service..");

    @ArchTest
    static final ArchRule outboundAdaptersImplementOutPorts = noClasses().that().resideInAPackage(ROOT + "adapter.out..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    ROOT + "adapter.in..", ROOT + "application.service..");
}
