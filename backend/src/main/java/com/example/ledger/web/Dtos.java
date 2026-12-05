package com.example.ledger.web;

import com.example.ledger.domain.Account;
import com.example.ledger.domain.EntryType;
import com.example.ledger.domain.LedgerEntry;
import com.example.ledger.domain.Transfer;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Page;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.function.Function;

/** Request and response bodies. Entities are never exposed directly. */
public final class Dtos {

    private Dtos() {
    }

    public record AccountResponse(Long id, String accountNumber, String ownerName, String currency,
                                  BigDecimal balance) {
        public static AccountResponse from(Account a) {
            return new AccountResponse(a.getId(), a.getAccountNumber(), a.getOwnerName(), a.getCurrency(),
                    a.getBalance());
        }
    }

    public record CreateAccountRequest(
            @NotBlank(message = "ownerName is required")
            @Size(max = 120, message = "ownerName can be at most 120 characters")
            String ownerName,
            @NotNull(message = "openingBalance is required")
            @PositiveOrZero(message = "openingBalance cannot be negative")
            @Digits(integer = 17, fraction = 2, message = "openingBalance can have at most 2 decimal places")
            BigDecimal openingBalance) {
    }

    public record TransferRequest(
            @NotNull(message = "sourceAccountId is required") Long sourceAccountId,
            @NotNull(message = "destinationAccountId is required") Long destinationAccountId,
            @NotNull(message = "amount is required")
            @Positive(message = "amount must be greater than zero")
            @Digits(integer = 17, fraction = 2, message = "amount can have at most 2 decimal places")
            BigDecimal amount) {
    }

    public record TransferResponse(String id, Long sourceAccountId, Long destinationAccountId, BigDecimal amount,
                                   Instant createdAt) {
        public static TransferResponse from(Transfer t) {
            return new TransferResponse(t.getId(), t.getSourceAccountId(), t.getDestinationAccountId(),
                    t.getAmount(), t.getCreatedAt());
        }
    }

    public record TransactionResponse(Long id, String transferId, EntryType type, BigDecimal amount,
                                      BigDecimal balanceAfter, Long counterpartyAccountId, String description,
                                      Instant createdAt) {
        public static TransactionResponse from(LedgerEntry e) {
            return new TransactionResponse(e.getId(), e.getTransferId(), e.getType(), e.getAmount(),
                    e.getBalanceAfter(), e.getCounterpartyAccountId(), e.getDescription(), e.getCreatedAt());
        }
    }

    /** Stable pagination envelope (Spring's Page JSON shape is not a stable contract). */
    public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {
        public static <E, T> PageResponse<T> from(Page<E> page, Function<E, T> mapper) {
            return new PageResponse<>(page.getContent().stream().map(mapper).toList(), page.getNumber(),
                    page.getSize(), page.getTotalElements(), page.getTotalPages());
        }
    }
}
