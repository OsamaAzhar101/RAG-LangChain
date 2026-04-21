package com.complaints.analyzer.web;

import com.complaints.analyzer.config.RagProperties;
import com.complaints.analyzer.service.RagPipelineService;
import com.complaints.analyzer.service.RagPipelineService.IngestionResult;
import com.complaints.analyzer.service.RagPipelineService.RetrievedChunk;
import com.opencsv.exceptions.CsvException;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

@Validated
@RestController
@RequestMapping("/api/v1")
public class RagController {

    private final RagPipelineService ragPipelineService;
    private final RagProperties ragProperties;

    public RagController(RagPipelineService ragPipelineService, RagProperties ragProperties) {
        this.ragPipelineService = ragPipelineService;
        this.ragProperties = ragProperties;
    }

    @PostMapping("/ingest")
    public IngestionResult ingest(
            @RequestParam(required = false) String csvPath
    ) throws IOException, CsvException {
        String pathStr = csvPath != null && !csvPath.isBlank() ? csvPath : ragProperties.getCsvPath();
        return ragPipelineService.ingestFromCsv(Path.of(pathStr));
    }

    @GetMapping("/search")
    public SearchResponse search(
            @RequestParam @NotBlank String q,
            @RequestParam(defaultValue = "8") @Min(1) @Max(50) int maxResults,
            @RequestParam(required = false) Double minScore
    ) {
        try {
            List<RetrievedChunk> chunks = ragPipelineService.retrieve(q, maxResults, minScore);
            return new SearchResponse(q, chunks);
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.PRECONDITION_FAILED, e.getMessage());
        }
    }

    @GetMapping("/health")
    public HealthResponse health() {
        return new HealthResponse(ragPipelineService.getState().name());
    }

    public record SearchResponse(String query, List<RetrievedChunk> results) { }

    public record HealthResponse(String ingestionState) { }
}
