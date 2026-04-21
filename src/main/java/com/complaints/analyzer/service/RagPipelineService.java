package com.complaints.analyzer.service;

import com.complaints.analyzer.config.RagProperties;
import com.complaints.analyzer.ingestion.AmazonReviewCsvLoader;
import com.opencsv.exceptions.CsvException;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.EmbeddingStoreIngestor;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Orchestrates the ingestion pipeline (load → chunk → embed → vector store)
 * and the retrieval pipeline (query → embed → similarity search).
 */
@Service
public class RagPipelineService {

    private static final Logger log = LoggerFactory.getLogger(RagPipelineService.class);

    private final EmbeddingModel embeddingModel;
    private final AmazonReviewCsvLoader csvLoader;
    private final RagProperties ragProperties;

    private volatile EmbeddingStore<TextSegment> embeddingStore = new InMemoryEmbeddingStore<>();
    private volatile IngestionState state = IngestionState.EMPTY;

    public RagPipelineService(
            EmbeddingModel embeddingModel,
            AmazonReviewCsvLoader csvLoader,
            RagProperties ragProperties
    ) {
        this.embeddingModel = embeddingModel;
        this.csvLoader = csvLoader;
        this.ragProperties = ragProperties;
    }

    public IngestionState getState() {
        return state;
    }

    /**
     * Full ingestion: CSV → documents → recursive chunking → MiniLM embeddings → in-memory vector index.
     */
    public synchronized IngestionResult ingestFromCsv(Path csvPath) throws IOException, CsvException {
        state = IngestionState.RUNNING;
        long t0 = System.currentTimeMillis();
        List<Document> documents = csvLoader.loadDocuments(csvPath, ragProperties);
        if (documents.isEmpty()) {
            state = IngestionState.FAILED;
            return new IngestionResult(0, 0, 0, "No documents loaded from CSV");
        }

        InMemoryEmbeddingStore<TextSegment> newStore = new InMemoryEmbeddingStore<>();
        EmbeddingStoreIngestor ingestor = EmbeddingStoreIngestor.builder()
                .embeddingStore(newStore)
                .embeddingModel(embeddingModel)
                .documentSplitter(DocumentSplitters.recursive(
                        ragProperties.getChunkSize(),
                        ragProperties.getChunkOverlap()
                ))
                .build();

        ingestor.ingest(documents);
        this.embeddingStore = newStore;
        long ms = System.currentTimeMillis() - t0;
        state = IngestionState.READY;
        log.info("Ingested {} source rows into vector store in {} ms", documents.size(), ms);
        return new IngestionResult(documents.size(), ms, 0, null);
    }

    /**
     * Retrieval: user query → query embedding → top-k matches from the embedding store.
     */
    public List<RetrievedChunk> retrieve(String query, int maxResults, Double minScoreOverride) {
        if (state != IngestionState.READY) {
            throw new IllegalStateException("Ingestion has not completed successfully. Current state: " + state);
        }
        double minScore = minScoreOverride != null ? minScoreOverride : ragProperties.getMinScore();
        Embedding queryEmbedding = embeddingModel.embed(query).content();
        List<EmbeddingMatch<TextSegment>> matches = embeddingStore.search(
                EmbeddingSearchRequest.builder()
                        .queryEmbedding(queryEmbedding)
                        .maxResults(maxResults)
                        .minScore(minScore)
                        .build()
        ).matches();
        List<RetrievedChunk> out = new ArrayList<>(matches.size());
        for (EmbeddingMatch<TextSegment> m : matches) {
            TextSegment seg = m.embedded();
            out.add(new RetrievedChunk(
                    m.score(),
                    seg.text(),
                    seg.metadata().toMap()
            ));
        }
        return out;
    }

    public enum IngestionState {
        EMPTY,
        RUNNING,
        READY,
        FAILED
    }

    public record IngestionResult(int sourceDocuments, long durationMs, int segmentCount, String error) { }

    public record RetrievedChunk(double score, String text, java.util.Map<String, Object> metadata) { }
}
