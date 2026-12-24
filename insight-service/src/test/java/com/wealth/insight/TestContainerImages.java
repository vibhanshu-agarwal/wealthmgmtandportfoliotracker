package com.wealth.insight;

import org.testcontainers.utility.DockerImageName;

/**
 * Shared Testcontainers image catalog for insight-service tests.
 *
 * <p>All image versions are pinned to match the Azure production baseline:
 * <ul>
 *   <li>Redis – Upstash Redis 8.2.0 (production: Upstash 1.17.11 / Redis 8.2.0)</li>
 *   <li>Kafka – Confluent Platform 8.2.0 (production: Aiven Kafka; exact engine version pending)</li>
 * </ul>
 *
 * <p>Update this file when production managed-service versions change.
 */
public final class TestContainerImages {

    /** Redis OSS image matching the Upstash Redis 8.2.0 production engine version. */
    public static final DockerImageName REDIS = DockerImageName.parse("redis:8.2.0-alpine");

    /** The Kafka image that market-data-service and portfolio-service also test with. */
    public static final DockerImageName KAFKA = DockerImageName.parse("confluentinc/cp-kafka:8.2.0");

    private TestContainerImages() {}
}
