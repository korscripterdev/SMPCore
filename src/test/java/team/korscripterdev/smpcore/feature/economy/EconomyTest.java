package team.korscripterdev.smpcore.feature.economy;

import team.korscripterdev.smpcore.integration.IntegrationPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import team.korscripterdev.smpcore.api.economy.Currency;
import team.korscripterdev.smpcore.api.economy.EconomyResult;
import team.korscripterdev.smpcore.audit.AuditLog;
import team.korscripterdev.smpcore.storage.Database;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EconomyTest {

    private static final Currency COINS = new Currency("coins", "$", 2, 10_000, 1_000_000);

    @TempDir
    Path dir;
    Database database;
    AuditLog audit;
    EconomyService economy;

    @BeforeEach
    void setUp() throws Exception {
        database = new Database(Logger.getLogger("test"));
        database.open(dir.resolve("eco.db"));
        database.migrate("economy", EconomyStore.MIGRATIONS);
        audit = new AuditLog(dir.resolve("logs"), Logger.getLogger("test"));
        economy = new EconomyService(database, audit, Map.of("coins", COINS), COINS);
    }

    @AfterEach
    void tearDown() {
        database.close();
        audit.close();
    }

    @Test
    void parsesAmountsExactly() {
        assertEquals(1250, COINS.parse("12.5"));
        assertEquals(150_000, COINS.parse("1.5k"));
        assertEquals(100_000, COINS.parse("1,000"));
        assertEquals(-1, COINS.parse("1.234"));
        assertEquals(-1, COINS.parse("-5"));
        assertEquals(-1, COINS.parse("0"));
        assertEquals(-1, COINS.parse("abc"));
        assertEquals("$1,234.50", COINS.format(123_450));
        assertEquals(-1, new Currency("gems", "", 0, 0, 10).parse("1.5"));
    }

    @Test
    void newAccountsStartWithStartingBalance() {
        assertEquals(10_000L, economy.balance(UUID.randomUUID(), COINS).join());
    }

    @Test
    void transferMovesMoneyAndChargesFee() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        EconomyResult result = economy.transfer(a, b, COINS, 4_000, 100, "test").join();
        assertEquals(EconomyResult.Status.SUCCESS, result.status());
        assertEquals(5_900L, economy.balance(a, COINS).join());
        assertEquals(14_000L, economy.balance(b, COINS).join());
    }

    @Test
    void refusesOverdraftAndMaximum() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        assertEquals(EconomyResult.Status.INSUFFICIENT_FUNDS, economy.transfer(a, b, COINS, 10_001, 0, "t").join().status());
        assertEquals(EconomyResult.Status.LIMIT_EXCEEDED, economy.deposit(b, COINS, 990_001, "t", "t").join().status());
        assertEquals(10_000L, economy.balance(a, COINS).join());
        assertEquals(EconomyResult.Status.INVALID_AMOUNT, economy.transfer(a, a, COINS, 1, 0, "t").join().status());
    }

    @Test
    void concurrentTransfersNeverCreateMoney() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        List<CompletableFuture<EconomyResult>> futures = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            futures.add(economy.transfer(a, b, COINS, 100, 0, "race"));
            futures.add(economy.transfer(b, a, COINS, 70, 0, "race"));
        }
        futures.forEach(CompletableFuture::join);
        long total = economy.balance(a, COINS).join() + economy.balance(b, COINS).join();
        assertEquals(20_000L, total);
        assertEquals(20_000L, economy.total(COINS).join());
    }

    @Test
    void feeRoundsUp() {
        EconomySettings settings = new EconomySettings(Map.of("coins", COINS), COINS, 1, 250, 0, 10, true, IntegrationPolicy.AUTO, COINS, "coin", "coins");
        assertEquals(25, settings.fee(1_000));
        assertEquals(1, settings.fee(1));
        assertEquals(0, new EconomySettings(Map.of(), COINS, 1, 0, 0, 10, true, IntegrationPolicy.AUTO, COINS, "coin", "coins").fee(1_000));
    }
}
