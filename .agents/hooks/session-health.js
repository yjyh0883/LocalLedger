"use strict";

const fs = require("fs");
const path = require("path");

const MID_STEPS = 30;
const HIGH_STEPS = 55;
const MID_TRANSCRIPT_KB = 180;
const HIGH_TRANSCRIPT_KB = 350;

function empty() {
  process.stdout.write("{}");
}

function getTranscriptKB(transcriptPath) {
  if (!transcriptPath) return 0;
  try {
    if (fs.existsSync(transcriptPath)) {
      const bytes = fs.statSync(transcriptPath).size;
      return Math.round(bytes / 1024);
    }
  } catch (_e) {
    return 0;
  }
  return 0;
}

function getBucket(steps, transcriptKB) {
  if (steps >= HIGH_STEPS || transcriptKB >= HIGH_TRANSCRIPT_KB) return "warn_high";
  if (steps >= MID_STEPS || transcriptKB >= MID_TRANSCRIPT_KB) return "warn_mid";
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

  const transcriptKB = getTranscriptKB(input.transcriptPath);
  const bucket = getBucket(steps, transcriptKB);
  if (!bucket) {
    empty();
    return;
  }

  const conversationId = String(input.conversationId || "default");
  const artifactDir = input.artifactDirectoryPath ? String(input.artifactDirectoryPath) : "";
  if (artifactDir) {
    const scratchDir = path.join(artifactDir, "scratch");
    fs.mkdirSync(scratchDir, { recursive: true });
    const stateFile = path.join(scratchDir, ".hook_state.json");
    let state = {};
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

  const statsLabel = `${steps} 步 / 轨迹约 ${transcriptKB} KB`;
  const message =
    bucket === "warn_high"
      ? `[KMP 会话健康提醒] 当前会话已达 ${statsLabel}（高危阈值 ${HIGH_STEPS} 步 / ${HIGH_TRANSCRIPT_KB} KB）。请立即停止扩张新文件，仅做最小收尾验证并交付进度，提示用户提交 Git Checkpoint 后执行 /compact 或新开会话。`
      : `[KMP 会话健康提醒] 当前会话已达 ${statsLabel}（收敛阈值 ${MID_STEPS} 步 / ${MID_TRANSCRIPT_KB} KB）。请只做当前切片的串行收尾与验证（单轮最多 1 次写入 ≤ 200 行），不再新增无关文件。`;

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
