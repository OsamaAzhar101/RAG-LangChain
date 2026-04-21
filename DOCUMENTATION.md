# Common Complaint Analyzer — Application Documentation

This document explains what the **Common Complaint Analyzer** does, how it is structured, and how data flows through the system from raw Amazon reviews to vector search results. The application is a **Spring Boot** service that implements a **RAG-style retrieval pipeline** using **LangChain4j** (the Java counterpart to LangChain concepts): documents are embedded and stored in a vector index; user queries are embedded and matched against that index.

---

## 1. Purpose

The goal is to support **complaint-oriented analysis** over customer review text. Instead of scanning the full CSV for every question, the system:

1. **Indexes** each review (and optional sub-chunks) as a **vector** in an **embedding store** (vector database).
2. **Retrieves** the most **semantically similar** pieces of text when you ask a natural-language question (for example, “What do people say about delivery problems?”).

The current implementation focuses on the **retrieval** half of RAG (Retrieval-Augmented Generation): it returns **ranked text chunks with similarity scores and metadata**. You can later attach a **large language model (LLM)** to turn those chunks into a synthesized answer; that generation step is not required for the retrieval pipeline to work.

---

## 2. Technology Stack

| Layer | Choice | Role |
|--------|--------|------|
| Runtime | Java 17+ | Application runtime |
| Framework | Spring Boot 3.3 | HTTP API, dependency injection, lifecycle |
| “LangChain” in Java | LangChain4j 1.0.0 | Documents, splitting, embeddings, embedding store |
| Embeddings | `AllMiniLmL6V2EmbeddingModel` | **Local, free** ONNX model (no external API key for embeddings) |
| Vector store | `InMemoryEmbeddingStore` | In-process vector index (good for demos; swappable for Postgres/pgvector, Redis, etc.) |
| CSV parsing | OpenCSV | Reads `Amazon_Reviews.csv`, including quoted multiline fields |

---

## 3. Source Data: `Amazon_Reviews.csv`

The loader expects a header row with these columns (names must match):

| Column | Meaning |
|--------|---------|
| Reviewer Name | Who wrote the review |
| Profile Link | Path or URL fragment for the reviewer profile |
| Country | Reviewer location |
| Review Count | How many reviews that user has posted |
| Review Date | When the review was posted |
| Rating | Textual rating (e.g. “Rated 1 out of 5 stars”) |
| Review Title | Short headline |
| Review Text | Full free-text feedback |
| Date of Experience | When the customer experienced the product/service |

Rows with **both** empty title and empty review text are **skipped**.

---

## 4. High-Level Architecture

```mermaid
flowchart LR
  subgraph ingestion [Ingestion pipeline]
    CSV[Amazon_Reviews.csv]
    LD[AmazonReviewCsvLoader]
    DOC[Documents plus Metadata]
    SPLIT[Recursive chunking]
    EMB[AllMiniLmL6V2EmbeddingModel]
    VDB[InMemoryEmbeddingStore]
    CSV --> LD --> DOC --> SPLIT --> EMB --> VDB
  end

  subgraph retrieval [Retrieval pipeline]
    Q[User query]
    QE[Same embedding model]
    SRCH[EmbeddingSearchRequest]
    OUT[Ranked chunks plus scores]
    Q --> QE --> SRCH --> VDB
    VDB --> OUT
  end
```

- **One shared `EmbeddingModel` bean** embeds both **documents at ingest time** and **queries at search time**. That way, vectors live in the **same semantic space**, which is required for meaningful similarity search.

---

## 5. Application Startup and Configuration

### 5.1 Entry point

Spring Boot starts `ComplaintAnalyzerApplication`, which enables configuration binding for `RagProperties` (`@EnableConfigurationProperties`).

### 5.2 Configuration properties (`application.yml` → `RagProperties`)

Settings under `app.rag` control behavior:

| Property | Default | Meaning |
|----------|---------|---------|
| `csv-path` | `Amazon_Reviews.csv` | Path relative to the **process working directory**, or an absolute path |
| `max-ingest-rows` | `2000` | Cap on how many **data rows** to load after the header. `0` means **all** rows |
| `ingest-on-startup` | `true` | If true, try to ingest automatically after the app starts |
| `chunk-size` | `500` | Target chunk size in **characters** for recursive splitting |
| `chunk-overlap` | `80` | Overlap between consecutive chunks (characters), so context is not cut awkwardly |
| `min-score` | `0.45` in YAML / `0.5` in Java default | Minimum **cosine similarity** for a hit to be returned (unless overridden per request) |

Note: `application.yml` sets `min-score: 0.45`; the Java class default is `0.5` if a property is missing. The YAML value wins at runtime.

### 5.3 Embedding model bean

`RagBeansConfiguration` registers a singleton `EmbeddingModel`:

- **`AllMiniLmL6V2EmbeddingModel`**: a packaged **MiniLM L6 v2**–family model running **inside the JVM** via ONNX. The first run may extract native libraries and load weights; after that, embedding calls are local and do not bill an external API.

### 5.4 Automatic ingestion (`IngestionStartupRunner`)

`IngestionStartupRunner` implements Spring’s `ApplicationRunner` and runs **once** after the context is ready:

1. If `ingest-on-startup` is **false**, it logs that ingestion was skipped and exits (you must call `POST /api/v1/ingest` manually).
2. If the file at `csv-path` is **not** a regular file, it logs a warning and skips ingestion (common if you start the JAR from the wrong directory).
3. Otherwise it calls `RagPipelineService.ingestFromCsv(path)`.

If ingestion throws, the error is logged; the app **keeps running**, but search will fail until a successful ingest completes.

---

## 6. Ingestion Pipeline (Step by Step)

Ingestion is implemented in `RagPipelineService.ingestFromCsv` and `AmazonReviewCsvLoader`.

### Step 1: State and synchronization

`ingestFromCsv` is **`synchronized`**, so only one ingestion runs at a time. It sets state to **`RUNNING`** so callers know work is in progress.

### Step 2: Load CSV into LangChain4j `Document` objects

`AmazonReviewCsvLoader.loadDocuments`:

1. Reads the entire CSV with OpenCSV’s `CSVReader` (handles **quoted fields** and **multiline** review text correctly).
2. Parses the **first row** as headers and builds a column index map (`mapHeader`).
3. Iterates data rows from row `1` up to `limit`, where  
   `limit = min(maxIngestRows, totalDataRows)` if `maxIngestRows > 0`, else **all** data rows.
4. For each row, `rowToDocument` builds:
   - **Body text**: a single string that includes reviewer, country, counts, dates, rating, title, and the full review text. This is what the embedding model “sees” for semantic search.
   - **Metadata**: structured key/value copies of the same fields (plus profile link), attached to the document for filtering, display, or future filtering in the vector store.

Empty title **and** empty body → **no document** for that row.

### Step 3: Chunking (splitting)

Not every review needs splitting; short ones may become a single segment. Long reviews are split so that:

- Retrieved snippets are **focused** and fit better in a future LLM prompt.
- Similarity search can match **part** of a long complaint, not only the beginning.

The ingestor uses LangChain4j’s **`DocumentSplitters.recursive(chunkSize, chunkOverlap)`**:

- **Recursive** splitting tries to break text on natural boundaries (paragraphs, lines, then finer units) before hard-cutting, so chunks stay readable.
- **Overlap** repeats a small tail of the previous chunk at the start of the next, reducing the chance that an important sentence sits exactly on a boundary and is lost.

Chunk parameters come from `RagProperties` (`chunk-size`, `chunk-overlap`).

### Step 4: Embedding

`EmbeddingStoreIngestor` (LangChain4j) is configured with:

- The same **`EmbeddingModel`** bean used everywhere.
- The **`documentSplitter`** from the previous step.
- A **fresh** `InMemoryEmbeddingStore` instance for this ingest run.

For each text segment produced from the documents, the ingestor:

1. Calls the model to produce a **dense vector** (embedding).
2. Stores the vector together with the **`TextSegment`** (text + metadata inherited from the parent document, plus any splitter-added metadata such as chunk index when applicable).

### Step 5: Swap in the new store

After a successful ingest:

- The service replaces the field `embeddingStore` with the **new** `InMemoryEmbeddingStore`.
- State becomes **`READY`**.

If no documents were loaded, state is **`FAILED`** and an error message is returned in `IngestionResult`.

**Why replace the store?** In-memory stores do not need a manual “clear” API in this design: rebuilding a new store avoids stale vectors from a previous CSV path or schema.

---

## 7. Retrieval Pipeline (Step by Step)

Retrieval is `RagPipelineService.retrieve`.

### Step 1: Preconditions

If state is not **`READY`**, the method throws `IllegalStateException`. The REST layer maps that to **HTTP 412 Precondition Failed** so clients know they must ingest first.

### Step 2: Embed the user query

The query string is passed to **`embeddingModel.embed(query)`**, producing an **`Embedding`** in the **same vector space** as the stored segments.

### Step 3: Vector search

The service builds an **`EmbeddingSearchRequest`** with:

- `queryEmbedding`: the query vector
- `maxResults`: how many hits to return (from the API, capped by validation)
- `minScore`: floor on similarity (request override or `app.rag.min-score`)

It calls **`embeddingStore.search(request)`**, which returns a list of **`EmbeddingMatch<TextSegment>`** objects.

### Step 4: Map to API response

Each match includes:

- **`score`**: similarity (cosine in typical setups; LangChain4j reports a **0–1** style score where higher is more similar)
- **`embedded()`**: the `TextSegment` — its **text** and **metadata** (`toMap()` for JSON serialization)

The HTTP API wraps these in `SearchResponse` with the original query string and the list of results.

---

## 8. HTTP API

Base path: **`/api/v1`**

### `POST /api/v1/ingest`

- **Optional query parameter** `csvPath`: overrides `app.rag.csv-path` for this run.
- **Returns** `IngestionResult`: `sourceDocuments`, `durationMs`, `segmentCount` (currently `0` placeholder), `error` if applicable.

Use this when startup ingest is disabled or when you want to point at another file without changing YAML.

### `GET /api/v1/search`

| Parameter | Required | Default | Notes |
|-----------|----------|---------|--------|
| `q` | Yes | — | Natural-language query |
| `maxResults` | No | `8` | Between 1 and 50 |
| `minScore` | No | from config | Minimum similarity |

**Returns** JSON: `{ "query": "...", "results": [ { "score", "text", "metadata" }, ... ] }`.

### `GET /api/v1/health`

**Returns** `{ "ingestionState": "EMPTY" | "RUNNING" | "READY" | "FAILED" }` so operators can see whether search is expected to work.

---

## 9. Ingestion State Machine

| State | Meaning |
|--------|---------|
| `EMPTY` | Initial; no successful ingest yet |
| `RUNNING` | Ingestion in progress |
| `READY` | Vector index is populated; search allowed |
| `FAILED` | Last ingest found zero documents |

After a failed ingest due to empty documents, you can fix the CSV path and call **`POST /ingest`** again; a successful run moves the state to **`READY`**.

---

## 10. How This Maps to “LangChain RAG”

In Python LangChain tutorials you often see: **load → split → embed → vectorstore → retriever**. Here, the same ideas appear as:

| Concept | This application |
|---------|------------------|
| Load | `AmazonReviewCsvLoader` → `Document` |
| Split | `DocumentSplitters.recursive` inside `EmbeddingStoreIngestor` |
| Embed | `AllMiniLmL6V2EmbeddingModel` |
| Vector store | `InMemoryEmbeddingStore` |
| Retriever | `EmbeddingSearchRequest` + `embeddingStore.search` |

**Generation** (calling an LLM with retrieved context) is the optional next layer: LangChain4j’s `AiServices` + `ContentRetriever` can wrap the same store and model pattern.

---

## 11. Operational Notes

### Working directory and CSV location

Paths like `Amazon_Reviews.csv` are resolved relative to **where you start the process** (for example, `mvn spring-boot:run` from the project folder). If the file is missing, startup ingest is skipped; use an **absolute** `app.rag.csv-path` or the `csvPath` parameter on `/ingest` if you run the JAR from elsewhere.

### Performance and scale

- **CPU** embedding of thousands of rows can take noticeable time on first ingest.
- Use **`max-ingest-rows`** for faster demos; set **`0`** only when you need the full dataset and can wait.
- For production scale, consider a **persistent** embedding store and **batch** or **async** ingestion.

### Swapping the vector database

Replace `InMemoryEmbeddingStore` with a LangChain4j integration for **PostgreSQL + pgvector**, **Redis**, **Milvus**, etc. Keep the **same embedding model** and dimensions unless you re-embed everything.

---

## 12. Key Source Files (Reference)

| File | Responsibility |
|------|----------------|
| `ComplaintAnalyzerApplication.java` | Spring Boot entry + `RagProperties` binding |
| `RagBeansConfiguration.java` | `EmbeddingModel` bean |
| `RagProperties.java` | Typed configuration |
| `application.yml` | Default property values |
| `AmazonReviewCsvLoader.java` | CSV → `Document` + `Metadata` |
| `RagPipelineService.java` | Ingest + search orchestration |
| `IngestionStartupRunner.java` | Optional ingest on startup |
| `RagController.java` | REST endpoints |

---

## 13. Quick Run

From the directory that contains `Amazon_Reviews.csv`:

```bash
mvn spring-boot:run
```

Example search:

```http
GET http://localhost:8080/api/v1/search?q=refund%20issues&maxResults=5
```

This concludes the end-to-end description of **what** the Common Complaint Analyzer does and **how** each step of ingestion and retrieval is carried out inside the Spring Boot and LangChain4j stack.
