package com.wealth.market;

import org.testcontainers.mongodb.MongoDBContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Shared Testcontainers image catalog for market-data-service tests.
 *
 * <p>All image versions are pinned to follow the Azure production baseline:
 * <ul>
 *   <li>MongoDB – 8.0.40 (production: MongoDB Atlas 8.0.26)</li>
 *   <li>Kafka – Confluent Platform 8.2.0 (production: Aiven Kafka; exact engine version pending)</li>
 * </ul>
 *
 * <p>Update this file when production managed-service versions change.
 */
public final class TestContainerImages {

    /**
     * Same 8.0 line as Atlas, on a later patch: images before 8.0.37 refuse to start on the
     * Linux 7.0 kernel of GitHub's Ubuntu runners (SERVER-125742, SERVER-131779).
     */
    public static final DockerImageName MONGO = DockerImageName.parse("mongo:8.0.40");

    /**
     * Confluent Platform Kafka image used for local/test parity with Aiven Kafka.
     * Exact Aiven broker engine version is not exposed by standard metadata;
     * CP 8.2.0 is retained as the local parity target pending Aiven confirmation.
     */
    public static final DockerImageName KAFKA = DockerImageName.parse("confluentinc/cp-kafka:8.2.0");

    /** A replica set of one node, because MongoDB has transactions only on a replica set. */
    public static MongoDBContainer mongo() {
        return new MongoDBContainer(MONGO).withReplicaSet();
    }

    private TestContainerImages() {}
}
