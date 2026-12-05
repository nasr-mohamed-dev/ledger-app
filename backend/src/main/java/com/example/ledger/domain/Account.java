package com.example.ledger.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "accounts")
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_number", nullable = false, unique = true)
    private String accountNumber;

    @Column(name = "owner_name", nullable = false)
    private String ownerName;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;

    protected Account() {
        // for JPA
    }

    public Account(String accountNumber, String ownerName, String currency, BigDecimal balance) {
        this.accountNumber = accountNumber;
        this.ownerName = ownerName;
        this.currency = currency;
        this.balance = balance;
    }

    /** Caller must hold a write lock on this row and have checked funds. */
    public void debit(BigDecimal amount) {
        BigDecimal next = balance.subtract(amount);
        if (next.signum() < 0) {
            throw new IllegalStateException("Debit would make balance negative for account " + id);
        }
        balance = next;
    }

    /** Caller must hold a write lock on this row. */
    public void credit(BigDecimal amount) {
        balance = balance.add(amount);
    }

    public boolean hasFundsFor(BigDecimal amount) {
        return balance.compareTo(amount) >= 0;
    }

    public Long getId() {
        return id;
    }

    public String getAccountNumber() {
        return accountNumber;
    }

    public String getOwnerName() {
        return ownerName;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getBalance() {
        return balance;
    }
}
