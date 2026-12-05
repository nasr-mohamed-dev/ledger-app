package com.example.ledger.service;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * Entry point for moving money. Delegates the atomic work to {@link TransferProcessor} and
 * handles one edge case: two requests with the same brand-new Idempotency-Key arriving at the
 * same moment. Both pass the "seen this key?" check, but the unique index on the key lets only
 * one insert succeed; the loser's transaction rolls back (so no money moves) and here we return
 * the winner's transfer instead of an error.
 */
@Service
public class TransferService {

    private final TransferProcessor processor;

    public TransferService(TransferProcessor processor) {
        this.processor = processor;
    }

    public TransferResult transfer(Long sourceId, Long destinationId, BigDecimal amount, String idempotencyKey) {
        try {
            return processor.execute(sourceId, destinationId, amount, idempotencyKey);
        } catch (DataIntegrityViolationException e) {
            if (idempotencyKey == null) {
                throw e;
            }
            BigDecimal normalised = TransferProcessor.validate(sourceId, destinationId, amount);
            return processor.findReplay(idempotencyKey, sourceId, destinationId, normalised).orElseThrow(() -> e);
        }
    }
}
