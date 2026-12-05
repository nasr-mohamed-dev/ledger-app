package com.example.ledger.service;

import com.example.ledger.domain.Transfer;

/**
 * @param transfer the transfer that moved the money
 * @param replayed true if this is the stored result of an earlier request with the same Idempotency-Key
 */
public record TransferResult(Transfer transfer, boolean replayed) {
}
