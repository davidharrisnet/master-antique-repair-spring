package net.davidharris.repair;

import org.springframework.boot.SpringApplication;

/**
 * Runs the app with the test classpath (Spring Boot's "test-run"), so test-only code such as the
 * regression seed (seed.RegressionSeed, "seed" profile) is available without being in the production jar:
 *   mvn spring-boot:test-run -Dspring-boot.run.profiles=test-identity,seed
 */
public class TestRepairApiApplication {
    public static void main(String[] args) {
        SpringApplication.from(RepairApiApplication::main).run(args);
    }
}
