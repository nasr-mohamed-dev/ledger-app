package com.example.ledger.repository;

import com.example.ledger.domain.EntryType;
import com.example.ledger.domain.LedgerEntry;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.Instant;
import java.util.List;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long>, JpaSpecificationExecutor<LedgerEntry> {

    List<LedgerEntry> findByTransferId(String transferId);

    long countByAccountId(Long accountId);

    /** Composable filters for the transaction-history query. A null argument means "no filter". */
    final class Specs {

        private Specs() {
        }

        public static Specification<LedgerEntry> forAccount(Long accountId) {
            return (root, query, cb) -> cb.equal(root.get("accountId"), accountId);
        }

        public static Specification<LedgerEntry> ofType(EntryType type) {
            return type == null ? null : (root, query, cb) -> cb.equal(root.get("type"), type);
        }

        /** Inclusive lower bound. */
        public static Specification<LedgerEntry> createdFrom(Instant from) {
            return from == null ? null
                    : (root, query, cb) -> cb.greaterThanOrEqualTo(root.<Instant>get("createdAt"), from);
        }

        /** Exclusive upper bound. */
        public static Specification<LedgerEntry> createdBefore(Instant before) {
            return before == null ? null
                    : (root, query, cb) -> cb.lessThan(root.<Instant>get("createdAt"), before);
        }
    }
}
