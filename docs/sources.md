# Data and software credits

## Data

- The 48 engineering notes in `src/main/resources/demo.jsonl` are original example material for Atlas. They are independent of the scientific benchmark.
- [SciFact](https://github.com/allenai/scifact) was introduced by Wadden et al., [Fact or Fiction? Verifying Scientific Claims](https://aclanthology.org/2020.emnlp-main.609/), EMNLP 2020.
- The benchmark uses the [BEIR](https://github.com/beir-cellar/beir) distribution, introduced by Thakur et al., [BEIR: A Heterogeneous Benchmark for Zero-shot Evaluation of Information Retrieval Models](https://arxiv.org/abs/2104.08663), NeurIPS 2021. [Download the SciFact archive](https://public.ukp.informatik.tu-darmstadt.de/thakur/BEIR/datasets/scifact.zip). Its SHA-256 is `536e14446a0ba56ed1398ab1055f39fe852686ecad24a6306c80c490fa8e0165`.
- The saved evaluation contains document IDs, query IDs, relevance labels and rankings. It omits abstract and query text. Consult the upstream data terms before redistributing a corpus.

## Components

- [BAAI BGE-small-en-v1.5](https://huggingface.co/BAAI/bge-small-en-v1.5) is a pretrained English encoder published under the MIT license. Atlas uses the quantized ONNX model and tokenizer resources packaged by [LangChain4j](https://github.com/langchain4j/langchain4j-embeddings) in `langchain4j-embeddings-bge-small-en-v15-q`. The application adds the query instruction, performs inference and normalizes the CLS vector. It performs no training.
- [Spring Boot](https://github.com/spring-projects/spring-boot), [Apache Lucene](https://lucene.apache.org/), [DJL tokenizers](https://github.com/deepjavalibrary/djl), [Caffeine](https://github.com/ben-manes/caffeine) and the [Maven Wrapper](https://maven.apache.org/wrapper/) use the Apache License 2.0. [ONNX Runtime](https://github.com/microsoft/onnxruntime) uses the MIT license. See `pom.xml` for exact dependency versions and the packaged libraries for their notices.
- [Inter](https://rsms.me/inter/) is self-hosted from Fontsource, under the [SIL Open Font License](../src/main/resources/static/fonts/LICENSE.txt). The icon paths, Atlas mark and header canvas were drawn for this project.
