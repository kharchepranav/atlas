package io.atlas.search;

import org.apache.lucene.store.ByteBuffersDirectory;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIOException;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SearchEngineTest {
    private static final String ORIGINAL = """
            {"_id":"1","title":"Storage","text":"replication"}
            """;

    @Test
    void rewardsAgreementAndBreaksTiesByIdRegardlessOfSourceOrder() {
        var lexical = List.of("p", "shared", "a", "extra");
        var semantic = List.of("a", "shared", "p");
        // 1/11 + 1/13 is slightly higher than 2/12.
        assertThat(SearchEngine.fuse(lexical, semantic)).containsExactly("a", "p", "shared", "extra");
        assertThat(SearchEngine.fuse(semantic, lexical)).containsExactly("a", "p", "shared", "extra");
        assertThat(SearchEngine.fuse(List.of("p", "shared"), List.of("a", "shared")))
                .containsExactly("shared", "a", "p");
    }

    @Test
    void missingSourceAddsNoScoreAndPreservesTheOtherRanking() {
        var ids = List.of("b", "a");
        assertThat(SearchEngine.contribution(0)).isZero();
        assertThat(SearchEngine.contribution(1)).isEqualTo(1.0 / 11);
        assertThat(SearchEngine.fuse(List.of(), ids)).isEqualTo(ids);
        assertThat(SearchEngine.fuse(ids, List.of())).isEqualTo(ids);
        assertThat(SearchEngine.fuse(List.of(), List.of())).isEmpty();
    }

    @Test
    void reusesAnUnchangedIndexButRebuildsWhenTextChangesUnderTheSameId() throws IOException {
        var encoder = mock(BgeEncoder.class);
        when(encoder.encode(anyString())).thenReturn(new float[]{1, 0});
        when(encoder.query(anyString())).thenReturn(new float[]{1, 0});
        try (var directory = new ByteBuffersDirectory()) {
            for (int i = 0; i < 2; i++) {
                try (var engine = new SearchEngine(directory, corpus(ORIGINAL), encoder)) {
                    assertThat(engine.rank("replication").bm25()).containsExactly("1");
                }
            }
            verify(encoder).encode("Storage replication");

            var changed = ORIGINAL.replace("replication", "partitioning");
            try (var engine = new SearchEngine(directory, corpus(changed), encoder)) {
                var ranks = engine.rank("replication");
                assertThat(ranks.bm25()).isEmpty();
                assertThat(ranks.semantic()).containsExactly("1");
                assertThat(ranks.hybrid()).isEqualTo(ranks.semantic());
                assertThat(engine.rank("partitioning").bm25()).containsExactly("1");
            }
            verify(encoder).encode("Storage partitioning");
        }
    }

    @Test
    void partialRebuildKeepsLastCommitReadableWithoutReembedding() throws IOException {
        var encoder = mock(BgeEncoder.class);
        when(encoder.encode(anyString())).thenReturn(new float[]{1, 0});
        when(encoder.encode("Broken document")).thenThrow(new IOException("Encoder offline"));
        var replacement = """
                {"_id":"2","title":"New","text":"document"}
                {"_id":"3","title":"Broken","text":"document"}
                """;
        try (var directory = new ByteBuffersDirectory()) {
            try (var original = AtlasIndex.open(directory, Note.read(corpus(ORIGINAL)), encoder)) {
                assertThat(original.numDocs()).isOne();
            }
            var notes = Note.read(corpus(replacement));
            assertThatIOException().isThrownBy(() -> AtlasIndex.open(directory, notes, encoder))
                    .withMessage("Encoder offline");
            try (var restored = AtlasIndex.open(directory, Note.read(corpus(ORIGINAL)), encoder)) {
                assertThat(restored.numDocs()).isOne();
                assertThat(restored.storedFields().document(0).get("id")).isEqualTo("1");
            }
            verify(encoder).encode("Storage replication");
        }
    }

    @Test
    void rejectsDuplicateDocumentIds() {
        assertThatIOException().isThrownBy(() -> Note.read(corpus(ORIGINAL + ORIGINAL)))
                .withMessageContaining("duplicate document at line 2");
    }

    private static ByteArrayInputStream corpus(String jsonl) {
        return new ByteArrayInputStream(jsonl.getBytes(StandardCharsets.UTF_8));
    }
}
