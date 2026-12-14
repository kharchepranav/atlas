package io.atlas.search;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class SearchApiTest {
    @TempDir static Path index;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("atlas.index", index::toString);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    void realModelFindsThePaymentNoteAndExplainsItsRank() throws Exception {
        var result = mvc.perform(get("/api/search").param("q", " How do I avoid charging customers twice? "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.corpusSize").value(48))
                .andExpect(jsonPath("$.hits[0].id").value("payment-idempotency"))
                .andExpect(jsonPath("$.hits[0].semantic").value(1))
                .andExpect(jsonPath("$.hits[0].hybrid").value(1)).andReturn();
        var hit = json.readTree(result.getResponse().getContentAsByteArray()).at("/hits/0");
        double expected = 1.0 / (10 + hit.path("bm25").asInt()) + 1.0 / 11;
        assertThat(hit.path("fusionScore").asDouble()).isCloseTo(expected, within(1e-8));
    }

    @Test
    void aKeywordMissStillHasSemanticResults() throws Exception {
        mvc.perform(get("/api/search").param("q", "the and or").param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hits.length()").value(1))
                .andExpect(jsonPath("$.hits[0].bm25").doesNotExist())
                .andExpect(jsonPath("$.hits[0].semantic").value(1));
    }

    @Test
    void rejectsEmptyOrExcessiveInputs() throws Exception {
        for (String q : new String[]{" ", "*:*", "a".repeat(257)}) {
            mvc.perform(get("/api/search").param("q", q)).andExpect(status().isBadRequest());
        }
        for (String limit : new String[]{"0", "21", "other"}) {
            mvc.perform(get("/api/search").param("q", "cache").param("limit", limit))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/search")).andExpect(status().isBadRequest());
    }
}
