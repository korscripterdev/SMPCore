package team.korscripterdev.smpcore.feature.economy;

import org.bukkit.plugin.ServicePriority;
import org.junit.jupiter.api.Test;
import team.korscripterdev.smpcore.api.economy.Currency;
import team.korscripterdev.smpcore.integration.IntegrationPolicy;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VaultAmountsTest {

    private static final Currency COINS = new Currency("coins", "$", 2, 0, 1_000_000);
    private static final Currency GEMS = new Currency("gems", "", 0, 0, 1_000);

    @Test
    void exactAmountsConvertWithoutDrift() {
        assertEquals(10, VaultAmounts.deposit(0.1, COINS));
        assertEquals(10, VaultAmounts.withdraw(0.1, COINS));
        assertEquals(123_45, VaultAmounts.deposit(123.45, COINS));
        assertEquals(123_45, VaultAmounts.withdraw(123.45, COINS));
        assertEquals(0.1, VaultAmounts.toMajor(10, COINS));
        assertEquals(5.0, VaultAmounts.toMajor(5, GEMS));
    }

    @Test
    void roundingNeverCreatesMoney() {
        // a deposit finer than the currency is paid out rounded down, a withdrawal is charged rounded up
        assertEquals(1, VaultAmounts.deposit(0.019, COINS));
        assertEquals(2, VaultAmounts.withdraw(0.011, COINS));
        assertEquals(1, VaultAmounts.deposit(1.9, GEMS));
        assertEquals(2, VaultAmounts.withdraw(1.1, GEMS));
        assertEquals(0, VaultAmounts.deposit(0.004, COINS));
        assertEquals(1, VaultAmounts.withdraw(0.004, COINS));
    }

    @Test
    void unusableAmountsAreRefused() {
        assertEquals(-1, VaultAmounts.deposit(-1, COINS));
        assertEquals(-1, VaultAmounts.withdraw(Double.NaN, COINS));
        assertEquals(-1, VaultAmounts.withdraw(Double.POSITIVE_INFINITY, COINS));
        assertEquals(-1, VaultAmounts.deposit(1e30, COINS));
    }

    @Test
    void displayRoundsToTheNearestUnit() {
        assertEquals(1, VaultAmounts.nearest(0.005, COINS));
        assertEquals(0, VaultAmounts.nearest(0.004, COINS));
        assertEquals(0, VaultAmounts.nearest(Double.NaN, COINS));
        assertEquals(Long.MAX_VALUE, VaultAmounts.nearest(1e30, COINS));
    }

    @Test
    void policiesMapToServicePriorities() {
        assertEquals(Optional.of(ServicePriority.Highest), IntegrationPolicy.INTERNAL.providerPriority());
        assertEquals(Optional.of(ServicePriority.High), IntegrationPolicy.PREFER_INTERNAL.providerPriority());
        assertEquals(Optional.of(ServicePriority.Low), IntegrationPolicy.AUTO.providerPriority());
        assertEquals(Optional.of(ServicePriority.Lowest), IntegrationPolicy.PREFER_EXTERNAL.providerPriority());
        assertTrue(IntegrationPolicy.EXTERNAL.providerPriority().isEmpty());
        assertTrue(IntegrationPolicy.DISABLED.providerPriority().isEmpty());
    }

    @Test
    void policiesParseFromConfigText() {
        assertEquals(Optional.of(IntegrationPolicy.PREFER_INTERNAL), IntegrationPolicy.parse(" prefer-internal "));
        assertEquals(Optional.of(IntegrationPolicy.AUTO), IntegrationPolicy.parse("auto"));
        assertTrue(IntegrationPolicy.parse("sometimes").isEmpty());
        assertTrue(IntegrationPolicy.parse(null).isEmpty());
    }
}
