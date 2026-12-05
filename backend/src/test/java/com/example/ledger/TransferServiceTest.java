package com.example.ledger;

import com.example.ledger.domain.Account;
import com.example.ledger.domain.EntryType;
import com.example.ledger.domain.LedgerEntry;
import com.example.ledger.repository.AccountRepository;
import com.example.ledger.repository.LedgerEntryRepository;
import com.example.ledger.repository.TransferRepository;
import com.example.ledger.service.ApiException;
import com.example.ledger.service.TransferResult;
import com.example.ledger.service.TransferService;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.example.ledger.TestAccounts.balanceOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs against the real (in-memory H2) database so that transactions, row locks and constraints
 * behave exactly as in production. Each test creates its own accounts.
 */
@SpringBootTest
class TransferServiceTest {

    @Autowired
    TransferService transferService;
    @Autowired
    AccountRepository accounts;
    @Autowired
    TransferRepository transfers;
    @Autowired
    LedgerEntryRepository ledger;

    private static BigDecimal money(String value) {
        return new BigDecimal(value);
    }

    // ------------------------------------------------------------------ rejection cases

    @Nested
    class Rejections {

        @ParameterizedTest(name = "amount {0} is rejected")
        @ValueSource(strings = {"0", "0.00", "-0.01", "-100"})
        void rejectsNonPositiveAmount(String amount) {
            Account a = TestAccounts.create(accounts, "100.00");
            Account b = TestAccounts.create(accounts, "100.00");

            assertRejected(() -> transferService.transfer(a.getId(), b.getId(), money(amount), null),
                    "AMOUNT_NOT_POSITIVE");
            assertUntouched(a, "100.00");
            assertUntouched(b, "100.00");
        }

        @Test
        void rejectsMissingAmount() {
            Account a = TestAccounts.create(accounts, "100.00");
            Account b = TestAccounts.create(accounts, "100.00");

            assertRejected(() -> transferService.transfer(a.getId(), b.getId(), null, null), "AMOUNT_NOT_POSITIVE");
        }

        @Test
        void rejectsMoreThanTwoDecimals() {
            Account a = TestAccounts.create(accounts, "100.00");
            Account b = TestAccounts.create(accounts, "100.00");

            assertRejected(() -> transferService.transfer(a.getId(), b.getId(), money("1.005"), null),
                    "AMOUNT_TOO_PRECISE");
            assertUntouched(a, "100.00");
        }

        @Test
        void rejectsSameSourceAndDestination() {
            Account a = TestAccounts.create(accounts, "100.00");

            assertRejected(() -> transferService.transfer(a.getId(), a.getId(), money("10.00"), null),
                    "SAME_ACCOUNT");
            assertUntouched(a, "100.00");
        }

        @Test
        void rejectsInsufficientFunds() {
            Account a = TestAccounts.create(accounts, "100.00");
            Account b = TestAccounts.create(accounts, "5.00");

            assertRejected(() -> transferService.transfer(a.getId(), b.getId(), money("100.01"), null),
                    "INSUFFICIENT_FUNDS");
            assertUntouched(a, "100.00");
            assertUntouched(b, "5.00");
        }

        @Test
        void rejectsTransferFromEmptyAccount() {
            Account empty = TestAccounts.create(accounts, "0.00");
            Account b = TestAccounts.create(accounts, "5.00");

            assertRejected(() -> transferService.transfer(empty.getId(), b.getId(), money("0.01"), null),
                    "INSUFFICIENT_FUNDS");
        }

        @Test
        void rejectsUnknownAccounts() {
            Account a = TestAccounts.create(accounts, "100.00");

            assertRejected(() -> transferService.transfer(a.getId(), 999_999L, money("1.00"), null),
                    "ACCOUNT_NOT_FOUND");
            assertRejected(() -> transferService.transfer(999_999L, a.getId(), money("1.00"), null),
                    "ACCOUNT_NOT_FOUND");
            assertUntouched(a, "100.00");
        }

        @Test
        void rejectsCurrencyMismatch() {
            Account egp = TestAccounts.create(accounts, "100.00", "EGP");
            Account usd = TestAccounts.create(accounts, "100.00", "USD");

            assertRejected(() -> transferService.transfer(egp.getId(), usd.getId(), money("1.00"), null),
                    "CURRENCY_MISMATCH");
            assertUntouched(egp, "100.00");
            assertUntouched(usd, "100.00");
        }

        private void assertRejected(Callable<?> call, String expectedCode) {
            assertThatThrownBy(call::call)
                    .isInstanceOf(ApiException.class)
                    .extracting(e -> ((ApiException) e).getCode())
                    .isEqualTo(expectedCode);
        }

        /** Balance unchanged and no ledger rows written: a rejected transfer leaves no trace. */
        private void assertUntouched(Account account, String expectedBalance) {
            assertThat(balanceOf(accounts, account)).isEqualByComparingTo(expectedBalance);
            assertThat(ledger.countByAccountId(account.getId())).isZero();
        }
    }

    // ------------------------------------------------------------------ happy path

    @Test
    void successfulTransferMovesMoneyAndWritesBothLedgerEntries() {
        Account a = TestAccounts.create(accounts, "100.00");
        Account b = TestAccounts.create(accounts, "20.00");

        TransferResult result = transferService.transfer(a.getId(), b.getId(), money("30.25"), null);

        assertThat(result.replayed()).isFalse();
        assertThat(balanceOf(accounts, a)).isEqualByComparingTo("69.75");
        assertThat(balanceOf(accounts, b)).isEqualByComparingTo("50.25");

        List<LedgerEntry> entries = ledger.findByTransferId(result.transfer().getId());
        assertThat(entries).hasSize(2);
        LedgerEntry debit = entries.stream().filter(e -> e.getType() == EntryType.DEBIT).findFirst().orElseThrow();
        LedgerEntry credit = entries.stream().filter(e -> e.getType() == EntryType.CREDIT).findFirst().orElseThrow();
        assertThat(debit.getAccountId()).isEqualTo(a.getId());
        assertThat(debit.getBalanceAfter()).isEqualByComparingTo("69.75");
        assertThat(credit.getAccountId()).isEqualTo(b.getId());
        assertThat(credit.getBalanceAfter()).isEqualByComparingTo("50.25");
        assertThat(debit.getAmount()).isEqualByComparingTo(credit.getAmount());
    }

    @Test
    void canTransferTheEntireBalance() {
        Account a = TestAccounts.create(accounts, "42.00");
        Account b = TestAccounts.create(accounts, "0.00");

        transferService.transfer(a.getId(), b.getId(), money("42.00"), null);

        assertThat(balanceOf(accounts, a)).isEqualByComparingTo("0.00");
        assertThat(balanceOf(accounts, b)).isEqualByComparingTo("42.00");
    }

    // ------------------------------------------------------------------ balance conservation

    /**
     * Fires many random transfers (a lot of which are rejected) between a closed group of
     * accounts and checks that money is never created or destroyed, no balance goes negative,
     * and every account's ledger explains its balance exactly.
     */
    @Test
    void balancesAreConservedAcrossManyRandomTransfers() {
        List<Account> group = List.of(
                TestAccounts.create(accounts, "1000.00"),
                TestAccounts.create(accounts, "250.50"),
                TestAccounts.create(accounts, "0.00"),
                TestAccounts.create(accounts, "75.25"));
        BigDecimal totalBefore = total(group);
        List<BigDecimal> openingBalances = group.stream().map(Account::getBalance).toList();

        Random random = new Random(42); // fixed seed: reproducible
        int succeeded = 0;
        int rejected = 0;
        for (int i = 0; i < 300; i++) {
            Account from = group.get(random.nextInt(group.size()));
            Account to = group.get(random.nextInt(group.size()));
            BigDecimal amount = BigDecimal.valueOf(random.nextInt(60_000) - 5_000, 2); // -50.00 .. 549.99
            try {
                transferService.transfer(from.getId(), to.getId(), amount, null);
                succeeded++;
            } catch (ApiException expected) {
                rejected++;
            }
        }

        assertThat(succeeded).as("some transfers should succeed").isPositive();
        assertThat(rejected).as("some transfers should be rejected").isPositive();
        assertThat(total(group)).isEqualByComparingTo(totalBefore);
        for (int i = 0; i < group.size(); i++) {
            Account account = group.get(i);
            BigDecimal balance = balanceOf(accounts, account);
            assertThat(balance.signum()).as("balance never negative").isGreaterThanOrEqualTo(0);
            assertThat(openingBalances.get(i).add(netLedgerMovement(account))).isEqualByComparingTo(balance);
        }
    }

    // ------------------------------------------------------------------ concurrency

    @Test
    void concurrentTransfersFromTheSameAccountNeverOverspend() throws Exception {
        Account source = TestAccounts.create(accounts, "1000.00");
        Account target = TestAccounts.create(accounts, "0.00");

        // 20 parallel requests of 100.00 against a 1000.00 balance: exactly 10 may succeed.
        List<Boolean> outcomes = runConcurrently(20, () -> {
            try {
                transferService.transfer(source.getId(), target.getId(), money("100.00"), null);
                return true;
            } catch (ApiException e) {
                assertThat(e.getCode()).isEqualTo("INSUFFICIENT_FUNDS");
                return false;
            }
        });

        assertThat(outcomes.stream().filter(ok -> ok).count()).isEqualTo(10);
        assertThat(balanceOf(accounts, source)).isEqualByComparingTo("0.00");
        assertThat(balanceOf(accounts, target)).isEqualByComparingTo("1000.00");
    }

    @Test
    void opposingConcurrentTransfersDoNotDeadlockAndConserveMoney() throws Exception {
        Account a = TestAccounts.create(accounts, "500.00");
        Account b = TestAccounts.create(accounts, "500.00");

        List<Boolean> outcomes = runConcurrently(40, new Callable<>() {
            private final java.util.concurrent.atomic.AtomicInteger n = new java.util.concurrent.atomic.AtomicInteger();

            @Override
            public Boolean call() {
                boolean forward = n.getAndIncrement() % 2 == 0;
                Account from = forward ? a : b;
                Account to = forward ? b : a;
                transferService.transfer(from.getId(), to.getId(), money("10.00"), null);
                return true;
            }
        });

        assertThat(outcomes).hasSize(40).allMatch(ok -> ok);
        assertThat(balanceOf(accounts, a).add(balanceOf(accounts, b))).isEqualByComparingTo("1000.00");
        assertThat(balanceOf(accounts, a)).isEqualByComparingTo("500.00");
    }

    // ------------------------------------------------------------------ idempotency

    @Test
    void retryWithSameIdempotencyKeyDoesNotMoveMoneyTwice() {
        Account a = TestAccounts.create(accounts, "100.00");
        Account b = TestAccounts.create(accounts, "0.00");
        String key = "key-" + a.getId();

        TransferResult first = transferService.transfer(a.getId(), b.getId(), money("40.00"), key);
        TransferResult retry = transferService.transfer(a.getId(), b.getId(), money("40"), key);

        assertThat(first.replayed()).isFalse();
        assertThat(retry.replayed()).isTrue();
        assertThat(retry.transfer().getId()).isEqualTo(first.transfer().getId());
        assertThat(balanceOf(accounts, a)).isEqualByComparingTo("60.00");
        assertThat(balanceOf(accounts, b)).isEqualByComparingTo("40.00");
        assertThat(ledger.countByAccountId(a.getId())).isEqualTo(1);
    }

    @Test
    void reusingIdempotencyKeyForADifferentTransferIsRejected() {
        Account a = TestAccounts.create(accounts, "100.00");
        Account b = TestAccounts.create(accounts, "0.00");
        String key = "key-" + a.getId();

        transferService.transfer(a.getId(), b.getId(), money("40.00"), key);

        assertThatThrownBy(() -> transferService.transfer(a.getId(), b.getId(), money("41.00"), key))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getCode())
                .isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(balanceOf(accounts, a)).isEqualByComparingTo("60.00");
    }

    @Test
    void concurrentRetriesWithSameKeyMoveMoneyOnce() throws Exception {
        Account a = TestAccounts.create(accounts, "100.00");
        Account b = TestAccounts.create(accounts, "0.00");
        String key = "key-" + a.getId();

        List<Boolean> replayed = runConcurrently(10,
                () -> transferService.transfer(a.getId(), b.getId(), money("25.00"), key).replayed());

        assertThat(replayed.stream().filter(r -> !r).count()).as("exactly one original").isEqualTo(1);
        assertThat(balanceOf(accounts, a)).isEqualByComparingTo("75.00");
        assertThat(balanceOf(accounts, b)).isEqualByComparingTo("25.00");
        assertThat(transfers.findByIdempotencyKey(key)).isPresent();
    }

    // ------------------------------------------------------------------ helpers

    private BigDecimal total(List<Account> group) {
        return group.stream().map(acc -> balanceOf(accounts, acc)).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal netLedgerMovement(Account account) {
        return ledger.findAll().stream()
                .filter(e -> e.getAccountId().equals(account.getId()))
                .map(e -> e.getType() == EntryType.CREDIT ? e.getAmount() : e.getAmount().negate())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Starts all tasks at the same instant to maximise contention. */
    private static <T> List<T> runConcurrently(int count, Callable<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) {
                results.add(f.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
