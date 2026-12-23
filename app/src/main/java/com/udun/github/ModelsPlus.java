package com.udun.github;

import android.util.Pair;

import java.util.List;

/**
 * Model data fitur baru v1.32: Pull Request Manager, Repository Analytics,
 * Notification Center, Mini Terminal, dan editor.
 * (Model lama ada di Models.java — file ini dipecah biar gampang dirawat.)
 */

/* ------------------------------ Pull Request ------------------------------ */

/** Satu PR di daftar. */
final class Pull {
    public final int number;
    public final String title;
    public final String user;
    public final String state;        // open | closed
    public final boolean merged;
    public final boolean draft;
    public final int comments;
    public final int commits;
    public final int additions;
    public final int deletions;
    public final int changedFiles;
    public final List<String> labels;
    public final String head;         // branch asal
    public final String headSha;
    public final String base;         // branch tujuan
    public final long createdAt;
    public final long updatedAt;

    Pull(int number, String title, String user, String state, boolean merged, boolean draft,
         int comments, int commits, int additions, int deletions, int changedFiles,
         List<String> labels, String head, String headSha, String base, long createdAt, long updatedAt) {
        this.number = number;
        this.title = title;
        this.user = user;
        this.state = state;
        this.merged = merged;
        this.draft = draft;
        this.comments = comments;
        this.commits = commits;
        this.additions = additions;
        this.deletions = deletions;
        this.changedFiles = changedFiles;
        this.labels = labels;
        this.head = head;
        this.headSha = headSha;
        this.base = base;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }
}

/** Satu review (approve / request changes / komentar reviewer). */
final class PullReview {
    public final long id;
    public final String user;
    public final String state;   // APPROVED | CHANGES_REQUESTED | COMMENTED | PENDING | DISMISSED
    public final String body;
    public final long submittedAt;

    PullReview(long id, String user, String state, String body, long submittedAt) {
        this.id = id;
        this.user = user;
        this.state = state;
        this.body = body;
        this.submittedAt = submittedAt;
    }
}

/** Satu komentar di PR (komentar issue atau komentar baris kode). */
final class PullComment {
    public final long id;
    public final String user;
    public final String body;
    public final long createdAt;
    public final String path;   // komentar baris kode; kosong = komentar umum

    PullComment(long id, String user, String body, long createdAt, String path) {
        this.id = id;
        this.user = user;
        this.body = body;
        this.createdAt = createdAt;
        this.path = path;
    }
}

/** Satu file yang berubah di PR + patch (diff)-nya. */
final class PullFile {
    public final String path;
    public final String status;   // added | removed | modified | renamed
    public final int additions;
    public final int deletions;
    public final String patch;

    PullFile(String path, String status, int additions, int deletions, String patch) {
        this.path = path;
        this.status = status;
        this.additions = additions;
        this.deletions = deletions;
        this.patch = patch;
    }
}

/** Detail lengkap 1 PR (overview + reviews + comments + files). */
final class PullDetail {
    public final Pull p;
    public final String body;
    /** true = aman di-merge otomatis, false = konflik, null = GitHub masih menghitung */
    public final Boolean mergeable;
    public final String mergeableState;
    public final long mergedAt;
    public final String mergeCommit;
    public final List<PullReview> reviews;
    public final List<PullComment> comments;
    public final List<PullFile> files;

    PullDetail(Pull p, String body, Boolean mergeable, String mergeableState, long mergedAt,
               String mergeCommit, List<PullReview> reviews, List<PullComment> comments, List<PullFile> files) {
        this.p = p;
        this.body = body;
        this.mergeable = mergeable;
        this.mergeableState = mergeableState;
        this.mergedAt = mergedAt;
        this.mergeCommit = mergeCommit;
        this.reviews = reviews;
        this.comments = comments;
        this.files = files;
    }
}

/* ------------------------------ Analytics ------------------------------ */

/** Satu branch + commit terakhirnya. */
final class StatBranch {
    public final String name;
    public final boolean isProtected;
    public final String sha;

    StatBranch(String name, boolean isProtected, String sha) {
        this.name = name;
        this.isProtected = isProtected;
        this.sha = sha;
    }
}

/** Satu commit (buat daftar commit terakhir di halaman analitik). */
final class CommitInfo {
    public final String sha;
    public final String msg;
    public final String user;
    public final long ts;

    CommitInfo(String sha, String msg, String user, long ts) {
        this.sha = sha;
        this.msg = msg;
        this.user = user;
        this.ts = ts;
    }
}

/** Statistik lengkap 1 repo (grafik commit, contributor, branch, issue & PR). */
final class AnalyticsData {
    public final int days;
    public final int totalCommits;   // -1 = ga diketahui (GitHub membatasi)
    public final int committers;
    /** commit per hari: day = "2026-12-01", count = jumlah commit */
    public final List<Pair<String, Integer>> commitsPerDay;
    public final List<CommitInfo> recent;
    /** kontributor: user, jumlah commit */
    public final List<Pair<String, Integer>> contributors;
    public final List<StatBranch> branches;
    /** issue terbuka / tertutup; null = ga diketahui */
    public final Pair<Integer, Integer> issues;
    public final Pair<Integer, Integer> pulls;

    AnalyticsData(int days, int totalCommits, int committers,
                  List<Pair<String, Integer>> commitsPerDay, List<CommitInfo> recent,
                  List<Pair<String, Integer>> contributors, List<StatBranch> branches,
                  Pair<Integer, Integer> issues, Pair<Integer, Integer> pulls) {
        this.days = days;
        this.totalCommits = totalCommits;
        this.committers = committers;
        this.commitsPerDay = commitsPerDay;
        this.recent = recent;
        this.contributors = contributors;
        this.branches = branches;
        this.issues = issues;
        this.pulls = pulls;
    }
}

/* --------------------------- Notification Center ------------------------------ */

/** Satu baris notif di halaman Notifikasi (riwayat, beda dengan antrian ChatNotif). */
final class NotifItem {
    public final long id;
    public final String kind;   // chat | reply | tag | hook
    public final String ev;     // hook: issue | pr | discussion | push
    public final String repo;   // hook: owner/name
    public final String from;
    public final String fromName;
    public final String title;
    public final String text;
    public final long ts;
    public final boolean read;
    /** v1.34: 2 = penting (mention/balasan), 1 = normal. Dipakai badge & filter. */
    public final int priority;

    NotifItem(long id, String kind, String ev, String repo, String from, String fromName,
              String title, String text, long ts, boolean read, int priority) {
        this.id = id;
        this.kind = kind;
        this.ev = ev;
        this.repo = repo;
        this.from = from;
        this.fromName = fromName;
        this.title = title;
        this.text = text;
        this.ts = ts;
        this.read = read;
        this.priority = priority;
    }

    /** Filter app: chat | mention | issue | pr | all */
    public boolean match(String filter) {
        if (filter == null || "all".equals(filter)) return true;
        switch (filter) {
            case "unread": return !read;
            case "chat": return "chat".equals(kind);
            case "mention": return "reply".equals(kind) || "tag".equals(kind);
            case "issue": return "hook".equals(kind) && "issue".equals(ev);
            case "pr": return "hook".equals(kind) && "pr".equals(ev);
            default: return true;
        }
    }
}

final class NotifPage {
    public final List<NotifItem> items;
    public final int unread;

    NotifPage(List<NotifItem> items, int unread) {
        this.items = items;
        this.unread = unread;
    }
}

/** Pengaturan notif 1 repo (event yang ikut / dimatikan). */
final class NotifRepoSettings {
    public final String repo;
    public final boolean enabled;
    public final boolean issue;
    public final boolean pr;
    public final boolean discussion;
    public final boolean push;

    NotifRepoSettings(String repo, boolean enabled, boolean issue, boolean pr,
                      boolean discussion, boolean push) {
        this.repo = repo;
        this.enabled = enabled;
        this.issue = issue;
        this.pr = pr;
        this.discussion = discussion;
        this.push = push;
    }
}

final class NotifSettings {
    public final List<NotifRepoSettings> repos;

    NotifSettings(List<NotifRepoSettings> repos) {
        this.repos = repos;
    }
}

/* ------------------------------ Mini Terminal ------------------------------ */

/** Satu proses (job server) di status terminal. */
final class TermJob {
    public final String id;
    public final String label;
    public final String status;
    public final int done;
    public final int total;
    public final String current;
    public final long startedAt;
    public final String error;
    public final String message;

    TermJob(String id, String label, String status, int done, int total, String current,
            long startedAt, String error, String message) {
        this.id = id;
        this.label = label;
        this.status = status;
        this.done = done;
        this.total = total;
        this.current = current;
        this.startedAt = startedAt;
        this.error = error;
        this.message = message;
    }
}

/** Status awal terminal (proses + vercel + whitelist + versi server). */
final class TermStatus {
    public final String serverVersion;
    public final int online;
    public final boolean vercelConnected;
    public final String activeJob;
    public final List<TermJob> jobs;
    public final List<String> whitelist;

    TermStatus(String serverVersion, int online, boolean vercelConnected, String activeJob,
               List<TermJob> jobs, List<String> whitelist) {
        this.serverVersion = serverVersion;
        this.online = online;
        this.vercelConnected = vercelConnected;
        this.activeJob = activeJob;
        this.jobs = jobs;
        this.whitelist = whitelist;
    }
}

/** Hasil 1 perintah terminal (baris-baris output). */
final class TermResult {
    public final List<String> lines;

    TermResult(List<String> lines) {
        this.lines = lines;
    }
}

/** Satu workflow GitHub Actions (buat "Jalankan workflow"). */
final class Workflow {
    public final String id;
    public final String name;
    public final String file;
    public final String state;

    Workflow(String id, String name, String file, String state) {
        this.id = id;
        this.name = name;
        this.file = file;
        this.state = state;
    }
}
