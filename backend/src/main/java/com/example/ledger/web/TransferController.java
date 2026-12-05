package com.example.ledger.web;

import com.example.ledger.service.ApiException;
import com.example.ledger.service.TransferService;
import com.example.ledger.service.TransferResult;
import com.example.ledger.web.Dtos.TransferRequest;
import com.example.ledger.web.Dtos.TransferResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/transfers")
public class TransferController {

    static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    static final String REPLAYED_HEADER = "Idempotent-Replayed";

    private final TransferService transfers;

    public TransferController(TransferService transfers) {
        this.transfers = transfers;
    }

    /**
     * 201 Created for a new transfer. If the same Idempotency-Key is sent again with the same
     * body, the original transfer is returned with 200 OK and "Idempotent-Replayed: true"; no
     * money moves a second time.
     */
    @PostMapping
    public ResponseEntity<TransferResponse> create(
            @Valid @RequestBody TransferRequest request,
            @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String idempotencyKey) {

        String key = normaliseKey(idempotencyKey);
        TransferResult result = transfers.transfer(request.sourceAccountId(), request.destinationAccountId(),
                request.amount(), key);

        TransferResponse body = TransferResponse.from(result.transfer());
        if (result.replayed()) {
            return ResponseEntity.ok().header(REPLAYED_HEADER, "true").body(body);
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .location(URI.create("/transfers/" + body.id()))
                .body(body);
    }

    private static String normaliseKey(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String key = raw.trim();
        if (key.length() > 100) {
            throw ApiException.badRequest("INVALID_IDEMPOTENCY_KEY", "Idempotency-Key must be at most 100 characters.");
        }
        return key;
    }
}
