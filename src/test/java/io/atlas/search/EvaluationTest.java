package io.atlas.search;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static java.util.stream.Collectors.toMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIOException;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EvaluationTest {
    @Test
    void scoresGradedRelevanceAndCountsOnlyTheFirstHitForMrr() {
        var metrics = Evaluation.score(Map.of("a", 3, "b", 1, "c", 0), List.of("c", "b", "a"));
        double dcg = 1 / Math.log(3) + 3 / Math.log(4);
        double ideal = 3 / Math.log(2) + 1 / Math.log(3);
        assertThat(metrics.ndcgAt10()).isCloseTo(dcg / ideal, within(1e-12));
        assertThat(metrics.recallAt10()).isEqualTo(1);
        assertThat(metrics.mrrAt10()).isEqualTo(0.5);
    }

    @Test
    void capsIdealDcgAtTenButCountsEveryRelevantDocumentForRecall() {
        var ids = IntStream.range(0, 12).mapToObj(Integer::toString).toList();
        var relevance = ids.stream().collect(toMap(id -> id, id -> 1));
        var metrics = Evaluation.score(relevance, ids);
        assertThat(metrics.ndcgAt10()).isEqualTo(1);
        assertThat(metrics.recallAt10()).isEqualTo(10.0 / 12);
        assertThat(Evaluation.score(Map.of("10", 1), ids)).isEqualTo(new Evaluation.Metrics(0, 0, 0));
    }

    @Test
    void averagesByQueryIncludingMissesAndWritesAnAuditableReport(@TempDir Path dataset) throws IOException {
        Files.writeString(dataset.resolve("queries.jsonl"), """
                {"_id":"t","text":"train"}
                {"_id":"a","text":"first"}
                {"_id":"b","text":"second"}
                """);
        Files.writeString(Files.createDirectory(dataset.resolve("qrels")).resolve("test.tsv"), """
                query-id\tcorpus-id\tscore
                a\tx\t1
                a\ty\t1
                b\tz\t1
                """);
        var engine = mock(SearchEngine.class);
        when(engine.size()).thenReturn(20);
        when(engine.rank("first")).thenReturn(
                new SearchEngine.Rankings(List.of("x", "x", "y"), List.of(), List.of("y")));
        when(engine.rank("second")).thenReturn(
                new SearchEngine.Rankings(List.of(), List.of("x", "z"), List.of("z")));
        Path output = dataset.resolve("reports/test.json");

        Evaluation.run(engine, dataset, output);

        verify(engine).rank("first");
        verify(engine).rank("second");
        verify(engine, never()).rank("train");
        var report = new ObjectMapper().readTree(output.toFile());
        assertThat(report.path("queryCount").asInt()).isEqualTo(2);
        assertThat(report.path("corpusSize").asInt()).isEqualTo(20);
        assertThat(report.at("/metrics/bm25/ndcgAt10").asDouble()).isEqualTo(0.5);
        assertThat(report.at("/metrics/semantic/mrrAt10").asDouble()).isEqualTo(0.25);
        assertThat(report.at("/metrics/hybrid/recallAt10").asDouble()).isEqualTo(0.75);
        assertThat(report.at("/queries/0/relevance/y").asInt()).isEqualTo(1);
        assertThat(report.at("/queries/0/bm25/1").asText()).isEqualTo("y");
    }

    @Test
    void failsOnMissingQueriesInsteadOfSilentlyInflatingScores(@TempDir Path dataset) throws IOException {
        Files.writeString(dataset.resolve("queries.jsonl"), "");
        Files.writeString(Files.createDirectory(dataset.resolve("qrels")).resolve("test.tsv"),
                "query-id\tcorpus-id\tscore\nmissing\tx\t1\n");
        assertThatIOException().isThrownBy(() ->
                Evaluation.run(mock(SearchEngine.class), dataset, dataset.resolve("report.json")))
                .withMessageContaining("missing");
    }
}
