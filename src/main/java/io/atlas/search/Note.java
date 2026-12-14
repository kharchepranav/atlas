package io.atlas.search;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
record Note(@JsonProperty("_id") String id, String title, String text, String topic) {
    Note {
        if (id == null || id.isBlank() || title == null || title.isBlank() || text == null || text.isBlank()) {
            throw new IllegalArgumentException("Every document needs a nonempty _id, title and text");
        }
        if (topic == null || topic.isBlank()) topic = "Research";
    }

    static Map<String, Note> read(InputStream source) throws IOException {
        var notes = new LinkedHashMap<String, Note>();
        var json = new ObjectMapper().readerFor(Note.class);
        try (var lines = new BufferedReader(new InputStreamReader(source, StandardCharsets.UTF_8))) {
            String line;
            while ((line = lines.readLine()) != null) {
                Note note = json.readValue(line);
                if (note == null || notes.putIfAbsent(note.id(), note) != null) {
                    throw new IOException("Missing or duplicate document at line " + (notes.size() + 1));
                }
            }
        }
        if (notes.isEmpty()) throw new IOException("The corpus is empty");
        return notes;
    }
}
