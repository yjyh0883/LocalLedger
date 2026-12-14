"use strict";

const fs = require("fs");

function allow() {
  process.stdout.write(JSON.stringify({ decision: "allow" }));
}

function deny(reason) {
  process.stdout.write(JSON.stringify({ decision: "deny", reason }));
}

function pick(obj, keys) {
  if (!obj || typeof obj !== "object") return undefined;
  for (const k of keys) {
    if (obj[k] !== undefined && obj[k] !== null) return obj[k];
  }
  return undefined;
}

function toPosixLower(p) {
  return String(p || "").replace(/\\/g, "/").toLowerCase();
}

function main() {
  const raw = fs.readFileSync(0, "utf8").replace(/^\uFEFF/, "");
  if (!raw || !raw.trim()) {
    allow();
    return;
  }

  const input = JSON.parse(raw);
  const toolCall = input.toolCall || {};
  const toolName = String(toolCall.name || "").toLowerCase();
  const args = toolCall.args || {};

  // 1. Guard raw gradlew commands that flood context with multi-target logs
  if (toolName === "run_command") {
    const cmd = String(pick(args, ["CommandLine", "commandLine", "command"]) || "");
    const lowerCmd = cmd.toLowerCase();
    if (lowerCmd.includes("gradlew") && !lowerCmd.includes("kmp-verify.ps1")) {
      const isHarmlessMgmt =
        /gradlew(?:\.bat)?\s+(?:--stop|--status|--version|--refresh-dependencies|-v)\b/i.test(cmd);
      const hasRedirect = /(?:>|out-file)/i.test(cmd);
      if (!isHarmlessMgmt && !hasRedirect) {
        deny(
          "请改用 scripts/kmp-verify.ps1（如 powershell -ExecutionPolicy Bypass -File scripts/kmp-verify.ps1 -Mode fast|ui|android|full）执行构建与测试，避免多目标 Gradle 日志撑爆上下文。"
        );
        return;
      }
    }
    allow();
    return;
  }

  // 2. Guard full reads of high-noise static files
  if (toolName === "read_file" || toolName === "view_file") {
    const filePath = toPosixLower(
      pick(args, ["Path", "AbsolutePath", "TargetFile", "path"])
    );
    const isHighNoise =
      /(?:^|\/)localledger\.html$/.test(filePath) ||
      /\/shared\/schemas\/[^/]+\/.*\.json$/.test(filePath);

    if (isHighNoise) {
      const start = Number(pick(args, ["StartLine", "startLine"]));
      const end = Number(pick(args, ["EndLine", "endLine"]));
      const validRange =
        Number.isFinite(start) &&
        Number.isFinite(end) &&
        start >= 1 &&
        end >= start &&
        end - start <= 150;
      if (!validRange) {
        deny(
          "禁止全量读取 localledger.html 或 Room schema JSON；请指定不超过 150 行的 StartLine/EndLine 局部范围，或先用搜索定位行号。"
        );
        return;
      }
    }
    allow();
    return;
  }

  // 3. Guard oversized single Kotlin file writes that trigger generation truncation
  if (toolName === "write_file" || toolName === "write_to_file") {
    const filePath = toPosixLower(
      pick(args, ["Path", "TargetFile", "AbsolutePath", "path"])
    );
    if (filePath.endsWith(".kt")) {
      const content = String(pick(args, ["Content", "CodeContent", "content"]) || "");
      const lineCount = content === "" ? 0 : content.split(/\r?\n/).length;
      const byteCount = Buffer.byteLength(content, "utf8");
      if (lineCount > 380 || byteCount > 18000) {
        deny(
          `单次写入 Kotlin 文件过大（${lineCount} 行 / ${byteCount} 字节，上限 380 行 / 18000 字节），易触发生成截断或重试耗尽。请按职责拆分为多个小文件（≤ 300 行）或先写骨架再增量编辑。`
        );
        return;
      }
    }
    allow();
    return;
  }

  allow();
}

try {
  main();
} catch (_err) {
  allow();
}
