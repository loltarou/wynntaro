// 固有名詞（人名・地名・種族・NPC の名前など）の表 translations/ja_jp/terms-names.json を作る。
//   node tools/固有名詞の表を作る.cjs
// 設定「固有名詞の出し方」（日本語 / 原文 / 併記）で、訳の中のこの名前に原文を添えたり、原文に戻したりするのに使う。
// 元は 用語表.csv（分類,英語,日本語,メモ）。残すもの:
//   - 分類が 地名・人名・モンスター・種族、または 名前（メモがクエスト「…」かコンテンツブックの名前）
//   - 日本語に音を写したカタカナがある（「領主」のような意味の訳は外す）
//   - 1 語の名前は、訳ファイルの英文で小文字で出るほうが多い普通の単語なら外す（Light・Stone など）
// 名前の形の訳（「グラベル（偽者の言い間違い…）」のような説明付き）は、括弧の前までを使う。
const fs = require("fs"), path = require("path");
const ROOT = path.join(__dirname, "..");
const OUT = path.join(ROOT, "translations", "ja_jp");
const CSV = path.join(ROOT, "..", "..", "用語表.csv");

function csv(file) {
  const s = fs.readFileSync(file, "utf8").replace(/^﻿/, "");
  const rows = []; let row = [], cur = "", q = false;
  for (let i = 0; i < s.length; i++) {
    const c = s[i];
    if (q) { if (c === '"') { if (s[i + 1] === '"') { cur += '"'; i++; } else q = false; } else cur += c; }
    else if (c === '"') q = true;
    else if (c === ",") { row.push(cur); cur = ""; }
    else if (c === "\n") { row.push(cur.replace(/\r$/, "")); rows.push(row); row = []; cur = ""; }
    else cur += c;
  }
  if (cur || row.length) { row.push(cur); rows.push(row); }
  return rows;
}

// 訳ファイルの英文（大文字・小文字と空白の残っているもの）で、語ごとに「小文字で出た数」と「文の途中で大文字で出た数」を数える
const lower = new Map(), upper = new Map();
const count = (m, w) => m.set(w, (m.get(w) || 0) + 1);
for (const f of fs.readdirSync(OUT)) {
  if (!f.endsWith(".json") || f.startsWith("terms") || f.startsWith("lang") || f === "version.json") continue;
  const j = JSON.parse(fs.readFileSync(path.join(OUT, f), "utf8"));
  const list = Array.isArray(j.entries) ? j.entries : [];
  for (const e of list) {
    const en = typeof e.en === "string" ? e.en : "";
    if (!/[A-Z]/.test(en) || !/ /.test(en)) continue;   // ならした形（小文字・空白なし）の英文は数えない
    for (const m of en.matchAll(/\b[a-z][a-z']+\b/g)) count(lower, m[0]);
    for (const m of en.matchAll(/(?<=[a-z,] )([A-Z][a-z']+)\b/g)) count(upper, m[1].toLowerCase());
  }
}
// クエストの会話の英文（Wynncraft の英文。手元にあれば。src の英文だけを使い、訳は読まない）
const QUEST_EN = path.join(ROOT, "..", "..", "作業", "wynnchayuan_ja", "quest-dialogue.json");
if (fs.existsSync(QUEST_EN)) {
  for (const e of Object.values(JSON.parse(fs.readFileSync(QUEST_EN, "utf8")).entries || {})) {
    const en = e && typeof e.src === "string" ? e.src : "";
    for (const m of en.matchAll(/\b[a-z][a-z']+\b/g)) count(lower, m[0]);
    for (const m of en.matchAll(/(?<=[a-z,] )([A-Z][a-z']+)\b/g)) count(upper, m[1].toLowerCase());
  }
}
const common = w => { const l = lower.get(w) || 0, u = upper.get(w) || 0; return l >= 2 && l > u; };

const CATS = new Set(["地名", "人名", "モンスター・種族", "名前"]);
const seen = new Map();
let dropped = 0;
for (const [cat, en0, ja0, memo] of csv(CSV).slice(1)) {
  const en = (en0 || "").trim();
  const ja = (ja0 || "").replace(/（.*$/, "").trim();
  if (!CATS.has(cat) || !en || !ja || !/^[A-Z]/.test(en)) continue;
  if (cat === "名前" && !/^クエスト「|コンテンツブックの名前/.test(memo || "")) continue;
  if (!/[ァ-ヺ]{2,}/.test(ja) || /[{}]/.test(en + ja)) continue;
  if (!/\s/.test(en) && common(en.toLowerCase())) { dropped++; continue; }
  if (!seen.has(en)) seen.set(en, ja);
}
const entries = [...seen].map(([en, ja]) => ({ en, ja }));
fs.writeFileSync(path.join(OUT, "terms-names.json"), JSON.stringify({
  format: 1,
  note: "固有名詞（人名・地名など）。tools/固有名詞の表を作る.cjs が 用語表.csv から作る。設定「固有名詞の出し方」で使う。",
  entries,
}, null, 1) + "\n");
console.log(`固有名詞 ${entries.length} 件（普通の単語として外した ${dropped} 件）`);
