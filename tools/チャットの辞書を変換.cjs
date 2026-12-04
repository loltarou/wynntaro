// 今のアドオン用のチャット辞書（翻訳口/public/chat_ja.json）を、wynntaro の訳ファイルの形に変える。
//   node tools/チャットの辞書を変換.cjs [chat_ja.json の場所] [glossary.json の場所]
//   → translations/ja_jp/chat.json（チャットの訳）と terms-glossary.json（用語表。{p} に入った名前を日本語にする）
//   → translations/ja_jp/version.json の SHA-256 と版番号も書き直す
//
// chat_ja.json の鍵は「ならした形」（空白を抜いて小文字にし、数字を #、名前を ¤ にしたもの）で、元の英文が残っていない。
// そこで鍵はその形のまま入れ（# → {~}、¤ → {p}）、mod の照合の 5 段目「詰めた形」で当てる。
// 訳の {1} {2} は {~1} {~2} に、<色の名前> のようなタグと {#} は外す。穴の数が合わない訳は入れない（数を出す）。
const fs = require("fs"), path = require("path"), crypto = require("crypto");

const here = __dirname;
const root = path.join(here, "..");
const outDir = path.join(root, "translations", "ja_jp");
const chatPath = process.argv[2] || path.join(root, "..", "..", "翻訳口", "public", "chat_ja.json");
const glossaryPath = process.argv[3] || path.join(root, "..", "..", "翻訳口", "src", "glossary.json");

const src = JSON.parse(fs.readFileSync(chatPath, "utf8"));

// ---- 鍵と訳を変える ----

/** ならした英文 → 鍵（# は数字の穴、¤ は名前の穴） */
function toKey(n) {
  return n.replace(/#/g, "{~}").replace(/¤/g, "{p}");
}

/** アドオンの訳 → wynntaro の訳 */
function toJa(ja) {
  return ja
    .replace(/<[^>]*>/g, "")          // <light_purple> などのタグ
    .replace(/\{#\}/g, "")            // アイコン（鍵からは消えている）
    .replace(/\{(\d+)\}/g, "{~$1}")   // 何番目の数字
    .trim();
}

/** mod の Template.checkTranslation と同じ確かめ（合わなければ理由） */
function check(key, ja) {
  const want = { "~": 0, p: 0 };
  for (const m of key.matchAll(/\{([~#up])(\d*)\}/g)) want[m[1]] = (want[m[1]] || 0) + 1;
  const got = { "~": 0, p: 0, u: 0, "#": 0 };
  for (const m of ja.matchAll(/\{([~#up])(\d*)\}/g)) {
    got[m[1]]++;
    if (m[2] && (Number(m[2]) < 1 || Number(m[2]) > (want[m[1]] || 0))) return "番号の穴が原文に無い";
  }
  if (got["~"] !== want["~"]) return "数字の穴の数が違う";
  if (got.p !== want.p) return "名前の穴の数が違う";
  if (got["#"] > 0 || got.u > 0) return "使えない穴がある";
  return null;
}

const entries = [];
const seen = new Set();
const dropped = {};
let skipped = 0;
function add(n, ja) {
  if (!n || !ja || n.length < 4) { skipped++; return; }
  if (/[{}]/.test(n)) { skipped++; return; }   // 鍵の中の波かっこは穴と見分けられない
  const key = toKey(n), j = toJa(ja);
  if (!j) { skipped++; return; }
  if (seen.has(key)) return;
  const bad = check(key, j);
  if (bad) { dropped[bad] = (dropped[bad] || 0) + 1; return; }
  seen.add(key);
  entries.push({ en: key, ja: j });
}
for (const [n, ja] of Object.entries(src.exact || {})) add(n, ja);
for (const [n, ja] of src.wild || []) add(n, ja);

const chat = {
  format: 1,
  note: "今のアドオンのチャット辞書（chat_ja.json）から変換。鍵は空白を抜いて小文字にした形で、mod の照合の「詰めた形」で当たる。英文は Wynncraft のもの。",
  entries,
};

// ---- 用語表（{p} の名前を日本語にする） ----
let terms = null;
if (fs.existsSync(glossaryPath)) {
  const g = JSON.parse(fs.readFileSync(glossaryPath, "utf8"));
  const out = [], tseen = new Set();
  for (const [en, ja] of g) {
    const e = String(en || "").trim(), j = String(ja || "").trim();
    if (!e || !j || tseen.has(e)) continue;
    tseen.add(e);
    out.push({ en: e, ja: j });
  }
  terms = { format: 1, note: "用語表（地名・人名など）。翻訳口/src/glossary.json から変換。", entries: out };
}

// ---- 書き出し ----
fs.mkdirSync(outDir, { recursive: true });
function write(name, obj) {
  // 1 件を 1 行に（差分が見やすく、ファイルも小さく）
  const head = Object.entries(obj).filter(([k]) => k !== "entries").map(([k, v]) => `${JSON.stringify(k)}: ${JSON.stringify(v)}`);
  const body = "{\n" + head.map(h => " " + h + ",\n").join("") + ' "entries": [\n'
    + obj.entries.map(e => "  " + JSON.stringify(e)).join(",\n") + "\n ]\n}\n";
  fs.writeFileSync(path.join(outDir, name), body);
  return body;
}
write("chat.json", chat);
if (terms) write("terms-glossary.json", terms);

// version.json: 置いてある訳ファイル全部の SHA-256 と、版番号（日付-その日の何回目）
const vPath = path.join(outDir, "version.json");
let old = {};
try { old = JSON.parse(fs.readFileSync(vPath, "utf8")); } catch { }
const files = {};
for (const f of fs.readdirSync(outDir).filter(f => f.endsWith(".json") && f !== "version.json" && !f.startsWith("_")).sort()) {
  files[f] = crypto.createHash("sha256").update(fs.readFileSync(path.join(outDir, f))).digest("hex");
}
const d = new Date();
const today = `${d.getFullYear()}.${String(d.getMonth() + 1).padStart(2, "0")}.${String(d.getDate()).padStart(2, "0")}`;
let n = 1;
const m = String(old.version || "").match(/^(\d{4}\.\d{2}\.\d{2})-(\d+)$/);
if (m && m[1] === today) n = Number(m[2]) + (JSON.stringify(old.files) === JSON.stringify(files) ? 0 : 1);
const version = { format: 1, version: `${today}-${n}`, files };
fs.writeFileSync(vPath, JSON.stringify(version, null, 2) + "\n");

console.log("チャットの訳", entries.length, "件（使わなかったもの: 短い・形が変", skipped, "件",
  Object.entries(dropped).map(([k, v]) => `${k} ${v} 件`).join("、") || "", "）");
if (terms) console.log("用語", terms.entries.length, "件");
console.log("version.json", version.version, Object.keys(files).length, "ファイル");
