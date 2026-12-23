package com.udun.github;

import java.util.List;

/**
 * Model data fitur v2.13 (server) / v1.33 (app): AI Code Reviewer,
 * Project Health Monitor, Security Center, dan Workflow Automation.
 * (Model lama ada di Models.java & ModelsPlus.java.)
 */

/* --------------------------- AI Code Reviewer ----------------------------- */

/** Satu temuan review: bug / potensi error / keamanan / gaya kode. */
final class ReviewFinding {
    public final String path;
    public final int line;          // 0 = tidak yakin barisnya
    public final String severity;   // tinggi | sedang | rendah
    public final String rule;
    public final String title;
    public final String message;
    public final String suggestion;
    public final String snippet;
    public final String source;     // statis | ai

    ReviewFinding(String path, int line, String severity, String rule, String title,
                  String message, String suggestion, String snippet, String source) {
        this.path = path;
        this.line = line;
        this.severity = severity;
        this.rule = rule;
        this.title = title;
        this.message = message;
        this.suggestion = suggestion;
        this.snippet = snippet;
        this.source = source;
    }
}

/** Hasil review 1 kumpulan file. */
final class ReviewResult {
    public final List<ReviewFinding> findings;
    public final String summary;
    public final String verdict;   // AMAN | ADA MASALAH | BERISIKO | ...
    public final int tinggi;
    public final int sedang;
    public final int rendah;
    public final boolean aiUsed;

    ReviewResult(List<ReviewFinding> findings, String summary, String verdict,
                 int tinggi, int sedang, int rendah, boolean aiUsed) {
        this.findings = findings;
        this.summary = summary;
        this.verdict = verdict;
        this.tinggi = tinggi;
        this.sedang = sedang;
        this.rendah = rendah;
        this.aiUsed = aiUsed;
    }
}

/* ------------------------- Project Health Monitor -------------------------- */

final class HealthServer {
    public final String version;
    public final String node;
    public final String uptimeHuman;
    public final int memPct;
    public final int sessions;
    public final int online;
    public final int runningJobs;
    public final int score;
    public final String status;

    HealthServer(String version, String node, String uptimeHuman, int memPct,
                 int sessions, int online, int runningJobs, int score, String status) {
        this.version = version;
        this.node = node;
        this.uptimeHuman = uptimeHuman;
        this.memPct = memPct;
        this.sessions = sessions;
        this.online = online;
        this.runningJobs = runningJobs;
        this.score = score;
        this.status = status;
    }
}

final class HealthGithub {
    public final Integer latencyMs;
    public final Integer remaining;
    public final Integer limit;
    public final String status;
    public final String error;

    HealthGithub(Integer latencyMs, Integer remaining, Integer limit, String status, String error) {
        this.latencyMs = latencyMs;
        this.remaining = remaining;
        this.limit = limit;
        this.status = status;
        this.error = error;
    }
}

final class HealthVercel {
    public final boolean connected;
    public final Integer projects;
    public final List<String> failing;

    HealthVercel(boolean connected, Integer projects, List<String> failing) {
        this.connected = connected;
        this.projects = projects;
        this.failing = failing;
    }
}

/** Ringkasan kesehatan 1 repo (build, deployment, aktivitas, webhook). */
final class HealthRepo {
    public final String repo;
    public final String branch;
    public final int lastPushDays;      // -1 = tidak diketahui
    public final Integer issuesOpen;
    public final Integer prsOpen;
    public final int pass;
    public final int fail;
    public final int running;
    public final String lastStatus;     // status/conclusion run terakhir
    public final String deployProject;  // kosong = tidak tersambung / ga ketemu
    public final String deployState;
    public final boolean webhookOn;
    public final int score;
    public final List<String> problems;

    HealthRepo(String repo, String branch, int lastPushDays, Integer issuesOpen, Integer prsOpen,
               int pass, int fail, int running, String lastStatus, String deployProject,
               String deployState, boolean webhookOn, int score, List<String> problems) {
        this.repo = repo;
        this.branch = branch;
        this.lastPushDays = lastPushDays;
        this.issuesOpen = issuesOpen;
        this.prsOpen = prsOpen;
        this.pass = pass;
        this.fail = fail;
        this.running = running;
        this.lastStatus = lastStatus;
        this.deployProject = deployProject;
        this.deployState = deployState;
        this.webhookOn = webhookOn;
        this.score = score;
        this.problems = problems;
    }
}

/** Laporan lengkap /api/health/overview. */
final class HealthOverview {
    public final int score;
    public final String label;
    public final HealthServer server;
    public final HealthGithub github;
    public final HealthVercel vercel;
    public final List<HealthRepo> repos;
    public final List<String> priorities;

    HealthOverview(int score, String label, HealthServer server, HealthGithub github,
                   HealthVercel vercel, List<HealthRepo> repos, List<String> priorities) {
        this.score = score;
        this.label = label;
        this.server = server;
        this.github = github;
        this.vercel = vercel;
        this.repos = repos;
        this.priorities = priorities;
    }
}

/* ------------------------------ Security Center ---------------------------- */

final class TokenAudit {
    public final String user;
    public final String tokenType;      // classic | fine-grained
    public final List<String> scopes;
    public final String risk;           // rendah | sedang | tinggi
    public final List<String> recommendations;
    public final boolean twoFactor;

    TokenAudit(String user, String tokenType, List<String> scopes, String risk,
               List<String> recommendations, boolean twoFactor) {
        this.user = user;
        this.tokenType = tokenType;
        this.scopes = scopes;
        this.risk = risk;
        this.recommendations = recommendations;
        this.twoFactor = twoFactor;
    }
}

final class SecEvent {
    public final String text;
    public final String repo;
    public final long ts;
    public final boolean publik;

    SecEvent(String text, String repo, long ts, boolean publik) {
        this.text = text;
        this.repo = repo;
        this.ts = ts;
        this.publik = publik;
    }
}

/** Satu hasil cek konfigurasi server. level: pass | warn | info */
final class SecCheck {
    public final String area;
    public final String level;
    public final String title;
    public final String detail;
    public final String fix;

    SecCheck(String area, String level, String title, String detail, String fix) {
        this.area = area;
        this.level = level;
        this.title = title;
        this.detail = detail;
        this.fix = fix;
    }
}

/** Satu dugaan secret yang ketemu di repo. */
final class SecretFinding {
    public final String path;
    public final int line;
    public final String severity;
    public final String label;
    public final String rule;
    public final String snippet;

    SecretFinding(String path, int line, String severity, String label, String rule, String snippet) {
        this.path = path;
        this.line = line;
        this.severity = severity;
        this.label = label;
        this.rule = rule;
        this.snippet = snippet;
    }
}

/** Jawaban lengkap /api/security/audit. */
final class SecurityAudit {
    public final TokenAudit token;
    public final List<SecEvent> activity;
    public final List<SecCheck> checks;

    SecurityAudit(TokenAudit token, List<SecEvent> activity, List<SecCheck> checks) {
        this.token = token;
        this.activity = activity;
        this.checks = checks;
    }
}

/* ---------------------------- Workflow Automation --------------------------- */

final class AutoSchedule {
    public final String id;
    public final String name;
    public final String workflow;
    public final String branch;
    public final int intervalMin;
    public final long lastRunAt;
    public final String lastStatus;
    public final long nextRunAt;
    public final boolean enabled;

    AutoSchedule(String id, String name, String workflow, String branch, int intervalMin,
                 long lastRunAt, String lastStatus, long nextRunAt, boolean enabled) {
        this.id = id;
        this.name = name;
        this.workflow = workflow;
        this.branch = branch;
        this.intervalMin = intervalMin;
        this.lastRunAt = lastRunAt;
        this.lastStatus = lastStatus;
        this.nextRunAt = nextRunAt;
        this.enabled = enabled;
    }
}

final class AutoSettings {
    public final boolean autoDeployOn;
    public final String autoDeployProject;
    public final boolean autoBuildOn;
    public final String autoBuildWorkflow;
    public final String autoBuildBranch;
    public final boolean notifyFail;
    public final List<AutoSchedule> schedules;

    AutoSettings(boolean autoDeployOn, String autoDeployProject, boolean autoBuildOn,
                 String autoBuildWorkflow, String autoBuildBranch, boolean notifyFail,
                 List<AutoSchedule> schedules) {
        this.autoDeployOn = autoDeployOn;
        this.autoDeployProject = autoDeployProject;
        this.autoBuildOn = autoBuildOn;
        this.autoBuildWorkflow = autoBuildWorkflow;
        this.autoBuildBranch = autoBuildBranch;
        this.notifyFail = notifyFail;
        this.schedules = schedules;
    }
}

/** Jawaban GET /api/repos/:owner/:name/automation. */
final class AutomationInfo {
    public final String repo;
    public final AutoSettings settings;   // null = belum pernah di-set
    public final List<Workflow> workflows;
    public final List<String> vercelProjects;
    public final boolean vercelConnected;

    AutomationInfo(String repo, AutoSettings settings, List<Workflow> workflows,
                   List<String> vercelProjects, boolean vercelConnected) {
        this.repo = repo;
        this.settings = settings;
        this.workflows = workflows;
        this.vercelProjects = vercelProjects;
        this.vercelConnected = vercelConnected;
    }
}
