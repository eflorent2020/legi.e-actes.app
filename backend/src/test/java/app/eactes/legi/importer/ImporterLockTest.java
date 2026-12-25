package app.eactes.legi.importer;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Une seule commande d'importeur à la fois (docs/JUDILIBRE-importer.md §4, règle 10) : la seconde attend, ou
 * abandonne après son délai ; pendant qu'elle attend, la première la voit (pour lui céder la place).
 */
@Testcontainers
class ImporterLockTest {

    @Container
    static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:19.0-alpine");

    static PGSimpleDataSource ds;

    @BeforeAll
    static void setUp() {
        ds = new PGSimpleDataSource();
        ds.setUrl(PG.getJdbcUrl());
        ds.setCurrentSchema(app.eactes.legi.Schemas.SEARCH_PATH);
        ds.setUser(PG.getUsername());
        ds.setPassword(PG.getPassword());
    }

    @Test
    void uneSeuleCommandeALaFoisEtLAttenteEstVisible() throws Exception {
        try (ImporterLock first = new ImporterLock(ds)) {
            assertThat(first.acquire(Duration.ofSeconds(1))).isTrue();
            assertThat(first.waiters()).isFalse();
            try (ImporterLock second = new ImporterLock(ds)) {
                assertThat(second.acquire(Duration.ofMillis(300))).as("délai écoulé : abandon").isFalse();
            }
            CompletableFuture<Boolean> waiting = CompletableFuture.supplyAsync(() -> {
                try (ImporterLock third = new ImporterLock(ds)) {
                    return third.acquire(Duration.ofSeconds(20));
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!first.waiters() && System.nanoTime() < deadline) {
                Thread.sleep(50);
            }
            assertThat(first.waiters()).as("une commande attend").isTrue();
            first.close();
            assertThat(waiting.get(15, TimeUnit.SECONDS)).as("le verrou libéré passe à celle qui attendait").isTrue();
        }
    }
}
