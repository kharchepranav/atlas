package io.atlas.search;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/** Offline BEIR evaluation. Only query text reaches the retriever. */
public final class Evaluation {
    private static final int K = 10;
    private static final ObjectMapper JSON = new ObjectMapper();

    private Evaluation() {}

    record Metrics(double ndcgAt10, double recallAt10, double mrrAt10) {}

    private record Result(String queryId, Map<String, Integer> relevance,
                          List<String> bm25, List<String> semantic, List<String> hybrid) {}

    private record Report(int queryCount, int corpusSize, int cutoff,
                          Map<String, Metrics> metrics, List<Result> queries) {}

    public static void run(SearchEngine engine, Path dataset, Path output) throws IOException {
        var judgments = readJudgments(dataset.resolve("qrels/test.tsv"));
        var texts = readQueries(dataset.resolve("queries.jsonl"));
        var results = new ArrayList<Result>();
        for (var entry : judgments.entrySet()) {
            String id = entry.getKey();
            String text = texts.get(id);
            if (text == null) {
                throw new IOException("Missing query text for test ID " + id);
            }
            var ranks = engine.rank(text);
            results.add(new Result(id, entry.getValue(),
                    top(ranks.bm25()), top(ranks.semantic()), top(ranks.hybrid())));
        }

        var metrics = new LinkedHashMap<String, Metrics>();
        metrics.put("bm25", mean(results, Result::bm25));
        metrics.put("semantic", mean(results, Result::semantic));
        metrics.put("hybrid", mean(results, Result::hybrid));
        var report = new Report(results.size(), engine.size(), K, metrics, results);
        Files.createDirectories(output.toAbsolutePath().getParent());
        JSON.writerWithDefaultPrettyPrinter().writeValue(output.toFile(), report);

        System.out.printf("Evaluated %d queries over %d documents%n", report.queryCount(), report.corpusSize());
        metrics.forEach((name, m) -> System.out.printf(Locale.ROOT,
                "%-8s  nDCG@10 %.4f  Recall@10 %.4f  MRR@10 %.4f%n",
                name, m.ndcgAt10(), m.recallAt10(), m.mrrAt10()));
    }

    private static List<String> top(List<String> ranking) {
        // Keep the retriever's tie order. A repeated document can earn credit only once.
        return ranking.stream().distinct().limit(K).toList();
    }

    private static Metrics mean(List<Result> results, Function<Result, List<String>> ranking) {
        double ndcg = 0, recall = 0, mrr = 0;
        for (var result : results) {
            var m = score(result.relevance(), ranking.apply(result));
            ndcg += m.ndcgAt10();
            recall += m.recallAt10();
            mrr += m.mrrAt10();
        }
        int n = results.size();
        return new Metrics(ndcg / n, recall / n, mrr / n);
    }

    static Metrics score(Map<String, Integer> relevance, List<String> ranking) {
        var ideal = relevance.values().stream().filter(g -> g > 0).sorted(Comparator.reverseOrder()).toList();
        if (ideal.isEmpty()) {
            return new Metrics(0, 0, 0);
        }
        // trec_eval uses linear gains. The log base cancels between DCG and ideal DCG.
        double dcg = 0, idcg = 0, reciprocalRank = 0;
        int hits = 0;
        for (int i = 0; i < K; i++) {
            double discount = 1.0 / Math.log(i + 2);
            if (i < ideal.size()) {
                idcg += ideal.get(i) * discount;
            }
            int gain = i < ranking.size() ? relevance.getOrDefault(ranking.get(i), 0) : 0;
            if (gain > 0) {
                dcg += gain * discount;
                hits++;
                if (hits == 1) {
                    reciprocalRank = 1.0 / (i + 1);
                }
            }
        }
        return new Metrics(dcg / idcg, (double) hits / ideal.size(), reciprocalRank);
    }

    private static Map<String, Map<String, Integer>> readJudgments(Path path) throws IOException {
        var judgments = new LinkedHashMap<String, Map<String, Integer>>();
        try (var reader = Files.newBufferedReader(path)) {
            if (!"query-id\tcorpus-id\tscore".equals(reader.readLine())) {
                throw new IOException("Expected BEIR qrels header in " + path);
            }
            String line;
            while ((line = reader.readLine()) != null) {
                String[] row = line.split("\t", -1);
                if (row.length != 3 || row[0].isBlank() || row[1].isBlank()) {
                    throw new IOException("Invalid judgment in " + path + ": " + line);
                }
                int grade = Integer.parseInt(row[2]);
                var docs = judgments.computeIfAbsent(row[0], id -> new LinkedHashMap<>());
                Integer previous = docs.put(row[1], grade);
                if (previous != null && previous != grade) {
                    throw new IOException("Conflicting judgments for " + row[0] + " and " + row[1]);
                }
            }
        } catch (NumberFormatException e) {
            throw new IOException("Invalid judgment score in " + path, e);
        }
        if (judgments.isEmpty()) {
            throw new IOException("No test judgments in " + path);
        }
        return judgments;
    }

    private static Map<String, String> readQueries(Path path) throws IOException {
        var texts = new HashMap<String, String>();
        try (var reader = Files.newBufferedReader(path)) {
            String line;
            while ((line = reader.readLine()) != null) {
                var query = JSON.readTree(line);
                String id = query.path("_id").asText("");
                String text = query.path("text").asText("");
                if (id.isBlank() || text.isBlank() || texts.putIfAbsent(id, text) != null) {
                    throw new IOException("Invalid or duplicate query ID '" + id + "' in " + path);
                }
            }
        }
        return texts;
    }
}
