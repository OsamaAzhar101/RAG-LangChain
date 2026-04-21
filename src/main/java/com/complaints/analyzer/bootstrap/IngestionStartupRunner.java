package com.complaints.analyzer.bootstrap;

import com.complaints.analyzer.config.RagProperties;
import com.complaints.analyzer.service.RagPipelineService;
import com.opencsv.exceptions.CsvException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@Component
public class IngestionStartupRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(IngestionStartupRunner.class);

    private final RagPipelineService ragPipelineService;
    private final RagProperties ragProperties;

    public IngestionStartupRunner(RagPipelineService ragPipelineService, RagProperties ragProperties) {
        this.ragPipelineService = ragPipelineService;
        this.ragProperties = ragProperties;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!ragProperties.isIngestOnStartup()) {
            log.info("app.rag.ingest-on-startup=false — skip automatic ingestion; call POST /api/v1/ingest");
            return;
        }
        Path path = Path.of(ragProperties.getCsvPath());
        if (!Files.isRegularFile(path)) {
            log.warn("CSV not found at {} — skipping startup ingestion. Place Amazon_Reviews.csv or set app.rag.csv-path", path.toAbsolutePath());
            return;
        }
        try {
            ragPipelineService.ingestFromCsv(path);
        } catch (IOException | CsvException e) {
            log.error("Startup ingestion failed", e);
        }
    }
}
