package com.udun.github;

import org.json.JSONObject;

import java.util.List;
import java.util.Map;

/**
 * Model data fitur v1.35 (20 fitur baru): Copilot Mini, Backup Repo,
 * Branch Pro, Issue Manager, Bug Fixer, API Tester, Database Manager,
 * Web Preview, Package Manager, Project Generator, Stash, Snippets,
 * Collab, Workflow Builder, Uptime, README Designer, Akun, Template,
 * Release Manager, Pengaturan.
 * (Model lama: Models.java, ModelsPlus.java, ModelsAi.java, ModelsOps.java.)
 */

/* ------------------------------- Copilot Mini ----------------------------- */

/** Satu file di rencana perubahan (Copilot Mini / Project Generator). */
final class GenFile {
    public final String path;
    public final String action;   // create | update | delete
    public final String content;

    GenFile(String path, String action, String content) {
        this.path = path;
        this.action = action;
        this.content = content;
    }
}

/** Rencana Copilot Mini: daftar file + catatan + sumber (ai|statis). */
final class CopilotPlan {
    public final List<GenFile> files;
    public final String notes;
    public final String source;

    CopilotPlan(List<GenFile> files, String notes, String source) {
        this.files = files;
        this.notes = notes;
        this.source = source;
    }
}

/** Rencana AI Project Generator (tipe project + file). */
final class GenPlan {
    public final String type;
    public final String name;
    public final String source;
    public final List<GenFile> files;

    GenPlan(String type, String name, String source, List<GenFile> files) {
        this.type = type;
        this.name = name;
        this.source = source;
        this.files = files;
    }
}

/* ------------------------------ Backup Repo ------------------------------- */

final class BackupItem {
    public final long id;
    public final String repo;
    public final String branch;
    public final long bytes;
    public final int files;
    public final long ts;
    public final boolean auto;

    BackupItem(long id, String repo, String branch, long bytes, int files, long ts, boolean auto) {
        this.id = id;
        this.repo = repo;
        this.branch = branch;
        this.bytes = bytes;
        this.files = files;
        this.ts = ts;
        this.auto = auto;
    }
}

final class BackupInfo {
    public final boolean auto;
    public final int hours;
    public final int keep;
    public final long lastRun;
    public final int count;
    public final long bytes;
    public final long quotaBytes;
    public final List<BackupItem> items;

    BackupInfo(boolean auto, int hours, int keep, long lastRun, int count,
               long bytes, long quotaBytes, List<BackupItem> items) {
        this.auto = auto;
        this.hours = hours;
        this.keep = keep;
        this.lastRun = lastRun;
        this.count = count;
        this.bytes = bytes;
        this.quotaBytes = quotaBytes;
        this.items = items;
    }
}

/* ------------------------------- Branch Pro ------------------------------- */

final class BranchInfo {
    public final String name;
    public final String sha;
    public final boolean isProtected;
    public final boolean isDefault;

    BranchInfo(String name, String sha, boolean isProtected, boolean isDefault) {
        this.name = name;
        this.sha = sha;
        this.isProtected = isProtected;
        this.isDefault = isDefault;
    }
}

final class BranchList {
    public final String defaultBranch;
    public final List<BranchInfo> branches;

    BranchList(String defaultBranch, List<BranchInfo> branches) {
        this.defaultBranch = defaultBranch;
        this.branches = branches;
    }
}

final class CmpCommit {
    public final String sha;
    public final String msg;
    public final String user;
    public final long ts;

    CmpCommit(String sha, String msg, String user, long ts) {
        this.sha = sha;
        this.msg = msg;
        this.user = user;
        this.ts = ts;
    }
}

final class CmpFile {
    public final String path;
    public final String status;
    public final int additions;
    public final int deletions;

    CmpFile(String path, String status, int additions, int deletions) {
        this.path = path;
        this.status = status;
        this.additions = additions;
        this.deletions = deletions;
    }
}

final class BranchCompare {
    public final String base;
    public final String head;
    public final int ahead;
    public final int behind;
    public final String status;
    public final List<CmpCommit> commits;
    public final List<CmpFile> files;

    BranchCompare(String base, String head, int ahead, int behind, String status,
                  List<CmpCommit> commits, List<CmpFile> files) {
        this.base = base;
        this.head = head;
        this.ahead = ahead;
        this.behind = behind;
        this.status = status;
        this.commits = commits;
        this.files = files;
    }
}

/* ------------------------------ Issue Manager ----------------------------- */

final class Issue {
    public final int number;
    public final String title;
    public final String state;      // open | closed
    public final String reason;
    public final String user;
    public final List<String> labels;
    public final String milestone;
    public final List<String> assignees;
    public final int comments;
    public final long createdAt;
    public final long updatedAt;
    public final String body;
    public final String url;

    Issue(int number, String title, String state, String reason, String user,
          List<String> labels, String milestone, List<String> assignees,
          int comments, long createdAt, long updatedAt, String body, String url) {
        this.number = number;
        this.title = title;
        this.state = state;
        this.reason = reason;
        this.user = user;
        this.labels = labels;
        this.milestone = milestone;
        this.assignees = assignees;
        this.comments = comments;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.body = body;
        this.url = url;
    }
}

final class IssueComment {
    public final long id;
    public final String user;
    public final String body;
    public final long createdAt;

    IssueComment(long id, String user, String body, long createdAt) {
        this.id = id;
        this.user = user;
        this.body = body;
        this.createdAt = createdAt;
    }
}

final class Label {
    public final String name;
    public final String color;
    public final String description;

    Label(String name, String color, String description) {
        this.name = name;
        this.color = color;
        this.description = description;
    }
}

final class Milestone {
    public final int number;
    public final String title;
    public final boolean open;
    public final int openIssues;
    public final int closedIssues;
    public final long dueOn;
    public final String description;

    Milestone(int number, String title, boolean open, int openIssues, int closedIssues,
              long dueOn, String description) {
        this.number = number;
        this.title = title;
        this.open = open;
        this.openIssues = openIssues;
        this.closedIssues = closedIssues;
        this.dueOn = dueOn;
        this.description = description;
    }
}

/* -------------------------------- Bug Fixer ------------------------------- */

final class FixResult {
    public final String path;
    public final String fixed;       // null = auto-fix butuh AI
    public final String explanation;
    public final boolean aiUsed;
    public final int findings;
    public final List<ReviewFinding> findingsList;

    FixResult(String path, String fixed, String explanation, boolean aiUsed,
              int findings, List<ReviewFinding> findingsList) {
        this.path = path;
        this.fixed = fixed;
        this.explanation = explanation;
        this.aiUsed = aiUsed;
        this.findings = findings;
        this.findingsList = findingsList;
    }
}

/* -------------------------------- API Tester ------------------------------ */

final class ApiTestResult {
    public final boolean ok;
    public final int status;
    public final String statusText;
    public final long timeMs;
    public final long size;
    public final boolean truncated;
    public final Map<String, String> headers;
    public final String body;
    public final String contentType;
    public final String error;

    ApiTestResult(boolean ok, int status, String statusText, long timeMs, long size,
                  boolean truncated, Map<String, String> headers, String body,
                  String contentType, String error) {
        this.ok = ok;
        this.status = status;
        this.statusText = statusText;
        this.timeMs = timeMs;
        this.size = size;
        this.truncated = truncated;
        this.headers = headers;
        this.body = body;
        this.contentType = contentType;
        this.error = error;
    }
}

final class ApiCollection {
    public final long id;
    public final String name;
    public final String method;
    public final String url;
    public final String body;

    ApiCollection(long id, String name, String method, String url, String body) {
        this.id = id;
        this.name = name;
        this.method = method;
        this.url = url;
        this.body = body;
    }
}

final class ApiHistoryItem {
    public final long id;
    public final String method;
    public final String url;
    public final int status;
    public final long timeMs;
    public final boolean ok;
    public final long ts;

    ApiHistoryItem(long id, String method, String url, int status, long timeMs, boolean ok, long ts) {
        this.id = id;
        this.method = method;
        this.url = url;
        this.status = status;
        this.timeMs = timeMs;
        this.ok = ok;
        this.ts = ts;
    }
}

/* ----------------------------- Database Manager --------------------------- */

final class DbTable {
    public final String name;
    public final int docs;
    public final long bytes;

    DbTable(String name, int docs, long bytes) {
        this.name = name;
        this.docs = docs;
        this.bytes = bytes;
    }
}

final class DbDash {
    public final int collections;
    public final int myCollections;
    public final int docs;
    public final long bytes;
    public final List<DbTable> tables;
    public final List<DbTable> global;

    DbDash(int collections, int myCollections, int docs, long bytes,
           List<DbTable> tables, List<DbTable> global) {
        this.collections = collections;
        this.myCollections = myCollections;
        this.docs = docs;
        this.bytes = bytes;
        this.tables = tables;
        this.global = global;
    }
}

final class DbField {
    public final String name;
    public final String types;
    public final int filledPct;

    DbField(String name, String types, int filledPct) {
        this.name = name;
        this.types = types;
        this.filledPct = filledPct;
    }
}

final class DbTableInfo {
    public final String name;
    public final int docs;
    public final List<DbField> schema;
    public final List<String> sample;

    DbTableInfo(String name, int docs, List<DbField> schema, List<String> sample) {
        this.name = name;
        this.docs = docs;
        this.schema = schema;
        this.sample = sample;
    }
}

final class DbQueryResult {
    public final String table;
    public final int total;
    public final int returned;
    public final List<JSONObject> docs;

    DbQueryResult(String table, int total, int returned, List<JSONObject> docs) {
        this.table = table;
        this.total = total;
        this.returned = returned;
        this.docs = docs;
    }
}

final class DbMonitor {
    public final int files;
    public final long bytes;
    public final boolean writeOk;
    public final String dataDir;
    public final int myCollections;
    public final String engine;

    DbMonitor(int files, long bytes, boolean writeOk, String dataDir,
              int myCollections, String engine) {
        this.files = files;
        this.bytes = bytes;
        this.writeOk = writeOk;
        this.dataDir = dataDir;
        this.myCollections = myCollections;
        this.engine = engine;
    }
}

/* ------------------------------ Package Manager --------------------------- */

final class PkgDep {
    public final String name;
    public final String spec;
    public final String kind;
    public final String eco;
    public final String status;      // ok | outdated | loose | custom | pinned | unknown
    public final String latest;
    public final String note;
    public final String recommend;

    PkgDep(String name, String spec, String kind, String eco, String status,
           String latest, String note, String recommend) {
        this.name = name;
        this.spec = spec;
        this.kind = kind;
        this.eco = eco;
        this.status = status;
        this.latest = latest;
        this.note = note;
        this.recommend = recommend;
    }
}

final class PkgManifest {
    public final String file;
    public final String eco;
    public final String error;
    public final List<PkgDep> rows;

    PkgManifest(String file, String eco, String error, List<PkgDep> rows) {
        this.file = file;
        this.eco = eco;
        this.error = error;
        this.rows = rows;
    }
}

final class PkgScan {
    public final List<PkgManifest> manifests;
    public final int total;
    public final int outdated;
    public final int loose;
    public final String summary;

    PkgScan(List<PkgManifest> manifests, int total, int outdated, int loose, String summary) {
        this.manifests = manifests;
        this.total = total;
        this.outdated = outdated;
        this.loose = loose;
        this.summary = summary;
    }
}

/* ------------------------------ Git Stash Manager ------------------------- */

final class StashItem {
    public final long id;
    public final String repo;
    public final String branch;
    public final String message;
    public final int files;
    public final long bytes;
    public final long ts;
    public final boolean applied;

    StashItem(long id, String repo, String branch, String message, int files,
              long bytes, long ts, boolean applied) {
        this.id = id;
        this.repo = repo;
        this.branch = branch;
        this.message = message;
        this.files = files;
        this.bytes = bytes;
        this.ts = ts;
        this.applied = applied;
    }
}

/* ------------------------------ Code Snippets ----------------------------- */

final class Snippet {
    public final long id;
    public final String title;
    public final String category;
    public final String language;
    public final String code;
    public final String gistUrl;
    public final long updatedAt;

    Snippet(long id, String title, String category, String language, String code,
            String gistUrl, long updatedAt) {
        this.id = id;
        this.title = title;
        this.category = category;
        this.language = language;
        this.code = code;
        this.gistUrl = gistUrl;
        this.updatedAt = updatedAt;
    }
}

final class SnipCategory {
    public final String name;
    public final int count;

    SnipCategory(String name, int count) {
        this.name = name;
        this.count = count;
    }
}

/* --------------------------- Repository Collab ---------------------------- */

final class CollabMember {
    public final String login;
    public final String avatar;
    public final String role;

    CollabMember(String login, String avatar, String role) {
        this.login = login;
        this.avatar = avatar;
        this.role = role;
    }
}

final class CollabStat {
    public final String login;
    public final int events;
    public final long lastTs;
    public final String top;

    CollabStat(String login, int events, long lastTs, String top) {
        this.login = login;
        this.events = events;
        this.lastTs = lastTs;
        this.top = top;
    }
}

final class CollabHistory {
    public final String login;
    public final int commits;
    public final int additions;
    public final int deletions;
    public final long lastTs;

    CollabHistory(String login, int commits, int additions, int deletions, long lastTs) {
        this.login = login;
        this.commits = commits;
        this.additions = additions;
        this.deletions = deletions;
        this.lastTs = lastTs;
    }
}

final class DiscussMsg {
    public final long id;
    public final String user;
    public final String name;
    public final String text;
    public final long ts;

    DiscussMsg(long id, String user, String name, String text, long ts) {
        this.id = id;
        this.user = user;
        this.name = name;
        this.text = text;
        this.ts = ts;
    }
}

/* ---------------------------- Workflow Builder ---------------------------- */

final class WfFile {
    public final String file;
    public final String state;
    public final String workflowName;
    public final int size;

    WfFile(String file, String state, String workflowName, int size) {
        this.file = file;
        this.state = state;
        this.workflowName = workflowName;
        this.size = size;
    }
}

final class WfTemplate {
    public final String id;
    public final String name;
    public final String desc;
    public final String yaml;

    WfTemplate(String id, String name, String desc, String yaml) {
        this.id = id;
        this.name = name;
        this.desc = desc;
        this.yaml = yaml;
    }
}

final class WfValidation {
    public final boolean ok;
    public final List<String> errors;
    public final List<String> warnings;

    WfValidation(boolean ok, List<String> errors, List<String> warnings) {
        this.ok = ok;
        this.errors = errors;
        this.warnings = warnings;
    }
}

/* ----------------------------- Uptime Monitor ----------------------------- */

final class UptimeTarget {
    public final long id;
    public final String url;
    public final String label;
    public final int intervalMin;
    public final boolean active;
    public final Boolean up;         // null = belum dicek
    public final long lastTs;
    public final long lastMs;
    public final int lastStatus;
    public final String lastError;
    public final Integer uptime24;
    public final Integer uptime7;
    public final int checks;

    UptimeTarget(long id, String url, String label, int intervalMin, boolean active,
                 Boolean up, long lastTs, long lastMs, int lastStatus, String lastError,
                 Integer uptime24, Integer uptime7, int checks) {
        this.id = id;
        this.url = url;
        this.label = label;
        this.intervalMin = intervalMin;
        this.active = active;
        this.up = up;
        this.lastTs = lastTs;
        this.lastMs = lastMs;
        this.lastStatus = lastStatus;
        this.lastError = lastError;
        this.uptime24 = uptime24;
        this.uptime7 = uptime7;
        this.checks = checks;
    }
}

final class UptimeSample {
    public final long ts;
    public final boolean up;
    public final long ms;
    public final int status;

    UptimeSample(long ts, boolean up, long ms, int status) {
        this.ts = ts;
        this.up = up;
        this.ms = ms;
        this.status = status;
    }
}

/* ------------------------------ README Designer --------------------------- */

final class ReadmePlan {
    public final String markdown;
    public final String source;
    public final boolean aiUsed;

    ReadmePlan(String markdown, String source, boolean aiUsed) {
        this.markdown = markdown;
        this.source = source;
        this.aiUsed = aiUsed;
    }
}

/* --------------------------- Repository Templates ------------------------- */

final class RepoTemplate {
    public final long id;
    public final String name;
    public final String from;
    public final int files;
    public final long bytes;
    public final long ts;
    public final boolean hasReadme;
    public final boolean hasGitignore;
    public final boolean hasLicense;

    RepoTemplate(long id, String name, String from, int files, long bytes, long ts,
                 boolean hasReadme, boolean hasGitignore, boolean hasLicense) {
        this.id = id;
        this.name = name;
        this.from = from;
        this.files = files;
        this.bytes = bytes;
        this.ts = ts;
        this.hasReadme = hasReadme;
        this.hasGitignore = hasGitignore;
        this.hasLicense = hasLicense;
    }
}

final class ConfigTemplate {
    public final String id;
    public final String name;
    public final String path;

    ConfigTemplate(String id, String name, String path) {
        this.id = id;
        this.name = name;
        this.path = path;
    }
}

/* ------------------------------ Release Manager --------------------------- */

final class ReleaseAsset {
    public final long id;
    public final String name;
    public final long size;
    public final int downloads;

    ReleaseAsset(long id, String name, long size, int downloads) {
        this.id = id;
        this.name = name;
        this.size = size;
        this.downloads = downloads;
    }
}

final class Release {
    public final long id;
    public final String name;
    public final String tag;
    public final boolean draft;
    public final boolean prerelease;
    public final String author;
    public final String body;
    public final long publishedAt;
    public final String url;
    public final List<ReleaseAsset> assets;

    Release(long id, String name, String tag, boolean draft, boolean prerelease,
            String author, String body, long publishedAt, String url, List<ReleaseAsset> assets) {
        this.id = id;
        this.name = name;
        this.tag = tag;
        this.draft = draft;
        this.prerelease = prerelease;
        this.author = author;
        this.body = body;
        this.publishedAt = publishedAt;
        this.url = url;
        this.assets = assets;
    }
}

final class TagInfo {
    public final String name;
    public final String sha;

    TagInfo(String name, String sha) {
        this.name = name;
        this.sha = sha;
    }
}

final class Changelog {
    public final String base;
    public final String head;
    public final int count;
    public final String text;

    Changelog(String base, String head, int count, String text) {
        this.base = base;
        this.head = head;
        this.count = count;
        this.text = text;
    }
}
