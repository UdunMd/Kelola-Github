package com.udun.github;

import android.util.Pair;

import java.util.List;

/**
 * Model data fitur v1.34 (server v2.14): Repository Dashboard, Git Graph,
 * Smart Diff Viewer, AI (chat / penjelasan / pesan commit), Webhook Manager,
 * Build Queue, Rate Monitor, pencarian global, dan dashboard Vercel.
 * (Model lama ada di Models.java / ModelsPlus.java / ModelsOps.java.)
 */

/* ------------------------- Repository Dashboard --------------------------- */

/** Ringkasan build GitHub Actions di dashboard repo. */
final class DashBuilds {
    public final int sukses;
    public final int gagal;
    public final int jalan;
    public final int lain;
    public final String lastStatus;   // status run terakhir ("" = belum ada)
    public final String lastName;
    public final long lastTs;

    DashBuilds(int sukses, int gagal, int jalan, int lain,
               String lastStatus, String lastName, long lastTs) {
        this.sukses = sukses;
        this.gagal = gagal;
        this.jalan = jalan;
        this.lain = lain;
        this.lastStatus = lastStatus;
        this.lastName = lastName;
        this.lastTs = lastTs;
    }
}

/** Data lengkap dashboard 1 repo (endpoint /dashboard di server, cache 5 menit). */
final class DashboardData {
    public final String repo;
    public final String branch;
    public final Integer commits30;            // null = ga diketahui (GitHub membatasi)
    public final List<Pair<String, Integer>> series;  // commit per hari
    public final CommitInfo lastCommit;
    public final int committers;
    public final List<Pair<String, Integer>> topContributors;
    public final Integer branches;
    public final Integer issuesOpen;
    public final Integer prsOpen;
    public final DashBuilds builds;
    public final Pair<String, String> deploy;  // project Vercel + state; null = ga tersambung / ga ketemu

    DashboardData(String repo, String branch, Integer commits30,
                  List<Pair<String, Integer>> series, CommitInfo lastCommit, int committers,
                  List<Pair<String, Integer>> topContributors, Integer branches,
                  Integer issuesOpen, Integer prsOpen, DashBuilds builds, Pair<String, String> deploy) {
        this.repo = repo;
        this.branch = branch;
        this.commits30 = commits30;
        this.series = series;
        this.lastCommit = lastCommit;
        this.committers = committers;
        this.topContributors = topContributors;
        this.branches = branches;
        this.issuesOpen = issuesOpen;
        this.prsOpen = prsOpen;
        this.builds = builds;
        this.deploy = deploy;
    }
}

/* -------------------------------- Git Graph -------------------------------- */

/** Satu commit di grafik: sha + parent-nya (buat menggambar garis). */
final class GraphCommit {
    public final String sha;
    public final List<String> parents;
    public final String msg;
    public final String user;
    public final long ts;

    GraphCommit(String sha, List<String> parents, String msg, String user, long ts) {
        this.sha = sha;
        this.parents = parents;
        this.msg = msg;
        this.user = user;
        this.ts = ts;
    }
}

final class GraphResult {
    public final String branch;
    public final List<GraphCommit> commits;

    GraphResult(String branch, List<GraphCommit> commits) {
        this.branch = branch;
        this.commits = commits;
    }
}

/* ----------------------------- Smart Diff Viewer ---------------------------- */

/** Satu file berubah antara 2 ref (compare GitHub). */
final class CompareFile {
    public final String path;
    public final String status;   // added | removed | modified | renamed
    public final int additions;
    public final int deletions;
    public final String patch;    // unified diff (boleh kosong untuk binary)
    public final String previous; // nama lama kalau renamed

    CompareFile(String path, String status, int additions, int deletions, String patch, String previous) {
        this.path = path;
        this.status = status;
        this.additions = additions;
        this.deletions = deletions;
        this.patch = patch;
        this.previous = previous;
    }
}

final class CompareResult {
    public final String base;
    public final String head;
    public final String status;      // ahead | behind | identical | diverged
    public final int ahead;
    public final int behind;
    public final int totalCommits;
    public final List<CompareFile> files;
    public final boolean truncated;

    CompareResult(String base, String head, String status, int ahead, int behind,
                  int totalCommits, List<CompareFile> files, boolean truncated) {
        this.base = base;
        this.head = head;
        this.status = status;
        this.ahead = ahead;
        this.behind = behind;
        this.totalCommits = totalCommits;
        this.files = files;
        this.truncated = truncated;
    }
}

/** Komentar pada satu perubahan diff (tersimpan di server, per user). */
final class DiffComment {
    public final long id;
    public final String repo;
    public final String base;
    public final String head;
    public final String path;
    public final int line;
    public final String text;
    public final long ts;

    DiffComment(long id, String repo, String base, String head, String path, int line, String text, long ts) {
        this.id = id;
        this.repo = repo;
        this.base = base;
        this.head = head;
        this.path = path;
        this.line = line;
        this.text = text;
        this.ts = ts;
    }
}

/* -------------------------------- AI (v1.34) ------------------------------- */

/** Satu pesan di chat AI (role = "user" | "ai"). */
final class AiMsg {
    public final String role;
    public final String text;

    AiMsg(String role, String text) {
        this.role = role;
        this.text = text;
    }
}

/** Jawaban chat AI dengan konteks repo. */
final class AiAnswer {
    public final String answer;
    public final boolean aiUsed;

    AiAnswer(String answer, boolean aiUsed) {
        this.answer = answer;
        this.aiUsed = aiUsed;
    }
}

/** Penjelasan 1 file (outline statis + penjelasan AI kalau aktif). */
final class AiExplain {
    public final String path;
    public final int lines;
    public final long bytes;
    public final String outline;    // outline ringkas dalam teks (dari JSON server)
    public final String explanation;
    public final boolean aiUsed;

    AiExplain(String path, int lines, long bytes, String outline, String explanation, boolean aiUsed) {
        this.path = path;
        this.lines = lines;
        this.bytes = bytes;
        this.outline = outline;
        this.explanation = explanation;
        this.aiUsed = aiUsed;
    }
}

/** Saran pesan commit dari AI / heuristik. */
final class AiCommitMsg {
    public final String message;
    public final String source;    // "ai" | "statis"

    AiCommitMsg(String message, String source) {
        this.message = message;
        this.source = source;
    }
}

/** Hasil analisis struktur project (AI Code Intelligence). */
final class AiStructure {
    public final String summary;
    public final String aiSummary;
    public final int fileCount;
    public final List<Pair<String, Integer>> langs; // bahasa -> jumlah file
    public final List<String> ci;
    public final List<String> manifest;
    public final List<String> entries;
    public final List<String> docs;
    public final int tests;
    public final List<String> bigFiles;

    AiStructure(String summary, String aiSummary, int fileCount,
                List<Pair<String, Integer>> langs, List<String> ci, List<String> manifest,
                List<String> entries, List<String> docs, int tests, List<String> bigFiles) {
        this.summary = summary;
        this.aiSummary = aiSummary;
        this.fileCount = fileCount;
        this.langs = langs;
        this.ci = ci;
        this.manifest = manifest;
        this.entries = entries;
        this.docs = docs;
        this.tests = tests;
        this.bigFiles = bigFiles;
    }
}

/* ------------------------------ Pencarian global ---------------------------- */

/** Satu hasil pencarian (nama file ATAU isi baris). */
final class SearchHit {
    public final String path;
    public final int line;      // 0 = cocok nama file
    public final String text;   // cuplikan baris ("" untuk match nama)
    public final long size;
    public final String match;  // "nama" | "isi"

    SearchHit(String path, int line, String text, long size, String match) {
        this.path = path;
        this.line = line;
        this.text = text;
        this.size = size;
        this.match = match;
    }
}

final class SearchResult {
    public final String query;
    public final List<SearchHit> results;
    public final int scanned;
    public final boolean more;

    SearchResult(String query, List<SearchHit> results, int scanned, boolean more) {
        this.query = query;
        this.results = results;
        this.scanned = scanned;
        this.more = more;
    }
}

/* ------------------------------ Webhook Manager ----------------------------- */

/** Semua hook di sebuah repo (bukan cuma milik server). */
final class RepoHook {
    public final long id;
    public final boolean active;
    public final String url;
    public final String type;
    public final List<String> events;

    RepoHook(long id, boolean active, String url, String type, List<String> events) {
        this.id = id;
        this.active = active;
        this.url = url;
        this.type = type;
        this.events = events;
    }
}

/** Satu baris log pengiriman webhook ke server. */
final class HookLog {
    public final long id;
    public final String repo;
    public final String ev;
    public final String delivery;
    public final long ts;
    public final String status;   // ok | ignored | error
    public final String note;
    public final int notifs;
    public final boolean hasPayload;

    HookLog(long id, String repo, String ev, String delivery, long ts,
            String status, String note, int notifs, boolean hasPayload) {
        this.id = id;
        this.repo = repo;
        this.ev = ev;
        this.delivery = delivery;
        this.ts = ts;
        this.status = status;
        this.note = note;
        this.notifs = notifs;
        this.hasPayload = hasPayload;
    }
}

/* -------------------------------- Build Queue ------------------------------- */

/** Satu job di antrean build server. */
final class QueueJob {
    public final String id;
    public final String kind;
    public final String label;
    public final org.json.JSONObject payload;
    public final int priority;
    public final String status;   // queued | waiting | running | done | error | canceled
    public final String note;
    public final long createdAt;
    public final long startedAt;
    public final long finishedAt;
    public final String error;

    QueueJob(String id, String kind, String label, org.json.JSONObject payload, int priority,
             String status, String note, long createdAt, long startedAt, long finishedAt, String error) {
        this.id = id;
        this.kind = kind;
        this.label = label;
        this.payload = payload;
        this.priority = priority;
        this.status = status;
        this.note = note;
        this.createdAt = createdAt;
        this.startedAt = startedAt;
        this.finishedAt = finishedAt;
        this.error = error;
    }
}

final class QueueStats {
    public final int queued, waiting, running, done, error, canceled, concurrency, total;

    QueueStats(int queued, int waiting, int running, int done, int error, int canceled,
               int concurrency, int total) {
        this.queued = queued;
        this.waiting = waiting;
        this.running = running;
        this.done = done;
        this.error = error;
        this.canceled = canceled;
        this.concurrency = concurrency;
        this.total = total;
    }
}

/* -------------------------------- Rate Monitor ------------------------------ */

/** Status kuota GitHub API (endpoint /api/rate). */
final class RateStatus {
    public final Integer limit;
    public final Integer remaining;
    public final Integer used;
    public final long resetAt;
    public final Integer pct;
    public final String level;      // aman | waspada | kritis | unknown
    public final List<String> warnings;
    public final int sessionRequests;
    public final int serverRequestsToday;
    public final String lastPath;
    public final List<Pair<Long, Integer>> history; // (waktu, sisa kuota)

    RateStatus(Integer limit, Integer remaining, Integer used, long resetAt, Integer pct,
               String level, List<String> warnings, int sessionRequests, int serverRequestsToday,
               String lastPath, List<Pair<Long, Integer>> history) {
        this.limit = limit;
        this.remaining = remaining;
        this.used = used;
        this.resetAt = resetAt;
        this.pct = pct;
        this.level = level;
        this.warnings = warnings;
        this.sessionRequests = sessionRequests;
        this.serverRequestsToday = serverRequestsToday;
        this.lastPath = lastPath;
        this.history = history;
    }
}

/* --------------------------- Deployment Dashboard --------------------------- */

/** Satu domain di akun Vercel. */
final class VercelDomain {
    public final String name;
    public final long createdAt;
    public final boolean verified;

    VercelDomain(String name, long createdAt, boolean verified) {
        this.name = name;
        this.createdAt = createdAt;
        this.verified = verified;
    }
}

/** Overview semua project Vercel (chart, domain, env). */
final class VercelOverview {
    public final List<VercelProject> projects;
    public final List<Pair<String, Integer>> deploysPerDay; // 14 hari
    public final int deployTotal;
    public final int deployOk;
    public final int deployError;
    public final List<VercelDomain> domains;
    public final List<Pair<String, Integer>> envCounts; // project -> jumlah env (-1 = ga bisa dibaca)

    VercelOverview(List<VercelProject> projects, List<Pair<String, Integer>> deploysPerDay,
                   int deployTotal, int deployOk, int deployError,
                   List<VercelDomain> domains, List<Pair<String, Integer>> envCounts) {
        this.projects = projects;
        this.deploysPerDay = deploysPerDay;
        this.deployTotal = deployTotal;
        this.deployOk = deployOk;
        this.deployError = deployError;
        this.domains = domains;
        this.envCounts = envCounts;
    }
}
