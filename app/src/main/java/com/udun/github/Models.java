package com.udun.github;

import android.util.Pair;

import java.util.List;
import java.util.Map;

/**
 * Semua model data (dipindah dari Api.java biar bisa dipakai dengan nama pendek
 * di seluruh package — sama seperti posisi top-level di versi Kotlin).
 */
class ApiException extends RuntimeException {
    public final int status;
    public final String code;
    /** detik tunggu yang disarankan server (429), 0 = ga ada */
    public int retryAfterSec;

    ApiException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    /** true kalau session / token GitHub sudah ga berlaku -> harus login ulang */
    public boolean authLost() {
        return "session_invalid".equals(code) || "github_unauthorized".equals(code);
    }
}

final class Repo {
    public final String name;
    public final String fullName;
    public final boolean isPrivate;

    Repo(String name, String fullName, boolean isPrivate) {
        this.name = name;
        this.fullName = fullName;
        this.isPrivate = isPrivate;
    }

    public String owner() {
        int i = fullName.indexOf('/');
        return i < 0 ? fullName : fullName.substring(0, i);
    }
}

final class Item {
    public final String name;
    public final String path;
    public final String type;
    public final long size;

    Item(String name, String path, String type, long size) {
        this.name = name;
        this.path = path;
        this.type = type;
        this.size = size;
    }

    public boolean isDir() {
        return "dir".equals(type);
    }
}

final class AppUpdate {
    public final long code;
    public final String name;
    public final String notes;
    public final boolean force;
    public final String sha256;
    public final long size;

    AppUpdate(long code, String name, String notes, boolean force, String sha256, long size) {
        this.code = code;
        this.name = name;
        this.notes = notes;
        this.force = force;
        this.sha256 = sha256;
        this.size = size;
    }
}

/** Isi halaman Info (tombol ! di aplikasi), diedit admin lewat web. */
final class AppInfo {
    public final String title;
    public final String body;
    public final long updatedAt;

    AppInfo(String title, String body, long updatedAt) {
        this.title = title;
        this.body = body;
        this.updatedAt = updatedAt;
    }
}

/** Satu baris riwayat versi, ditampilkan di tab Changelog halaman Info. */
final class ChangelogEntry {
    public final String version;
    public final String notes;
    public final long date;

    ChangelogEntry(String version, String notes, long date) {
        this.version = version;
        this.notes = notes;
        this.date = date;
    }
}

final class ChatMsg {
    public final long id;
    public final String user;
    public final String name;
    public final String avatar;
    public final String text;
    public final long ts;
    /** pesan yang dibalas (null = bukan balasan) */
    public final ChatReply replyTo;

    ChatMsg(long id, String user, String name, String avatar, String text, long ts, ChatReply replyTo) {
        this.id = id;
        this.user = user;
        this.name = name;
        this.avatar = avatar;
        this.text = text;
        this.ts = ts;
        this.replyTo = replyTo;
    }
}

/** Satu orang di daftar pilihan @tag. */
final class ChatUser {
    public final String user;
    public final String name;

    ChatUser(String user, String name) {
        this.user = user;
        this.name = name;
    }
}

/** Cuplikan pesan yang dibalas. */
final class ChatReply {
    public final long id;
    public final String user;
    public final String text;

    ChatReply(long id, String user, String text) {
        this.id = id;
        this.user = user;
        this.text = text;
    }
}

/** Notifikasi dari server: dibalas / di-@tag / pesan baru / event webhook repo. */
final class ChatNotif {
    public final long id;
    public final String kind; // "reply" | "tag" | "chat" | "hook"
    public final String from;
    public final String fromName;
    public final String title; // judul khusus (notif webhook repo); kosong = judul standar
    public final String text;
    public final long ts;

    ChatNotif(long id, String kind, String from, String fromName, String title, String text, long ts) {
        this.id = id;
        this.kind = kind;
        this.from = from;
        this.fromName = fromName;
        this.title = title;
        this.text = text;
        this.ts = ts;
    }
}

/** Status webhook repo: terpasang di server ini (notif issue/komentar/PR/diskusi aktif) atau belum. */
final class WebhookInfo {
    public final boolean installed;
    public final long id;      // id hook di GitHub (0 kalau belum terpasang)
    public final String url;   // URL endpoint webhook server (Payload URL di github.com)
    public final String secret; // secret webhook (dipakai kalau pasang manual di github.com)
    public final String events; // daftar event yang dikirim GitHub

    WebhookInfo(boolean installed, long id, String url, String secret, String events) {
        this.installed = installed;
        this.id = id;
        this.url = url;
        this.secret = secret;
        this.events = events;
    }
}

final class ChatPage {
    public final List<ChatMsg> messages;
    public final long last;
    public final int online;
    public final List<ChatNotif> notifs;

    ChatPage(List<ChatMsg> messages, long last, int online, List<ChatNotif> notifs) {
        this.messages = messages;
        this.last = last;
        this.online = online;
        this.notifs = notifs;
    }
}

/** Jawaban ringan /api/chat/ping: dipakai ikon sinyal + dot merah tombol chat (online + belum dibaca). */
final class ChatPing {
    public final int online;
    /** pesan chat yang belum dilihat sejak terakhir buka chat (buat dot merah di tombol chat) */
    public final int unread;
    public final long ms;     // latensi ke server (diukur di HP)
    public final List<ChatNotif> notifs; // peek -> selalu kosong (notif tidak dimakan beranda)

    ChatPing(int online, int unread, long ms, List<ChatNotif> notifs) {
        this.online = online;
        this.unread = unread;
        this.ms = ms;
        this.notifs = notifs;
    }
}

/** Satu baris riwayat aktivitas (nama file lengkap + waktu). [backup] = isi lama file masih tersimpan di server. */
final class HistoryItem {
    public final long id;
    public final long t;
    public final String repo;
    public final String action;
    public final String path;
    public final String from;
    public final long size;
    public final boolean backup;
    public final long bsize;
    public final String gone;
    public final String commit;

    HistoryItem(long id, long t, String repo, String action, String path, String from,
                long size, boolean backup, long bsize, String gone, String commit) {
        this.id = id;
        this.t = t;
        this.repo = repo;
        this.action = action;
        this.path = path;
        this.from = from;
        this.size = size;
        this.backup = backup;
        this.bsize = bsize;
        this.gone = gone;
        this.commit = commit;
    }
}

final class HistoryPage {
    public final List<HistoryItem> items;
    public final boolean hasMore;

    HistoryPage(List<HistoryItem> items, boolean hasMore) {
        this.items = items;
        this.hasMore = hasMore;
    }
}

/** Laporan ringkas (hari ini / 7 hari / 30 hari). */
final class Report {
    public final String period;
    public final long from;
    public final long to;
    public final int total, added, updated, deleted, moved, folders, restored, uniqueFiles;
    public final List<Pair<String, Integer>> repos;
    public final List<Pair<String, Integer>> files;
    public final List<Pair<String, Integer>> daily;
    public final int backupCount;
    public final long backupBytes;
    public final int keepDays;
    public final long quotaBytes;
    public final boolean backupEnabled;

    Report(String period, long from, long to, int total, int added, int updated, int deleted,
           int moved, int folders, int restored, int uniqueFiles,
           List<Pair<String, Integer>> repos, List<Pair<String, Integer>> files, List<Pair<String, Integer>> daily,
           int backupCount, long backupBytes, int keepDays, long quotaBytes, boolean backupEnabled) {
        this.period = period;
        this.from = from;
        this.to = to;
        this.total = total;
        this.added = added;
        this.updated = updated;
        this.deleted = deleted;
        this.moved = moved;
        this.folders = folders;
        this.restored = restored;
        this.uniqueFiles = uniqueFiles;
        this.repos = repos;
        this.files = files;
        this.daily = daily;
        this.backupCount = backupCount;
        this.backupBytes = backupBytes;
        this.keepDays = keepDays;
        this.quotaBytes = quotaBytes;
        this.backupEnabled = backupEnabled;
    }
}

/** Hasil membersihkan riwayat di server. */
final class ClearResult {
    public final int removed;
    public final int backupsRemoved;
    public final long freedBytes;

    ClearResult(int removed, int backupsRemoved, long freedBytes) {
        this.removed = removed;
        this.backupsRemoved = backupsRemoved;
        this.freedBytes = freedBytes;
    }
}

final class TreeResult {
    public final String branch;
    public final List<Item> items;

    TreeResult(String branch, List<Item> items) {
        this.branch = branch;
        this.items = items;
    }
}

final class Job {
    public final String id;
    public final String label;
    public final String status;
    public final int done;
    public final int total;
    public final String current;
    public final List<String> failed;
    public final int failedCount;
    public final String message;
    public final String error;
    public final boolean hasResult;
    /** "rate_limited" kalau GitHub membatasi request (proses dihentikan, jangan diulang terus). */
    public final String errorCode;
    /** Data tambahan job (v1.33): hasil AI review / secret scan (JSON mentah), null kalau ga ada. */
    public org.json.JSONObject stats; // diisi oleh Api.job()

    Job(String id, String label, String status, int done, int total, String current,
        List<String> failed, int failedCount, String message, String error,
        boolean hasResult, String errorCode) {
        this.id = id;
        this.label = label;
        this.status = status;
        this.done = done;
        this.total = total;
        this.current = current;
        this.failed = failed;
        this.failedCount = failedCount;
        this.message = message;
        this.error = error;
        this.hasResult = hasResult;
        this.errorCode = errorCode;
    }
}

/* ------------------------------ GitHub Actions ------------------------------ */

/** Satu run workflow GitHub Actions. */
final class ActionRun {
    public final String id;
    public final String name;
    public final String workflow;
    public final String branch;
    public final String status;
    public final String event;
    public final String commit;
    public final long startedAt;
    public final long updatedAt;

    ActionRun(String id, String name, String workflow, String branch, String status,
              String event, String commit, long startedAt, long updatedAt) {
        this.id = id;
        this.name = name;
        this.workflow = workflow;
        this.branch = branch;
        this.status = status;
        this.event = event;
        this.commit = commit;
        this.startedAt = startedAt;
        this.updatedAt = updatedAt;
    }
}

/** Ringkasan status run di halaman daftar (buat "cek berhasil atau eror"). */
final class ActionsSummary {
    public final List<ActionRun> runs;
    public final Map<String, Integer> count;

    ActionsSummary(List<ActionRun> runs, Map<String, Integer> count) {
        this.runs = runs;
        this.count = count;
    }
}

/** Satu job (mesin build) dalam 1 run: daftar step + statusnya. */
final class ActionStep {
    public final String name;
    public final int number;
    public final String status;

    ActionStep(String name, int number, String status) {
        this.name = name;
        this.number = number;
        this.status = status;
    }
}

final class ActionJob {
    public final String id;
    public final String name;
    public final String status;
    public final long startedAt;
    public final long completedAt;
    public final List<ActionStep> steps;

    ActionJob(String id, String name, String status, long startedAt, long completedAt, List<ActionStep> steps) {
        this.id = id;
        this.name = name;
        this.status = status;
        this.startedAt = startedAt;
        this.completedAt = completedAt;
        this.steps = steps;
    }
}

final class ActionRunDetail {
    public final ActionRun run;
    public final List<ActionJob> jobs;

    ActionRunDetail(ActionRun run, List<ActionJob> jobs) {
        this.run = run;
        this.jobs = jobs;
    }
}

/** Log lengkap run/job (list baris, true = sebagian awal dipotong). */
final class ActionsLog {
    public final List<String> lines;
    public final boolean truncated;

    ActionsLog(List<String> lines, boolean truncated) {
        this.lines = lines;
        this.truncated = truncated;
    }
}

/* ------------------------------ Vercel ------------------------------ */

final class VercelTeam {
    public final String id;
    public final String name;

    VercelTeam(String id, String name) {
        this.id = id;
        this.name = name;
    }
}

final class VercelStatus {
    public final boolean connected;
    public final String user;
    public final String teamId;

    VercelStatus(boolean connected, String user, String teamId) {
        this.connected = connected;
        this.user = user;
        this.teamId = teamId;
    }
}

final class VercelProject {
    public final String id;
    public final String name;
    public final String framework;
    public final String repo;
    public final String latestState;
    public final String latestId;
    public final String latestUrl;

    VercelProject(String id, String name, String framework, String repo,
                  String latestState, String latestId, String latestUrl) {
        this.id = id;
        this.name = name;
        this.framework = framework;
        this.repo = repo;
        this.latestState = latestState;
        this.latestId = latestId;
        this.latestUrl = latestUrl;
    }
}

final class VercelEnv {
    public final String id;
    public final String key;
    public final String type;
    public final List<String> targets;
    public final String gitBranch;
    public final String comment;

    VercelEnv(String id, String key, String type, List<String> targets, String gitBranch, String comment) {
        this.id = id;
        this.key = key;
        this.type = type;
        this.targets = targets;
        this.gitBranch = gitBranch;
        this.comment = comment;
    }
}

final class VercelEnvValue {
    public final boolean readable;
    public final String value;

    VercelEnvValue(boolean readable, String value) {
        this.readable = readable;
        this.value = value;
    }
}

final class VercelDeploy {
    public final String id;
    public final String name;
    public final String url;
    public final String state;
    public final String target;
    public final long createdAt;
    public final String commit;
    public final String branch;

    VercelDeploy(String id, String name, String url, String state, String target,
                 long createdAt, String commit, String branch) {
        this.id = id;
        this.name = name;
        this.url = url;
        this.state = state;
        this.target = target;
        this.createdAt = createdAt;
        this.commit = commit;
        this.branch = branch;
    }
}

final class VercelLog {
    public final long ts;
    public final String level;
    public final String text;
    public final int status;
    public final String path;
    public final String method;

    VercelLog(long ts, String level, String text, int status, String path, String method) {
        this.ts = ts;
        this.level = level;
        this.text = text;
        this.status = status;
        this.path = path;
        this.method = method;
    }
}

final class VercelLogs {
    public final List<VercelLog> lines;
    public final boolean truncated;

    VercelLogs(List<VercelLog> lines, boolean truncated) {
        this.lines = lines;
        this.truncated = truncated;
    }
}
