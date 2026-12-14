package io.atlas.search;

import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import org.apache.lucene.util.VectorUtil;

import java.io.IOException;
import java.io.InputStream;
import java.nio.LongBuffer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** One shared CPU session. The model assets are classpath resources, even in the fat jar. */
final class BgeEncoder implements AutoCloseable {
    static final String MODEL = "bge-small-en-v1.5-q";
    static final int MAX_TOKENS = 256;
    private static final int DIMENSIONS = 384;
    private static final String INSTRUCTION = "Represent this sentence for searching relevant passages: ";
    private final OrtEnvironment environment = OrtEnvironment.getEnvironment();
    private final OrtSession session;
    private final HuggingFaceTokenizer tokenizer;

    BgeEncoder() throws IOException {
        try (var options = new OrtSession.SessionOptions();
             var weights = asset(".onnx"); var config = asset("-tokenizer.json")) {
            options.setIntraOpNumThreads(1);
            options.setInterOpNumThreads(1);
            session = environment.createSession(weights.readAllBytes(), options);
            tokenizer = HuggingFaceTokenizer.newInstance(config, Map.of("padding", "false"));
        } catch (OrtException e) {
            throw new IOException("Cannot load " + MODEL, e);
        }
    }

    private static InputStream asset(String suffix) throws IOException {
        var stream = BgeEncoder.class.getResourceAsStream("/" + MODEL + suffix);
        if (stream == null) throw new IOException("Missing model asset " + MODEL + suffix);
        return stream;
    }

    float[] query(String text) throws IOException {
        return encode(INSTRUCTION + text);
    }

    float[] encode(String text) throws IOException {
        long[] ids = tokenizer.encode(text).getIds();
        if (ids.length > MAX_TOKENS) {
            long sep = ids[ids.length - 1];
            ids = Arrays.copyOf(ids, MAX_TOKENS);
            ids[MAX_TOKENS - 1] = sep;
        }

        // Single unpadded sequence. BGE uses the first (CLS) token for sentence similarity.
        long[] mask = new long[ids.length];
        Arrays.fill(mask, 1L);
        try (var input = tensor(ids); var attention = tensor(mask); var types = tensor(new long[ids.length])) {
            var inputs = new HashMap<String, OnnxTensor>();
            inputs.put("input_ids", input);
            inputs.put("attention_mask", attention);
            if (session.getInputNames().contains("token_type_ids")) inputs.put("token_type_ids", types);

            try (var result = session.run(inputs)) {
                float[] vector = new float[DIMENSIONS];
                ((OnnxTensor) result.get(0)).getFloatBuffer().get(vector);
                return VectorUtil.l2normalize(vector);
            }
        } catch (OrtException e) {
            throw new IOException("Cannot embed text", e);
        }
    }

    private OnnxTensor tensor(long[] values) throws OrtException {
        return OnnxTensor.createTensor(environment, LongBuffer.wrap(values), new long[]{1, values.length});
    }

    @Override
    public void close() throws OrtException {
        tokenizer.close();
        session.close();
    }
}
