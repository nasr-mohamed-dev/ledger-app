package com.example.ledger;

import com.example.ledger.domain.Account;
import com.example.ledger.repository.AccountRepository;

import java.math.BigDecimal;
import java.util.UUID;

/** Creates fresh, isolated accounts so tests never depend on (or disturb) the seed data. */
final class TestAccounts {

    private TestAccounts() {
    }

    static Account create(AccountRepository repo, String balance) {
        return create(repo, balance, "EGP");
    }

    static Account create(AccountRepository repo, String balance, String currency) {
        String number = "T-" + UUID.randomUUID().toString().substring(0, 18);
        return repo.save(new Account(number, "Test " + number, currency, new BigDecimal(balance)));
    }

    static BigDecimal balanceOf(AccountRepository repo, Account account) {
        return repo.findById(account.getId()).orElseThrow().getBalance();
    }
}
