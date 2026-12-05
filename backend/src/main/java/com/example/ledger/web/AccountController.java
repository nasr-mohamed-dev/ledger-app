package com.example.ledger.web;

import com.example.ledger.domain.EntryType;
import com.example.ledger.service.AccountQueryService;
import com.example.ledger.service.AccountService;
import com.example.ledger.web.Dtos.AccountResponse;
import com.example.ledger.web.Dtos.CreateAccountRequest;
import com.example.ledger.web.Dtos.PageResponse;
import com.example.ledger.web.Dtos.TransactionResponse;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/accounts")
public class AccountController {

    private final AccountQueryService queries;
    private final AccountService accountService;

    public AccountController(AccountQueryService queries, AccountService accountService) {
        this.queries = queries;
        this.accountService = accountService;
    }

    /** Extra feature: open a new account. 201 Created with a Location header. */
    @PostMapping
    public ResponseEntity<AccountResponse> create(@Valid @RequestBody CreateAccountRequest request) {
        AccountResponse body = AccountResponse.from(
                accountService.openAccount(request.ownerName(), request.openingBalance()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .location(URI.create("/accounts/" + body.id()))
                .body(body);
    }

    @GetMapping
    public List<AccountResponse> list() {
        return queries.listAccounts().stream().map(AccountResponse::from).toList();
    }

    @GetMapping("/{id}")
    public AccountResponse get(@PathVariable Long id) {
        return AccountResponse.from(queries.getAccount(id));
    }

    /**
     * GET /accounts/{id}/transactions?page=0&size=20&from=2026-11-01&to=2026-11-30&type=DEBIT
     */
    @GetMapping("/{id}/transactions")
    public PageResponse<TransactionResponse> transactions(
            @PathVariable Long id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) EntryType type,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return PageResponse.from(queries.transactions(id, from, to, type, page, size), TransactionResponse::from);
    }
}
