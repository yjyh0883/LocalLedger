"use strict";

const fs = require("fs");
const path = require("path");

function empty() {
  process.stdout.write("{}");
}

function getBucket(steps) {
  if (steps >= 80) return "warn_80";
  if (steps >= 45) return "warn_45";
  return null;
}

function main() {
  const raw = fs.readFileSync(0, "utf8").replace(/^\uFEFF/, "");
  if (!raw || !raw.trim()) {
    empty();
    return;
  }

  const input = JSON.parse(raw);
  const steps = Number(input.initialNumSteps);
  if (!Number.isFinite(steps)) {
    empty();
    return;
  }

  const bucket = getBucket(steps);
  if (!bucket) {
    empty();
    return;
  }

  const conversationId = String(input.conversationId || "default");
  const artifactDir = input.artifactDirectoryPath ? String(input.artifactDirectoryPath) : "";
  let stateFile = "";
  let state = {};

  if (artifactDir) {
    const scratchDir = path.join(artifactDir, "scratch");
    fs.mkdirSync(scratchDir, { recursive: true });
    stateFile = path.join(scratchDir, ".hook_state.json");
    if (fs.existsSync(stateFile)) {
      try {
        state = JSON.parse(fs.readFileSync(stateFile, "utf8")) || {};
      } catch (_e) {
        state = {};
      }
    }
    const prevBuckets = Array.isArray(state[conversationId]) ? state[conversationId] : [];
    if (prevBuckets.includes(bucket)) {
      empty();
      return;
    }
    prevBuckets.push(bucket);
    state[conversationId] = prevBuckets;
    fs.writeFileSync(stateFile, JSON.stringify(state, null, 2), "utf8");
  }

  const message =
    bucket === "warn_80"
      ? `[KMP 会话健康提醒] 当前轨迹已达 ${steps} 步（高危阈值）。请立即收尾当前最小验证，避免继续大改文件；建议提示用户提交 Git Checkpoint 并新开会话或执行 /compact。`
      : `[KMP 会话健康提醒] 当前轨迹已达 ${steps} 步。请保持当前垂直切片收敛（单次编辑 ≤ 200 行，构建走 scripts/kmp-verify.ps1），验证通过后建议提交 Git 并适时新开会话或执行 /compact。`;

  process.stdout.write(
    JSON.stringify({
      injectSteps: [
        {
          systemMessage: {
            systemMessage: message,
          },
        },
      ],
    })
  );
}

try {
  main();
} catch (_err) {
  empty();
}
