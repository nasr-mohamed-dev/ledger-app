package com.example.ledger;

import com.example.ledger.domain.EntryType;
import com.example.ledger.domain.LedgerEntry;
import com.example.ledger.repository.LedgerEntryRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Extra feature: POST /accounts opens a new account. */
@SpringBootTest
@AutoConfigureMockMvc
class AccountCreationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    LedgerEntryRepository ledger;
    @Autowired
    ObjectMapper json;

    @Test
    void opensAccountWithOpeningBalanceAndMatchingLedgerEntry() throws Exception {
        String response = createAccount("{\"ownerName\":\"  Nasr Test  \",\"openingBalance\":250.50}")
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.ownerName").value("Nasr Test"))
                .andExpect(jsonPath("$.currency").value("EGP"))
                .andExpect(jsonPath("$.balance").value(250.5))
                .andExpect(jsonPath("$.accountNumber").value(org.hamcrest.Matchers.matchesPattern("EG-\\d{4}-\\d{4}")))
                .andReturn().getResponse().getContentAsString();

        long id = json.readTree(response).get("id").asLong();

        // The opening balance is explained by exactly one CREDIT entry, like the seeded accounts.
        List<LedgerEntry> entries = ledger.findAll().stream().filter(e -> e.getAccountId() == id).toList();
        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).getType()).isEqualTo(EntryType.CREDIT);
        assertThat(entries.get(0).getAmount()).isEqualByComparingTo("250.50");
        assertThat(entries.get(0).getBalanceAfter()).isEqualByComparingTo("250.50");

        mvc.perform(get("/accounts/" + id)).andExpect(status().isOk());
    }

    @Test
    void zeroOpeningBalanceCreatesNoLedgerEntry() throws Exception {
        String response = createAccount("{\"ownerName\":\"Empty\",\"openingBalance\":0}")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long id = json.readTree(response).get("id").asLong();

        assertThat(ledger.findAll().stream().filter(e -> e.getAccountId() == id)).isEmpty();
    }

    @Test
    void newAccountCanSendAndReceiveTransfers() throws Exception {
        long a = idOf(createAccount("{\"ownerName\":\"A\",\"openingBalance\":100}"));
        long b = idOf(createAccount("{\"ownerName\":\"B\",\"openingBalance\":0}"));

        mvc.perform(post("/transfers").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceAccountId\":" + a + ",\"destinationAccountId\":" + b + ",\"amount\":40}"))
                .andExpect(status().isCreated());

        mvc.perform(get("/accounts/" + a)).andExpect(jsonPath("$.balance").value(60.0));
        mvc.perform(get("/accounts/" + b)).andExpect(jsonPath("$.balance").value(40.0));
    }

    @Test
    void rejectsBlankName() throws Exception {
        createAccount("{\"ownerName\":\"   \",\"openingBalance\":10}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.ownerName").value("ownerName is required"));
    }

    @Test
    void rejectsNegativeOpeningBalance() throws Exception {
        createAccount("{\"ownerName\":\"X\",\"openingBalance\":-1}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.openingBalance").value("openingBalance cannot be negative"));
    }

    @Test
    void rejectsMoreThanTwoDecimals() throws Exception {
        createAccount("{\"ownerName\":\"X\",\"openingBalance\":1.234}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    private ResultActions createAccount(String body) throws Exception {
        return mvc.perform(post("/accounts").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private long idOf(ResultActions result) throws Exception {
        JsonNode node = json.readTree(result.andReturn().getResponse().getContentAsString());
        return node.get("id").asLong();
    }
}
