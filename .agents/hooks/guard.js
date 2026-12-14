"use strict";

const fs = require("fs");

const MAX_WRITE_LINES = 220;
const MAX_WRITE_BYTES = 11000;
const MAX_READ_SPAN = 150;
const SMALL_LOG_LINES = 120;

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

function countLines(text) {
  if (!text) return 0;
  return String(text).split(/\r?\n/).length;
}

function hasValidRange(args) {
  const start = Number(pick(args, ["StartLine", "startLine"]));
  const end = Number(pick(args, ["EndLine", "endLine"]));
  return (
    Number.isFinite(start) &&
    Number.isFinite(end) &&
    start >= 1 &&
    end >= start &&
    end - start <= MAX_READ_SPAN
  );
}

function checkRunCommand(args) {
  const cmd = String(pick(args, ["CommandLine", "commandLine", "command"]) || "");
  const lowerCmd = cmd.toLowerCase();
  if (lowerCmd.includes("gradlew") && !lowerCmd.includes("kmp-verify.ps1")) {
    const isHarmlessMgmt =
      /gradlew(?:\.bat)?\s+(?:--stop|--status|--version|--refresh-dependencies|-v)\b/i.test(cmd);
    const hasRedirect = /(?:>|out-file)/i.test(cmd);
    if (!isHarmlessMgmt && !hasRedirect) {
      return "请改用 scripts/kmp-verify.ps1（如 powershell -ExecutionPolicy Bypass -File scripts/kmp-verify.ps1 -Mode fast|ui|android|full）执行构建与测试，避免多目标 Gradle 日志撑爆上下文。";
    }
  }
  const hasDumpCmd = /(?:^|[;|&\s])(?:get-content|cat|type)\b/i.test(cmd);
  const hitsHighNoise = /(?:localledger\.html|shared[\\/]schemas)/i.test(cmd);
  const hasSliceFlag = /(?:-(?:totalcount|first|last|tail|head)\b|select-object)/i.test(cmd);
  if (hasDumpCmd && hitsHighNoise && !hasSliceFlag) {
    return "禁止在终端全量打印 localledger.html 或 shared/schemas；请加 -TotalCount / -First / Select-Object 限定行数。";
  }
  return null;
}

function checkReadFile(args) {
  const rawPath = String(pick(args, ["Path", "AbsolutePath", "TargetFile", "path"]) || "");
  const filePath = toPosixLower(rawPath);

  if (/(?:^|\/)\.(?:gradle|kotlin)\//.test(filePath)) {
    return "禁止读取 .gradle/ 或 .kotlin/ 构建缓存目录，避免高噪文件污染上下文。";
  }

  if (/(?:^|\/)build\//.test(filePath)) {
    const isVerifyLog = /(?:^|\/)build\/logs\/[^/]+\.log$/.test(filePath);
    if (!isVerifyLog) {
      return "禁止读取 build/ 构建产物或报告文件；请直接查看 scripts/kmp-verify.ps1 输出摘要。";
    }
    if (!hasValidRange(args)) {
      let smallEnough = false;
      try {
        if (rawPath && fs.existsSync(rawPath)) {
          smallEnough = countLines(fs.readFileSync(rawPath, "utf8")) <= SMALL_LOG_LINES;
        }
      } catch (_e) {
        smallEnough = false;
      }
      if (!smallEnough) {
        return `构建日志超过 ${SMALL_LOG_LINES} 行或未指定局部范围；请传 StartLine/EndLine（跨度 ≤ ${MAX_READ_SPAN} 行）分段读取。`;
      }
    }
    return null;
  }

  const isHighNoise =
    /(?:^|\/)localledger\.html$/.test(filePath) ||
    /(?:^|\/)shared\/schemas\/[^/]+\/.*\.json$/.test(filePath);
  if (isHighNoise && !hasValidRange(args)) {
    return `禁止全量读取 localledger.html 或 Room schema JSON；请指定不超过 ${MAX_READ_SPAN} 行的 StartLine/EndLine 局部范围。`;
  }
  return null;
}

function checkWriteSize(text, label) {
  const str = String(text || "");
  const lines = countLines(str);
  const bytes = Buffer.byteLength(str, "utf8");
  if (lines > MAX_WRITE_LINES || bytes > MAX_WRITE_BYTES) {
    return `单次${label}过大（${lines} 行 / ${bytes} 字节，拦截阈值 ${MAX_WRITE_LINES} 行 / ${MAX_WRITE_BYTES} 字节），易触发生成截断或重试耗尽。请先写 ≤ 150 行骨架再分次增量编辑。`;
  }
  return null;
}

function collectEditText(args) {
  const direct = pick(args, ["Replacement", "ReplacementContent", "replacement"]);
  if (direct !== undefined) return String(direct);
  const list = pick(args, ["Edits", "ReplacementChunks", "edits"]);
  if (Array.isArray(list)) {
    return list
      .map((item) => String(pick(item, ["Replacement", "ReplacementContent", "replacement"]) || ""))
      .join("\n");
  }
  return "";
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

  let denyReason = null;
  if (toolName === "run_command") {
    denyReason = checkRunCommand(args);
  } else if (toolName === "read_file" || toolName === "view_file") {
    denyReason = checkReadFile(args);
  } else if (toolName === "write_file" || toolName === "write_to_file") {
    denyReason = checkWriteSize(pick(args, ["Content", "CodeContent", "content"]) || "", "写入");
  } else if (
    toolName === "edit_file" ||
    toolName === "replace_file_content" ||
    toolName === "multi_replace_file_content"
  ) {
    denyReason = checkWriteSize(collectEditText(args), "编辑替换");
  }

  if (denyReason) deny(denyReason);
  else allow();
}

try {
  main();
} catch (_err) {
  allow();
}
