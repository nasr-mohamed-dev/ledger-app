package com.example.ledger;

import com.example.ledger.domain.Account;
import com.example.ledger.domain.EntryType;
import com.example.ledger.repository.AccountRepository;
import com.example.ledger.repository.LedgerEntryRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.util.List;

import static com.example.ledger.TestAccounts.balanceOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP-level tests: status codes, error bodies, pagination and filters. */
@SpringBootTest
@AutoConfigureMockMvc
class ApiIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    AccountRepository accounts;
    @Autowired
    LedgerEntryRepository ledger;

    // ------------------------------------------------------------------ seed data

    @Test
    void seedDataIsInternallyConsistent() {
        List<Account> seeded = accounts.findAllById(List.of(1L, 2L, 3L, 4L));
        assertThat(seeded).hasSize(4);
        BigDecimal total = seeded.stream().map(Account::getBalance).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(total).isEqualByComparingTo("17500.00");

        // Every seeded balance must be fully explained by its ledger.
        for (Account account : seeded) {
            BigDecimal net = ledger.findAll().stream()
                    .filter(e -> e.getAccountId().equals(account.getId()))
                    .map(e -> e.getType() == EntryType.CREDIT ? e.getAmount() : e.getAmount().negate())
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            assertThat(net).as("ledger of account %s", account.getId()).isEqualByComparingTo(account.getBalance());
        }
    }

    // ------------------------------------------------------------------ GET /accounts

    @Test
    void listsAccountsWithBalances() throws Exception {
        mvc.perform(get("/accounts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].accountNumber").value("EG-0001-0001"))
                .andExpect(jsonPath("$[0].balance").isNumber())
                .andExpect(jsonPath("$[*].ownerName", hasItem("Dave Reserve")));
    }

    // ------------------------------------------------------------------ POST /transfers

    @Test
    void createsTransfer() throws Exception {
        Account a = TestAccounts.create(accounts, "100.00");
        Account b = TestAccounts.create(accounts, "0.00");

        postTransfer(a.getId(), b.getId(), "12.50", null)
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.id").isString())
                .andExpect(jsonPath("$.amount").value(12.5));

        assertThat(balanceOf(accounts, a)).isEqualByComparingTo("87.50");
        assertThat(balanceOf(accounts, b)).isEqualByComparingTo("12.50");
    }

    @Test
    void negativeAmountIsAValidationError() throws Exception {
        Account a = TestAccounts.create(accounts, "100.00");
        Account b = TestAccounts.create(accounts, "0.00");

        postTransfer(a.getId(), b.getId(), "-5", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.amount").value("amount must be greater than zero"));
    }

    @Test
    void missingFieldsAreValidationErrors() throws Exception {
        mvc.perform(post("/transfers").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.sourceAccountId").exists())
                .andExpect(jsonPath("$.errors.destinationAccountId").exists())
                .andExpect(jsonPath("$.errors.amount").exists());
    }

    @Test
    void malformedJsonIsRejected() throws Exception {
        mvc.perform(post("/transfers").contentType(MediaType.APPLICATION_JSON).content("{\"amount\": \"abc\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void sameAccountIsRejected() throws Exception {
        Account a = TestAccounts.create(accounts, "100.00");

        postTransfer(a.getId(), a.getId(), "1.00", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SAME_ACCOUNT"));
    }

    @Test
    void insufficientFundsIsUnprocessable() throws Exception {
        Account a = TestAccounts.create(accounts, "10.00");
        Account b = TestAccounts.create(accounts, "0.00");

        postTransfer(a.getId(), b.getId(), "10.01", null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"))
                .andExpect(jsonPath("$.detail").isString());
    }

    @Test
    void unknownAccountIsNotFound() throws Exception {
        Account a = TestAccounts.create(accounts, "10.00");

        postTransfer(a.getId(), 999_999L, "1.00", null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
    }

    @Test
    void idempotentRetryReturnsOriginalTransfer() throws Exception {
        Account a = TestAccounts.create(accounts, "100.00");
        Account b = TestAccounts.create(accounts, "0.00");
        String key = "api-key-" + a.getId();

        String firstId = com.jayway.jsonpath.JsonPath.read(
                postTransfer(a.getId(), b.getId(), "30.00", key)
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString(), "$.id");

        postTransfer(a.getId(), b.getId(), "30.00", key)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.id").value(firstId));

        assertThat(balanceOf(accounts, a)).isEqualByComparingTo("70.00");
    }

    // ------------------------------------------------------------------ GET /accounts/{id}/transactions

    @Test
    void transactionHistoryIsPaginatedNewestFirst() throws Exception {
        // Seeded account 1 has 3 entries: opening credit, credit from Carol, debit to Bob (newest).
        mvc.perform(get("/accounts/1/transactions").param("size", "1").param("page", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].type").value("DEBIT"))
                .andExpect(jsonPath("$.content[0].amount").value(300.5));

        mvc.perform(get("/accounts/1/transactions").param("size", "1").param("page", "2"))
                .andExpect(jsonPath("$.content[0].description").value("Opening balance"));
    }

    @Test
    void transactionHistoryFiltersByTypeAndDate() throws Exception {
        mvc.perform(get("/accounts/1/transactions").param("type", "CREDIT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        // Both bounds are inclusive calendar days.
        mvc.perform(get("/accounts/1/transactions").param("from", "2026-10-15").param("to", "2026-10-15"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].amount").value(1200.0));

        mvc.perform(get("/accounts/1/transactions").param("from", "2026-11-01"))
                .andExpect(jsonPath("$.totalElements").value(1));

        mvc.perform(get("/accounts/4/transactions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.content.length()").value(0));
    }

    @Test
    void transactionHistoryRejectsBadParameters() throws Exception {
        mvc.perform(get("/accounts/1/transactions").param("from", "2026-12-01").param("to", "2026-11-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));

        mvc.perform(get("/accounts/1/transactions").param("type", "REFUND"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));

        mvc.perform(get("/accounts/1/transactions").param("size", "1000"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAGE_SIZE"));

        mvc.perform(get("/accounts/999999/transactions"))
                .andExpect(status().isNotFound());
    }

    private ResultActions postTransfer(Long from, Long to, String amount, String idempotencyKey) throws Exception {
        String body = "{\"sourceAccountId\":" + from + ",\"destinationAccountId\":" + to + ",\"amount\":" + amount + "}";
        var request = post("/transfers").contentType(MediaType.APPLICATION_JSON).content(body);
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return mvc.perform(request);
    }
}
