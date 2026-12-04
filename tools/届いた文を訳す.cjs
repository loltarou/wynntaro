// 受け口（wynnja の D1 の v2_missing）に届いた「訳のなかった文」を、遊んでいる間に訳して足す道具。
//
//   node tools/届いた文を訳す.cjs 見る            … まだ訳していない文を tools/生訳/待ち.json に書き出す
//   node tools/届いた文を訳す.cjs 入れる 訳.json   … 訳を入れる
//   node tools/届いた文を訳す.cjs 版              … 訳ファイルを手で直したあと version.json だけ作り直す
//
// 訳.json の形: [{"hash": 待ち.json の hash, "ja": 訳}, {"hash": …, "skip": "訳さない理由"}]
// 入れるとき:
//   1. 穴（{~} {#} {u}）が合っているか確かめる（合わないものは入れずに知らせる）
//   2. translations/ja_jp/<場所>-live.json に足す（同じ英文は新しい訳で置き換える）、version.json を作り直す
//   3. 同じファイルをゲームの訳の場所（config/wynntaro/ja_jp）にも置く（mod が 3 秒以内に気づいて読み直す）
//   4. D1 の done を 1（訳した）・2（訳さない）にする
// D1 には cf CLI（翻訳口/d1.cjs）でつなぐ。プレイヤーのチャットは受け口に来ない（mod が送らない）。
const fs = require("fs"), path = require("path"), crypto = require("crypto");
const d1 = require(path.join(__dirname, "..", "..", "..", "翻訳口", "d1.cjs"));

const ROOT = path.join(__dirname, "..");
const OUT = path.join(ROOT, "translations", "ja_jp");
const GAME = "E:/ModrinthApp/profiles/Wynncraft/config/wynntaro/ja_jp";
const WORK = path.join(__dirname, "生訳");
const WAIT = path.join(WORK, "待ち.json");
fs.mkdirSync(WORK, { recursive: true });

const PLACES = new Set(["chat", "dialogue", "tooltip", "item_name", "gui", "notification", "world", "scoreboard",
  "bossbar", "title", "actionbar", "tracker", "waypoint"]);
const q = s => "'" + String(s).replace(/'/g, "''") + "'";

function look() {
  const [rows, count] = d1([
    { sql: "SELECT hash, place, text, quest, speaker, seen, first_seen FROM v2_missing WHERE done = 0 ORDER BY first_seen" },
    { sql: "SELECT done, COUNT(*) AS n FROM v2_missing GROUP BY done" },
  ]);
  fs.writeFileSync(WAIT, JSON.stringify(rows, null, 1) + "\n");
  console.log(`まだ訳していない文 ${rows.length} 件 → ${path.relative(ROOT, WAIT)}（内訳 ${JSON.stringify(count)}）`);
}

// 穴の数え方（mod の Template と同じ決まり: {~} は訳で {~1}… と番号を付けて全部、{#} は同じ数、{u} は少なくてよい）
function holesOk(en, ja) {
  const n = s => (en.match(s) || []).length;
  const nums = n(/\{~\}/g), icons = n(/\{#\}/g), users = n(/\{u\}/g);
  for (let i = 1; i <= nums; i++) if (!ja.includes(`{~${i}}`)) return `{~${i}} が無い`;
  if (/\{~\}/.test(ja) && nums > 0) return "訳に番号の無い {~} がある";
  const extra = (ja.match(/\{~(\d+)\}/g) || []).map(s => Number(s.slice(2, -1))).filter(k => k > nums);
  if (extra.length) return `原文に無い番号 {~${extra[0]}}`;
  if ((ja.match(/\{#\}/g) || []).length !== icons) return "{#} の数が違う";
  if ((ja.match(/\{u\}/g) || []).length > users) return "{u} が多い";
  return null;
}

function writeAtomic(file, text) {
  const tmp = file + ".tmp";
  fs.writeFileSync(tmp, text);
  fs.renameSync(tmp, file);
}

function rebuildVersion() {
  const vPath = path.join(OUT, "version.json");
  let old = {};
  try { old = JSON.parse(fs.readFileSync(vPath, "utf8")); } catch { }
  const files = {};
  for (const f of fs.readdirSync(OUT).filter(f => f.endsWith(".json") && f !== "version.json" && !f.startsWith("_")).sort()) {
    files[f] = crypto.createHash("sha256").update(fs.readFileSync(path.join(OUT, f))).digest("hex");
  }
  const d = new Date();
  const today = `${d.getFullYear()}.${String(d.getMonth() + 1).padStart(2, "0")}.${String(d.getDate()).padStart(2, "0")}`;
  let n = 1;
  const m = String(old.version || "").match(/^(\d{4}\.\d{2}\.\d{2})-(\d+)$/);
  if (m && m[1] === today) n = Number(m[2]) + (JSON.stringify(old.files) === JSON.stringify(files) ? 0 : 1);
  fs.writeFileSync(vPath, JSON.stringify({ format: 1, version: `${today}-${n}`, files }, null, 2) + "\n");
  return `${today}-${n}`;
}

function put(file) {
  const wait = new Map(JSON.parse(fs.readFileSync(WAIT, "utf8")).map(r => [r.hash, r]));
  const input = JSON.parse(fs.readFileSync(file, "utf8"));
  const byPlace = new Map(), done = [], skipped = [], bad = [];
  for (const it of input) {
    const r = wait.get(it.hash);
    if (!r) { bad.push(`${it.hash}: 待ち.json に無い`); continue; }
    if (it.skip) { skipped.push(r.hash); continue; }
    const ja = String(it.ja || "").trim();
    if (!ja) { bad.push(`${r.text}: 訳が空`); continue; }
    if (!PLACES.has(r.place)) { bad.push(`${r.text}: 知らない場所 ${r.place}`); continue; }
    const why = holesOk(r.text, ja);
    if (why) { bad.push(`${r.text}: ${why}`); continue; }
    if (!byPlace.has(r.place)) byPlace.set(r.place, []);
    byPlace.get(r.place).push({ en: r.text, ja });
    done.push(r.hash);
  }
  const changed = [];
  for (const [place, list] of byPlace) {
    const name = `${place}-live.json`, p = path.join(OUT, name);
    let cur = { format: 1, note: "遊んでいる間に受け口に届いた「訳のなかった文」を Claude が訳したもの（tools/届いた文を訳す.cjs）", entries: [] };
    try { cur = JSON.parse(fs.readFileSync(p, "utf8")); } catch { }
    const map = new Map(cur.entries.map(e => [e.en, e.ja]));
    for (const e of list) map.set(e.en, e.ja);
    cur.entries = [...map].map(([en, ja]) => ({ en, ja }));
    const text = '{\n "format": 1,\n "note": ' + JSON.stringify(cur.note) + ',\n "entries": [\n' +
      cur.entries.map(e => "  " + JSON.stringify(e)).join(",\n") + "\n ]\n}\n";
    writeAtomic(p, text);
    changed.push(name);
  }
  const version = changed.length ? rebuildVersion() : null;
  // ゲームの訳の場所へ（ゲームが入っていなければ飛ばす）
  if (changed.length && fs.existsSync(GAME)) {
    for (const name of changed) writeAtomic(path.join(GAME, name), fs.readFileSync(path.join(OUT, name)));
  }
  const sql = [];
  if (done.length) sql.push({ sql: `UPDATE v2_missing SET done = 1 WHERE hash IN (${done.map(q).join(",")})` });
  if (skipped.length) sql.push({ sql: `UPDATE v2_missing SET done = 2 WHERE hash IN (${skipped.map(q).join(",")})` });
  if (sql.length) d1(sql);
  console.log(`訳を入れた ${done.length} 件・訳さない ${skipped.length} 件・入れられなかった ${bad.length} 件` +
    (changed.length ? `（${changed.join("、")}、version ${version}、ゲームにも置いた）` : ""));
  for (const b of bad) console.log("  入れられなかった: " + b);
}

const [cmd, arg] = process.argv.slice(2);
if (cmd === "見る") look();
else if (cmd === "入れる" && arg) put(arg);
else if (cmd === "版") console.log("version " + rebuildVersion());
else console.log("使い方: node tools/届いた文を訳す.cjs 見る | 入れる 訳.json");
