package io.atlas.search;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.KnnFloatVectorField;
import org.apache.lucene.document.StoredField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.VectorSimilarityFunction;
import org.apache.lucene.store.Directory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;

/** Only committed, complete snapshots are visible to readers. */
final class AtlasIndex {
    private static final Logger LOG = LoggerFactory.getLogger(AtlasIndex.class);
    private static final String SCHEMA = "atlas-1/" + BgeEncoder.MODEL + "/" + BgeEncoder.MAX_TOKENS;

    private AtlasIndex() {}

    static DirectoryReader open(Directory directory, Map<String, Note> notes, BgeEncoder encoder)
            throws IOException {
        Map<String, String> metadata = Map.of("atlas", fingerprint(notes));
        if (DirectoryReader.indexExists(directory)) {
            var existing = DirectoryReader.open(directory);
            if (existing.getIndexCommit().getUserData().equals(metadata)) return existing;
            existing.close();
        }
        try (var analyzer = new EnglishAnalyzer();
             var writer = new IndexWriter(directory, new IndexWriterConfig(analyzer)
                     .setOpenMode(IndexWriterConfig.OpenMode.CREATE).setCommitOnClose(false))) {
            int count = 0;
            for (var note : notes.values()) {
                var doc = new Document();
                doc.add(new StoredField("id", note.id()));
                String content = note.title() + " " + note.text();
                doc.add(new TextField("content", content, Field.Store.NO));
                doc.add(new KnnFloatVectorField("embedding", encoder.encode(content), VectorSimilarityFunction.DOT_PRODUCT));
                writer.addDocument(doc);
                if (++count % 250 == 0) LOG.info("Embedded {}/{} documents", count, notes.size());
            }
            writer.setLiveCommitData(metadata.entrySet());
            writer.commit();
        }
        return DirectoryReader.open(directory);
    }

    private static String fingerprint(Map<String, Note> notes) throws IOException {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(SCHEMA.getBytes(StandardCharsets.UTF_8));
            var json = new ObjectMapper().writerFor(Note.class);
            for (var note : notes.values()) digest.update(json.writeValueAsBytes(note));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
