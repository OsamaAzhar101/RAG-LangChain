# Common Complaint Analyzer

A **Spring Boot** demo application that performs **semantic search** over Amazon customer reviews using **[LangChain4j](https://github.com/langchain4j/langchain4j)**—the Java library in the same spirit as **LangChain** (document handling, embeddings, vector stores, RAG-style retrieval).

The app **ingests** review data from CSV, **chunks** and **embeds** it with a **local** embedding model (no API key required for vectors), stores vectors in an **in-memory embedding store**, and exposes a **REST API** plus a small **web UI** for retrieval.

> For a full walkthrough of each pipeline step, see **[DOCUMENTATION.md](./DOCUMENTATION.md)**.

---

## Features

| Feature | Description |
|--------|-------------|
| **CSV ingestion** | Loads `Amazon_Reviews.csv` with OpenCSV (handles quoted multiline fields). |
| **Document model** | Each row becomes a LangChain4j `Document` with rich text + `Metadata` (reviewer, country, rating, dates, etc.). |
| **Chunking** | Recursive text splitting via `DocumentSplitters.recursive` (configurable size and overlap). |
| **Embeddings** | Offline **ONNX** model: `AllMiniLmL6V2EmbeddingModel` (MiniLM L6 v2 family)—**free**, runs locally. |
| **Vector store** | `InMemoryEmbeddingStore` for zero-setup indexing (swap for Postgres/pgvector, Redis, etc. in production). |
| **Retrieval** | Query → embed → `EmbeddingSearchRequest` → ranked `TextSegment`s with **cosine similarity** scores. |
| **REST API** | Ingest, search, and health endpoints under `/api/v1`. |
| **Frontend** | Static **retrieval UI** served from Spring (`/`)—search box, results cards, live index status. |

**Note:** This project implements **retrieval (R)** in RAG. It does **not** call an LLM to generate answers; you can add one later (e.g. OpenAI, Ollama) via LangChain4j `AiServices` + `ContentRetriever` if you want synthesized responses.

---

## LangChain vs LangChain4j in this project

**LangChain** (Python ecosystem) popularized composable patterns for LLM apps: chains, tools, memory, and especially **RAG** (load → split → embed → retrieve).

**LangChain4j** brings those ideas to **Java**:

- **`Document` / `Metadata`** — structured units you embed and retrieve.
- **`DocumentSplitter`** — chunking before embedding (here: `DocumentSplitters.recursive`).
- **`EmbeddingModel`** — turns text into vectors (here: local MiniLM ONNX).
- **`EmbeddingStore` / `EmbeddingStoreIngestor`** — persist vectors and segments; **ingestion** is a one-liner pipeline.
- **`EmbeddingSearchRequest`** — **retrieval** over the store with `maxResults` and `minScore`.

Using LangChain4j keeps the **ingestion and retrieval pipeline** explicit, testable, and aligned with how RAG is taught in LangChain tutorials—without hand-rolling vector plumbing in plain Spring services.

---

## Tech stack

- Java **17+**, Spring Boot **3.3**
- LangChain4j **1.0.0** (BOM) + `langchain4j-embeddings-all-minilm-l6-v2`
- OpenCSV, Maven

---

## Prerequisites

- [JDK 17+](https://adoptium.net/) and [Maven](https://maven.apache.org/)
- `Amazon_Reviews.csv` available at the path you configure (default: file named `Amazon_Reviews.csv` in the **current working directory** when you start the app)

---

## Quick start

```bash
git clone https://github.com/OsamaAzhar101/RAG-LangChain.git
cd RAG-LangChain
mvn spring-boot:run
```

Open:

- **UI:** [http://localhost:8080/](http://localhost:8080/)
- **Health:** [http://localhost:8080/api/v1/health](http://localhost:8080/api/v1/health)

For a faster first run (fewer rows embedded), override in `application.yml` or via command line:

```bash
mvn spring-boot:run -Dspring-boot.run.arguments="--app.rag.max-ingest-rows=500"
```

Use `0` for **all** rows (slower on CPU):

```bash
mvn spring-boot:run -Dspring-boot.run.arguments="--app.rag.max-ingest-rows=0"
```

---

## Configuration (`application.yml`)

| Property | Default | Purpose |
|----------|---------|---------|
| `app.rag.csv-path` | `Amazon_Reviews.csv` | Path to the CSV (relative to working directory or absolute). |
| `app.rag.max-ingest-rows` | `2000` | Cap rows for ingest; `0` = no cap. |
| `app.rag.ingest-on-startup` | `true` | Run ingestion automatically if the file exists. |
| `app.rag.chunk-size` | `500` | Recursive splitter segment size (characters). |
| `app.rag.chunk-overlap` | `80` | Overlap between chunks. |
| `app.rag.min-score` | `0.45` | Minimum similarity for search results (unless overridden per request). |

---

## API

| Method | Path | Description |
|--------|------|-------------|
| `POST` | `/api/v1/ingest` | Optional query param `csvPath` to override configured CSV path. |
| `GET` | `/api/v1/search?q=...&maxResults=8&minScore=` | Semantic retrieval (`minScore` optional). |
| `GET` | `/api/v1/health` | Ingestion state: `EMPTY`, `RUNNING`, `READY`, `FAILED`. |

Example:

```http
GET http://localhost:8080/api/v1/search?q=late%20delivery&maxResults=5
```

---

## Project layout

```
src/main/java/com/complaints/analyzer/
  ComplaintAnalyzerApplication.java   # Spring Boot entry
  bootstrap/IngestionStartupRunner.java
  config/RagBeansConfiguration.java   # EmbeddingModel bean
  config/RagProperties.java
  ingestion/AmazonReviewCsvLoader.java
  service/RagPipelineService.java     # Ingest + retrieve
  web/RagController.java
src/main/resources/
  application.yml
  static/                             # Retrieval frontend (HTML/CSS/JS)
Amazon_Reviews.csv                    # Sample dataset (large)
DOCUMENTATION.md                      # Detailed pipeline documentation
README.md                             # This file
```

---

## Repository

- **GitHub:** [https://github.com/OsamaAzhar101/RAG-LangChain](https://github.com/OsamaAzhar101/RAG-LangChain)

---

## License

Specify your license here if you publish the repo publicly.
