package com.complaints.analyzer.ingestion;

import com.complaints.analyzer.config.RagProperties;
import com.opencsv.CSVReader;
import com.opencsv.CSVReaderBuilder;
import com.opencsv.exceptions.CsvException;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.Metadata;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class AmazonReviewCsvLoader {

    private static final String COL_REVIEWER = "Reviewer Name";
    private static final String COL_PROFILE = "Profile Link";
    private static final String COL_COUNTRY = "Country";
    private static final String COL_REVIEW_COUNT = "Review Count";
    private static final String COL_REVIEW_DATE = "Review Date";
    private static final String COL_RATING = "Rating";
    private static final String COL_TITLE = "Review Title";
    private static final String COL_TEXT = "Review Text";
    private static final String COL_EXPERIENCE = "Date of Experience";

    public List<Document> loadDocuments(Path csvPath, RagProperties props) throws IOException, CsvException {
        List<Document> documents = new ArrayList<>();
        try (Reader reader = Files.newBufferedReader(csvPath, StandardCharsets.UTF_8);
             CSVReader csvReader = new CSVReaderBuilder(reader).build()) {
            List<String[]> rows = csvReader.readAll();
            if (rows.isEmpty()) {
                return documents;
            }
            String[] header = rows.get(0);
            int[] idx = mapHeader(header);
            int limit = props.getMaxIngestRows() <= 0 ? rows.size() - 1 : Math.min(props.getMaxIngestRows(), rows.size() - 1);
            for (int i = 1; i <= limit; i++) {
                String[] row = rows.get(i);
                Document doc = rowToDocument(row, idx);
                if (doc != null) {
                    documents.add(doc);
                }
            }
        }
        return documents;
    }

    private static int[] mapHeader(String[] header) {
        int[] idx = new int[9];
        for (int i = 0; i < idx.length; i++) {
            idx[i] = -1;
        }
        for (int c = 0; c < header.length; c++) {
            String h = header[c] == null ? "" : header[c].trim();
            switch (h) {
                case COL_REVIEWER -> idx[0] = c;
                case COL_PROFILE -> idx[1] = c;
                case COL_COUNTRY -> idx[2] = c;
                case COL_REVIEW_COUNT -> idx[3] = c;
                case COL_REVIEW_DATE -> idx[4] = c;
                case COL_RATING -> idx[5] = c;
                case COL_TITLE -> idx[6] = c;
                case COL_TEXT -> idx[7] = c;
                case COL_EXPERIENCE -> idx[8] = c;
                default -> { }
            }
        }
        return idx;
    }

    private static Document rowToDocument(String[] row, int[] idx) {
        String reviewer = safeCell(row, idx[0]);
        String profile = safeCell(row, idx[1]);
        String country = safeCell(row, idx[2]);
        String reviewCount = safeCell(row, idx[3]);
        String reviewDate = safeCell(row, idx[4]);
        String rating = safeCell(row, idx[5]);
        String title = safeCell(row, idx[6]);
        String text = safeCell(row, idx[7]);
        String experience = safeCell(row, idx[8]);

        if (text.isBlank() && title.isBlank()) {
            return null;
        }

        String body = """
                Reviewer: %s
                Country: %s
                Review count: %s
                Review date: %s
                Rating: %s
                Date of experience: %s
                Title: %s

                Review text:
                %s
                """.formatted(
                reviewer,
                country,
                reviewCount,
                reviewDate,
                rating,
                experience,
                title,
                text
        ).trim();

        Map<String, String> metaMap = new LinkedHashMap<>();
        metaMap.put(COL_REVIEWER, reviewer);
        metaMap.put(COL_PROFILE, profile);
        metaMap.put(COL_COUNTRY, country);
        metaMap.put(COL_REVIEW_COUNT, reviewCount);
        metaMap.put(COL_REVIEW_DATE, reviewDate);
        metaMap.put(COL_RATING, rating);
        metaMap.put(COL_TITLE, title);
        metaMap.put(COL_EXPERIENCE, experience);
        Metadata metadata = Metadata.from(metaMap);

        return Document.from(body, metadata);
    }

    private static String safeCell(String[] row, int col) {
        if (col < 0 || col >= row.length || row[col] == null) {
            return "";
        }
        return row[col].trim();
    }
}
