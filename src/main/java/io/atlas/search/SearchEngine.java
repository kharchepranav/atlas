package io.atlas.search;

import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.KnnFloatVectorQuery;
import org.apache.lucene.search.Query;
import org.apache.lucene.store.Directory;
import org.apache.lucene.util.QueryBuilder;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Read-only after construction. IndexSearcher is thread safe, StoredFields is per call. */
final class SearchEngine implements Closeable {
    static final int DEPTH = 50;
    static final int RRF_K = 10;

    private final Map<String, Note> notes;
    private final BgeEncoder encoder;
    private final DirectoryReader reader;
    private final IndexSearcher searcher;
    private final EnglishAnalyzer analyzer = new EnglishAnalyzer();

    SearchEngine(Directory directory, InputStream corpus, BgeEncoder encoder) throws IOException {
        this.notes = Note.read(corpus);
        this.encoder = encoder;
        reader = AtlasIndex.open(directory, notes, encoder);
        searcher = new IndexSearcher(reader);
    }

    int size() {
        return notes.size();
    }

    Note note(String id) {
        return notes.get(id);
    }

    record Rankings(List<String> bm25, List<String> semantic, List<String> hybrid) {}

    Rankings rank(String query) throws IOException {
        // Treat input as plain text. Never interpret Lucene query syntax.
        var lexical = new QueryBuilder(analyzer).createBooleanQuery("content", query);
        var bm25 = lexical == null ? List.<String>of() : retrieve(lexical);
        var semantic = retrieve(new KnnFloatVectorQuery("embedding", encoder.query(query), DEPTH));
        return new Rankings(bm25, semantic, fuse(bm25, semantic));
    }

    private List<String> retrieve(Query query) throws IOException {
        var fields = searcher.storedFields();
        var ids = new ArrayList<String>();
        for (var hit : searcher.search(query, DEPTH).scoreDocs) {
            ids.add(fields.document(hit.doc).get("id"));
        }
        return List.copyOf(ids);
    }

    static List<String> fuse(List<String> lexical, List<String> semantic) {
        Map<String, Double> scores = new HashMap<>();
        for (var ranking : List.of(lexical, semantic)) {
            for (int i = 0; i < ranking.size(); i++) {
                scores.merge(ranking.get(i), contribution(i + 1), Double::sum);
            }
        }
        return scores.keySet().stream()
                .sorted(Comparator.<String>comparingDouble(scores::get).reversed().thenComparing(Comparator.naturalOrder()))
                .toList();
    }

    static double contribution(int rank) {
        return rank > 0 ? 1.0 / (RRF_K + rank) : 0.0;
    }

    @Override
    public void close() throws IOException {
        analyzer.close();
        reader.close();
    }
}
