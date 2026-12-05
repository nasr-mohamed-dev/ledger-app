package com.example.ledger.service;

import com.example.ledger.domain.Account;
import com.example.ledger.domain.EntryType;
import com.example.ledger.domain.LedgerEntry;
import com.example.ledger.repository.AccountRepository;
import com.example.ledger.repository.LedgerEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.ThreadLocalRandom;

/** Write side for accounts: opening a new account. */
@Service
public class AccountService {

    static final String CURRENCY = "EGP";

    private final AccountRepository accounts;
    private final LedgerEntryRepository ledger;
    private final Clock clock;

    public AccountService(AccountRepository accounts, LedgerEntryRepository ledger, Clock clock) {
        this.accounts = accounts;
        this.ledger = ledger;
        this.clock = clock;
    }

    /**
     * Creates the account and, if the opening balance is above zero, an "Opening balance" CREDIT
     * entry, so the new balance is explained by its ledger exactly like the seeded accounts.
     */
    @Transactional
    public Account openAccount(String ownerName, BigDecimal openingBalance) {
        String name = ownerName == null ? "" : ownerName.trim();
        if (name.isEmpty()) {
            throw ApiException.badRequest("OWNER_NAME_REQUIRED", "Owner name is required.");
        }
        if (openingBalance == null || openingBalance.signum() < 0) {
            throw ApiException.badRequest("OPENING_BALANCE_NEGATIVE", "Opening balance cannot be negative.");
        }
        if (openingBalance.stripTrailingZeros().scale() > 2) {
            throw ApiException.badRequest("AMOUNT_TOO_PRECISE", "Amount can have at most 2 decimal places.");
        }
        BigDecimal balance = openingBalance.setScale(2, RoundingMode.UNNECESSARY);

        Account account = accounts.saveAndFlush(new Account(newAccountNumber(), name, CURRENCY, balance));

        if (balance.signum() > 0) {
            ledger.save(new LedgerEntry(account.getId(), null, null, EntryType.CREDIT, balance, balance,
                    "Opening balance", Instant.now(clock)));
        }
        return account;
    }

    /** EG-XXXX-XXXX; the UNIQUE column in the database is the final guard against duplicates. */
    private String newAccountNumber() {
        String number;
        do {
            int n = ThreadLocalRandom.current().nextInt(100_000_000);
            String digits = String.format("%08d", n);
            number = "EG-" + digits.substring(0, 4) + "-" + digits.substring(4);
        } while (accounts.existsByAccountNumber(number));
        return number;
    }
}
