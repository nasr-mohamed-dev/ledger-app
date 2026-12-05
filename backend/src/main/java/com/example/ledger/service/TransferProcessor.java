package com.example.ledger.service;

import com.example.ledger.domain.Account;
import com.example.ledger.domain.EntryType;
import com.example.ledger.domain.LedgerEntry;
import com.example.ledger.domain.Transfer;
import com.example.ledger.repository.AccountRepository;
import com.example.ledger.repository.LedgerEntryRepository;
import com.example.ledger.repository.TransferRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The transactional core of a transfer. Use {@link TransferService} from outside; it adds the
 * retry handling for idempotency-key races.
 *
 * <p>Atomicity: everything happens in one database transaction. The debit, the credit, the
 * transfer row and both ledger rows either all commit or all roll back.
 *
 * <p>Concurrency: both account rows are locked with SELECT ... FOR UPDATE, always in ascending id
 * order, before the balance is read. A second transfer touching the same account waits for the
 * first to finish and then sees the updated balance, so two transfers can never spend the same
 * money. The fixed lock order prevents deadlocks between A→B and B→A.
 */
@Service
public class TransferProcessor {

    /** Largest amount accepted: fits DECIMAL(19,2). */
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("99999999999999999.99");

    private final AccountRepository accounts;
    private final TransferRepository transfers;
    private final LedgerEntryRepository ledger;
    private final Clock clock;

    public TransferProcessor(AccountRepository accounts, TransferRepository transfers,
                           LedgerEntryRepository ledger, Clock clock) {
        this.accounts = accounts;
        this.transfers = transfers;
        this.ledger = ledger;
        this.clock = clock;
    }

    @Transactional
    public TransferResult execute(Long sourceId, Long destinationId, BigDecimal rawAmount, String idempotencyKey) {
        BigDecimal amount = validate(sourceId, destinationId, rawAmount);

        // Lock both rows in a fixed order (lowest id first) to avoid deadlocks.
        Long firstId = Math.min(sourceId, destinationId);
        Long secondId = Math.max(sourceId, destinationId);
        Account first = accounts.findByIdForUpdate(firstId).orElseThrow(() -> ApiException.accountNotFound(firstId));
        Account second = accounts.findByIdForUpdate(secondId).orElseThrow(() -> ApiException.accountNotFound(secondId));
        Account source = first.getId().equals(sourceId) ? first : second;
        Account destination = source == first ? second : first;

        // Checked after taking the locks so a concurrent retry with the same key sees the committed original.
        if (idempotencyKey != null) {
            Optional<TransferResult> replay = findReplay(idempotencyKey, sourceId, destinationId, amount);
            if (replay.isPresent()) {
                return replay.get();
            }
        }

        if (!source.getCurrency().equals(destination.getCurrency())) {
            throw ApiException.unprocessable("CURRENCY_MISMATCH",
                    "Both accounts must use the same currency (" + source.getCurrency()
                            + " vs " + destination.getCurrency() + ").");
        }
        if (!source.hasFundsFor(amount)) {
            throw ApiException.unprocessable("INSUFFICIENT_FUNDS",
                    "Insufficient funds: account " + source.getAccountNumber() + " has "
                            + source.getBalance().toPlainString() + " " + source.getCurrency()
                            + " but the transfer needs " + amount.toPlainString() + ".");
        }

        Instant now = Instant.now(clock);
        source.debit(amount);
        destination.credit(amount);

        Transfer transfer = new Transfer(UUID.randomUUID().toString(), sourceId, destinationId, amount,
                idempotencyKey, now);
        // Flush now so a duplicate idempotency key fails inside this method, not at commit time.
        transfers.saveAndFlush(transfer);

        ledger.saveAll(List.of(
                new LedgerEntry(sourceId, transfer.getId(), destinationId, EntryType.DEBIT, amount,
                        source.getBalance(), "Transfer to " + destination.getAccountNumber(), now),
                new LedgerEntry(destinationId, transfer.getId(), sourceId, EntryType.CREDIT, amount,
                        destination.getBalance(), "Transfer from " + source.getAccountNumber(), now)));

        return new TransferResult(transfer, false);
    }

    /** Looks up an earlier transfer with this key; a different payload is a conflict. */
    @Transactional(readOnly = true)
    public Optional<TransferResult> findReplay(String idempotencyKey, Long sourceId, Long destinationId,
                                               BigDecimal amount) {
        return transfers.findByIdempotencyKey(idempotencyKey).map(existing -> {
            if (!existing.sameRequestAs(sourceId, destinationId, amount)) {
                throw ApiException.conflict("IDEMPOTENCY_KEY_REUSED",
                        "This Idempotency-Key was already used for a different transfer.");
            }
            return new TransferResult(existing, true);
        });
    }

    static BigDecimal validate(Long sourceId, Long destinationId, BigDecimal amount) {
        if (sourceId == null || destinationId == null) {
            throw ApiException.badRequest("ACCOUNT_REQUIRED", "Source and destination accounts are required.");
        }
        if (amount == null || amount.signum() <= 0) {
            throw ApiException.badRequest("AMOUNT_NOT_POSITIVE", "Amount must be greater than zero.");
        }
        if (amount.stripTrailingZeros().scale() > 2) {
            throw ApiException.badRequest("AMOUNT_TOO_PRECISE", "Amount can have at most 2 decimal places.");
        }
        if (amount.compareTo(MAX_AMOUNT) > 0) {
            throw ApiException.badRequest("AMOUNT_TOO_LARGE", "Amount is too large.");
        }
        if (sourceId.equals(destinationId)) {
            throw ApiException.badRequest("SAME_ACCOUNT", "Source and destination accounts must be different.");
        }
        // Exact: scale is at most 2 here, so no rounding actually happens.
        return amount.setScale(2, RoundingMode.UNNECESSARY);
    }
}
