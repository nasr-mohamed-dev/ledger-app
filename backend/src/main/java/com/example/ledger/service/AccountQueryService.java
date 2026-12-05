package com.example.ledger.service;

import com.example.ledger.domain.Account;
import com.example.ledger.domain.EntryType;
import com.example.ledger.domain.LedgerEntry;
import com.example.ledger.repository.AccountRepository;
import com.example.ledger.repository.LedgerEntryRepository;
import com.example.ledger.repository.LedgerEntryRepository.Specs;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

/** Read side: account list and transaction history. */
@Service
@Transactional(readOnly = true)
public class AccountQueryService {

    public static final int MAX_PAGE_SIZE = 100;

    private final AccountRepository accounts;
    private final LedgerEntryRepository ledger;

    public AccountQueryService(AccountRepository accounts, LedgerEntryRepository ledger) {
        this.accounts = accounts;
        this.ledger = ledger;
    }

    public List<Account> listAccounts() {
        return accounts.findAll(Sort.by("id"));
    }

    public Account getAccount(Long id) {
        return accounts.findById(id).orElseThrow(() -> ApiException.accountNotFound(id));
    }

    /**
     * Newest first. {@code from} and {@code to} are calendar days in UTC and both are inclusive,
     * so from=2026-11-01&to=2026-11-30 returns all of November.
     */
    public Page<LedgerEntry> transactions(Long accountId, LocalDate from, LocalDate to, EntryType type,
                                          int page, int size) {
        if (page < 0) {
            throw ApiException.badRequest("INVALID_PAGE", "page must be 0 or greater.");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw ApiException.badRequest("INVALID_PAGE_SIZE", "size must be between 1 and " + MAX_PAGE_SIZE + ".");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw ApiException.badRequest("INVALID_DATE_RANGE", "'from' must be on or before 'to'.");
        }
        if (!accounts.existsById(accountId)) {
            throw ApiException.accountNotFound(accountId);
        }

        Instant fromInstant = from == null ? null : from.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant beforeInstant = to == null ? null : to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();

        Specification<LedgerEntry> spec = Specification.where(Specs.forAccount(accountId))
                .and(Specs.ofType(type))
                .and(Specs.createdFrom(fromInstant))
                .and(Specs.createdBefore(beforeInstant));

        Sort newestFirst = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
        return ledger.findAll(spec, PageRequest.of(page, size, newestFirst));
    }
}
