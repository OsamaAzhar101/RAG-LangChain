const API_BASE = "";

const $ = (sel) => document.querySelector(sel);

async function fetchHealth() {
    const res = await fetch(`${API_BASE}/api/v1/health`);
    if (!res.ok) throw new Error(`Health check failed (${res.status})`);
    return res.json();
}

async function fetchSearch(params) {
    const url = new URL(`${API_BASE}/api/v1/search`, window.location.origin);
    url.searchParams.set("q", params.q);
    url.searchParams.set("maxResults", String(params.maxResults));
    if (params.minScore !== "" && params.minScore != null) {
        url.searchParams.set("minScore", String(params.minScore));
    }
    const res = await fetch(url.toString());
    const bodyText = await res.text();
    let body;
    try {
        body = bodyText ? JSON.parse(bodyText) : null;
    } catch {
        body = { raw: bodyText };
    }
    if (!res.ok) {
        const msg =
            body?.message ||
            body?.error ||
            (typeof body === "string" ? body : bodyText) ||
            `Search failed (${res.status})`;
        throw new Error(msg);
    }
    return body;
}

function setHealthUI(state, label) {
    const el = $("#healthStatus");
    el.dataset.state = state;
    el.querySelector(".status-label").textContent = label;
}

function scoreTier(score) {
    if (score >= 0.72) return "high";
    if (score >= 0.55) return "mid";
    return "low";
}

function renderResults(data) {
    const list = $("#resultList");
    const meta = $("#resultsMeta");
    const alert = $("#alert");
    const section = $("#resultsSection");

    alert.hidden = true;
    alert.textContent = "";

    const results = data.results || [];
    meta.textContent =
        results.length === 0
            ? "No chunks matched your filters."
            : `${results.length} chunk${results.length === 1 ? "" : "s"} retrieved`;

    list.innerHTML = "";

    if (results.length === 0) {
        const li = document.createElement("li");
        li.className = "empty-state";
        li.textContent =
            "Try lowering the minimum score, broadening your question, or confirm ingestion finished (index READY).";
        list.appendChild(li);
        return;
    }

    results.forEach((item, i) => {
        const li = document.createElement("li");
        li.className = "result-card";

        const header = document.createElement("div");
        header.className = "result-card-header";

        const rank = document.createElement("span");
        rank.className = "rank";
        rank.textContent = `#${i + 1}`;

        const badge = document.createElement("span");
        badge.className = "score-badge";
        const sc = typeof item.score === "number" ? item.score : 0;
        badge.dataset.tier = scoreTier(sc);
        badge.textContent = `Score ${sc.toFixed(4)}`;

        header.append(rank, badge);

        const text = document.createElement("p");
        text.className = "result-text";
        text.textContent = item.text || "";

        li.append(header, text);

        const metaObj = item.metadata && typeof item.metadata === "object" ? item.metadata : {};
        const keys = Object.keys(metaObj).filter((k) => metaObj[k] != null && String(metaObj[k]).length > 0);
        if (keys.length > 0) {
            const grid = document.createElement("dl");
            grid.className = "meta-grid";
            keys.forEach((key) => {
                const wrap = document.createElement("div");
                wrap.className = "meta-item";
                const dt = document.createElement("dt");
                dt.textContent = key;
                const dd = document.createElement("dd");
                dd.textContent = String(metaObj[key]);
                wrap.append(dt, dd);
                grid.appendChild(wrap);
            });
            li.appendChild(grid);
        }

        list.appendChild(li);
    });

    section.setAttribute("aria-busy", "false");
}

function showAlert(message, kind = "error") {
    const alert = $("#alert");
    alert.hidden = false;
    alert.textContent = message;
    alert.dataset.kind = kind;
    $("#resultList").innerHTML = "";
    $("#resultsMeta").textContent = "";
}

async function refreshHealth() {
    try {
        const h = await fetchHealth();
        const s = (h.ingestionState || "").toLowerCase();
        const labels = {
            ready: "Index ready",
            running: "Ingesting…",
            empty: "Not ingested yet",
            failed: "Ingest failed",
        };
        setHealthUI(s, labels[s] || h.ingestionState || "Unknown");
    } catch {
        setHealthUI("error", "API unreachable");
    }
}

function setLoading(loading) {
    const btn = $("#submitBtn");
    const text = btn.querySelector(".btn-text");
    const spin = btn.querySelector(".btn-spinner");
    btn.disabled = loading;
    spin.hidden = !loading;
    text.textContent = loading ? "Searching…" : "Search";
    $("#resultsSection").setAttribute("aria-busy", loading ? "true" : "false");
}

$("#searchForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    const q = $("#queryInput").value.trim();
    if (!q) {
        showAlert("Enter a question or keywords to search.", "info");
        return;
    }

    const maxResults = Number($("#maxResults").value) || 8;
    const minRaw = $("#minScore").value.trim();
    const minScore = minRaw === "" ? "" : Number(minRaw);

    setLoading(true);
    $("#alert").hidden = true;

    try {
        const data = await fetchSearch({ q, maxResults, minScore });
        renderResults(data);
    } catch (err) {
        showAlert(err.message || "Search failed.");
    } finally {
        setLoading(false);
    }
});

refreshHealth();
setInterval(refreshHealth, 15000);
