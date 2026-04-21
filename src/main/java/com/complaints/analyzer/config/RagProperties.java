package com.complaints.analyzer.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.rag")
public class RagProperties {

    /**
     * Path to Amazon_Reviews.csv (absolute path or relative to the process working directory).
     */
    private String csvPath = "Amazon_Reviews.csv";

    /**
     * Maximum rows to ingest (0 = all rows). Lower this for faster local demos.
     */
    private int maxIngestRows = 2000;

    /**
     * Run ingestion automatically when the application starts.
     */
    private boolean ingestOnStartup = true;

    /**
     * Chunk size (characters) for recursive splitting.
     */
    private int chunkSize = 500;

    /**
     * Overlap between chunks (characters).
     */
    private int chunkOverlap = 80;

    /**
     * Default minimum similarity score for retrieval (0–1 cosine).
     */
    private double minScore = 0.5;

    public String getCsvPath() {
        return csvPath;
    }

    public void setCsvPath(String csvPath) {
        this.csvPath = csvPath;
    }

    public int getMaxIngestRows() {
        return maxIngestRows;
    }

    public void setMaxIngestRows(int maxIngestRows) {
        this.maxIngestRows = maxIngestRows;
    }

    public boolean isIngestOnStartup() {
        return ingestOnStartup;
    }

    public void setIngestOnStartup(boolean ingestOnStartup) {
        this.ingestOnStartup = ingestOnStartup;
    }

    public int getChunkSize() {
        return chunkSize;
    }

    public void setChunkSize(int chunkSize) {
        this.chunkSize = chunkSize;
    }

    public int getChunkOverlap() {
        return chunkOverlap;
    }

    public void setChunkOverlap(int chunkOverlap) {
        this.chunkOverlap = chunkOverlap;
    }

    public double getMinScore() {
        return minScore;
    }

    public void setMinScore(double minScore) {
        this.minScore = minScore;
    }
}
