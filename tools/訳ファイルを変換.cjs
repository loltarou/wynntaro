// 今ある訳を、wynntaro の訳ファイル（translations/ja_jp/）の形に変える（段 3・4・5 の分）。
//   node tools/訳ファイルを変換.cjs
//
// 読むもの（場所は下の SRC。引数では変えない）:
//   翻訳口/public/ja_jp.json      … Wynnscribe の形の訳（アイテムの説明・名前・部品）
//   翻訳口/public/wynntils_ja.json … Wynntils のガイド・コンテンツブックの辞書（exact と patterns）
//   用語表.csv・翻訳口/src/glossary.json … 用語
//   リソースパック/…/assets/wynntils/lang/ja_jp.json … Wynntils 自体の言葉
//   翻訳口/public/dialogue_ja.json … NPC の会話（話し手・ならした英文・訳・クエスト。クエストの中は会話の順）
// 書くもの（translations/ja_jp/）:
//   tooltip.json・item_name.json・gui.json・dialogue.json・terms-glossary.json・terms-table.json・lang-wynntils.json・version.json
//   段 5 の場所: world.json・scoreboard.json・bossbar.json・title.json・actionbar.json・tracker.json
//     （Wynnscribe の分類の種類で振り分ける。手で足した行は残し、Wynnscribe から来た行だけ入れ替える）
//   tools/クエスト名の一覧.tsv（クエスト名の英語と今の訳。直すのは人と Claude の仕事なので、ここでは直さない）
//
// Wynnscribe の形からの変え方:
//   - <white> </font> などの書式の印は外す（色は mod が元の行から写す）
//   - 何行かの文は 1 行につなぐ（英語は空白で、日本語はそのまま）。mod が元の幅で折り直す
//   - {re:(\d…)} の穴は {~}（数字）、そのほかの穴は {p}（何でも）。書式の印の中の穴は捨てる
//   - {in:#…}（ほかの分類の言葉を入れる穴）は、その分類の言葉を全部入れた形に広げる
//   - アイコン（私用領域の文字）は外す（mod の照合の「詰めた形」で当たる）
//   - Wynnscribe のクエストの会話の分類は使わない（会話は dialogue_ja.json から作る）
//
// 会話（dialogue.json）の変え方:
//   - 英文は受け口でならした形（空白なし・小文字・数字は #・名前は ¤）しか残っていないので、その形のまま鍵にする。
//     # は {~}、¤ は {p} にする。mod は話し手＋書き出しの前方一致で当て（会話の枠）、まるごとの文は照合の「詰めた形」で当たる
//   - 訳の {#}（アイコンの印）は外す。{1} {2} は {~1} {~2} に。そのほかの {…}（wiki の書き方の残り）がある訳は使わない
//   - チャットの形（[1/5] 話し手: …）の行は会話の枠には出ないので入れない
const fs = require("fs"), path = require("path"), crypto = require("crypto");

const root = path.join(__dirname, "..");
const outDir = path.join(root, "translations", "ja_jp");
const work = path.join(root, "..", "..");
const SRC = {
  wynnscribe: path.join(work, "翻訳口", "public", "ja_jp.json"),
  wynntils: path.join(work, "翻訳口", "public", "wynntils_ja.json"),
  glossary: path.join(work, "翻訳口", "src", "glossary.json"),
  table: path.join(work, "用語表.csv"),
  lang: path.join(work, "リソースパック", "Wynncraft日本語訳", "assets", "wynntils", "lang", "ja_jp.json"),
  dialogue: path.join(work, "翻訳口", "public", "dialogue_ja.json"),
};

const read = p => JSON.parse(fs.readFileSync(p, "utf8").replace(/^﻿/, ""));
const PUA = /[-]|[\uDB80-\uDBFF][\uDC00-\uDFFF]/g;
const HOLE = /\{([~#up])(\d*)\}/g;
const report = [];

/** mod の Template.checkTranslation と同じ確かめ（合わなければ理由） */
function check(key, ja) {
  const want = { "~": 0, "#": 0, u: 0, p: 0 }, got = { "~": 0, "#": 0, u: 0, p: 0 };
  for (const m of key.matchAll(HOLE)) want[m[1]]++;
  for (const m of ja.matchAll(HOLE)) {
    got[m[1]]++;
    if (m[2] && (Number(m[2]) < 1 || Number(m[2]) > want[m[1]])) return "番号の穴が原文に無い";
  }
  for (const k of ["~", "#", "p"]) if (got[k] !== want[k]) return "穴の数が違う";
  if (got.u > want.u) return "名前の穴が多い";
  return null;
}

/** 名前と訳の組を表にためる（同じ原文はあとのものが勝つ）。捨てた理由は数える */
class Table {
  constructor(name) { this.name = name; this.map = new Map(); this.dropped = {}; }
  drop(why) { this.dropped[why] = (this.dropped[why] || 0) + 1; }
  add(en, ja, note) {
    en = String(en || "").replace(/\s+/g, " ").trim();
    ja = String(ja || "").trim();
    if (!en || !ja) return this.drop("空");
    if (!/[A-Za-z]{2,}/.test(en)) return this.drop("英字が無い");
    if (en === ja) return this.drop("訳が原文と同じ");
    const bad = check(en, ja);
    if (bad) return this.drop(bad);
    const e = { en, ja };
    if (note) e.note = note;
    this.map.set(en, e);
  }
  entries() { return [...this.map.values()]; }
}

// ---- 1. Wynnscribe の形（アイテムの説明・名前・部品） ----

const ws = read(SRC.wynnscribe);
const tooltip = new Table("tooltip"), itemName = new Table("item_name");
const isQuest = c => /#wynnscribe\.dialog/.test(JSON.stringify(c.properties || {}));
const filterValues = c => {
  const out = [];
  (function walk(f) {
    if (!f) return;
    if (f.type === "comparison" && f.value) out.push(f.value);
    (f.conditions || []).forEach(walk);
  })(c.properties && c.properties.filter);
  return out;
};
// {in:#分類} で使う分類（その分類の言葉 → 訳）
const parts = {};
for (const c of ws.categories) {
  if (isQuest(c)) continue;
  for (const v of filterValues(c)) {
    if (!/^#wynnscribe\.(damages|stats|speeds|status|gear\.names|item\.gathering-list|item\.crafting-list)$/.test(v)) continue;
    parts[v] = parts[v] || [];
    for (const s of c.sources) if (s.best && s.best.text && !/[{<]/.test(s.text)) parts[v].push([s.text, s.best.text]);
  }
}

const stripTags = s => s.replace(/<[^<>\n]*>/g, "");
const cjk = ch => /[　-鿿＀-￯]/.test(ch || "");
/** 何行かを 1 行に。日本語どうしの境目は詰め、それ以外は空白 1 つ */
function joinLines(s) {
  const lines = s.split("\n").map(l => l.trim()).filter(Boolean);
  let out = "";
  for (const l of lines) {
    if (!out) out = l;
    else out += (cjk(out[out.length - 1]) && cjk(l[0]) ? "" : " ") + l;
  }
  return out;
}

/** 照合の形の中の、取り出す穴（{re:( … )}）を順に並べる */
function captureGroups(matcher) {
  const out = [];
  if (!matcher) return out;
  for (const m of matcher.matchAll(/\{re:(.*?)\}(?=[^}]|$)/g)) {
    const inner = m[1];
    if (!inner.startsWith("(") || inner.startsWith("(?:")) continue;   // 取り出さない穴
    out.push(inner);
  }
  return out;
}

/** 1 件を tooltip の鍵と訳に変える。使えなければ null */
function convertTooltip(text, ja, matcher) {
  // 照合の形がそのまま書いてある文: 取り出す穴は {1} {2}…に、取り出さない穴は消す
  if (/\{re:/.test(text)) {
    let k = 0;
    text = text.replace(/\{re:(.*?)\}(?=[^}]|$)/g, (_, inner) => inner.startsWith("(") && !inner.startsWith("(?:") ? `{${++k}}` : "");
    if (/\{re:/.test(text)) return null;
  }
  // {N} の穴の種類を決める（照合の形の N 番目の取り出す穴を見る）
  const groups = captureGroups(matcher);
  const kind = n => {
    const g = groups[n - 1];
    if (g === undefined) return "p";
    if (g.includes("<")) return "drop";   // 書式の印ごと取る穴（「{1}Quest」の頭など）
    if (/\\d/.test(g) && !/[.][+*]/.test(g)) return "~";
    return "p";
  };
  let en = joinLines(stripTags(text).replace(PUA, ""));
  let jj = joinLines(stripTags(ja).replace(PUA, ""));
  // 原文に残った {N} を順に穴へ。訳の {N} は同じ穴の番号へ
  const order = { "~": 0, p: 0 };
  const map = {};
  en = en.replace(/\{(\d+)\}/g, (_, n) => {
    const k = kind(Number(n));
    if (k === "drop") { map[n] = ""; return ""; }
    order[k]++;
    map[n] = `{${k}${order[k]}}`;
    return `{${k}}`;
  });
  let lost = false;
  jj = jj.replace(/\{(\d+)\}/g, (_, n) => {
    if (map[n] !== undefined) return map[n];
    if (kind(Number(n)) === "drop") return "";   // 書式の印ごと取る穴は、訳でも消す
    lost = true;
    return "";
  });
  if (lost) return null;
  en = en.replace(/\s+/g, " ").trim();
  // 日本語どうしの間の空白は詰める
  jj = jj.replace(/[ \t]+/g, " ").replace(/([　-鿿＀-￯]) (?=[　-鿿＀-￯])/g, "$1").trim();
  return [en, jj];
}

/** {in:N} を、その分類の言葉で広げる。[[text, ja], …] */
function expandIn(text, ja, matcher) {
  const refs = matcher ? [...matcher.matchAll(/\{in:(#[^}]+)\}/g)].map(m => m[1]) : [];
  if (!refs.length) return [[text, ja]];
  let out = [[text, ja]];
  refs.forEach((ref, i) => {
    const words = parts[ref];
    if (!words || !words.length) { out = []; return; }
    const next = [];
    for (const [t, j] of out) {
      for (const [we, wj] of words) {
        next.push([t.replace(`{in:${i + 1}}`, we), j.replace(`{in:${i + 1}}`, wj)]);
      }
    }
    out = next;
  });
  return out.filter(([t, j]) => !/\{in:/.test(t + j));
}

let questCats = 0;
for (const c of ws.categories) {
  if (isQuest(c)) { questCats++; continue; }
  const names = /装備名|材料・素材などの名前/.test(c.name);
  for (const s of c.sources) {
    const ja = s.best && s.best.text;
    if (!ja) { (names ? itemName : tooltip).drop("訳が無い"); continue; }
    if (names) {
      const en = s.text.replace(/^>/, "").replace(/\{re:.*\}$/, "");
      const j = ja.replace(/^>/, "").replace(/\{\d+\}$/, "");
      itemName.add(en, j);
      continue;
    }
    const matcher = (s.properties && s.properties.matcher) || s.text;
    for (const [t, j] of expandIn(s.text, ja, matcher)) {
      const r = convertTooltip(t, j, matcher.replace(/\{in:#[^}]+\}/g, ""));
      if (!r) { tooltip.drop("形が変える範囲の外"); if (process.env.SHOW) console.log("外:", JSON.stringify(t).slice(0, 160)); continue; }
      tooltip.add(r[0], r[1]);
    }
  }
}
// 部品の言葉（Strength など）はそれだけでも出るので入れる
for (const words of Object.values(parts)) for (const [en, ja] of words) tooltip.add(en, ja);

// ---- 2. Wynntils の辞書（gui） ----

const wt = read(SRC.wynntils);
const gui = new Table("gui");
for (const [en, ja] of Object.entries(wt.exact || {})) {
  if (/\{([~#up])\d*\}/.test(en + ja)) { gui.drop("穴と同じ書き方を含む"); continue; }
  gui.add(en, ja);
}

/**
 * Wynntils の辞書の形（正規表現）を鍵の形に変える。広げた [en, ja] の組を返す。変えられなければ null。
 * 使える書き方: ^ $、\[ \] \( \) \. \+ \-、(\d+)・([+-]\d+)・(\d+\+?)・(\S+)（数字）、(.+)（何でも）、(A|B|C)（言葉を並べたもの）、s?
 */
function convertPattern(re, rep) {
  let s = re.replace(/^\^/, "").replace(/\$$/, "");
  const nodes = [];   // { lit } | { opt } | { group, kind, alts }
  let group = 0;
  for (let i = 0; i < s.length;) {
    const c = s[i];
    if (c === "\\") {
      const n = s[i + 1];
      if (!"[]().+-?*{}|^$\\/".includes(n)) return null;
      nodes.push({ lit: n }); i += 2; continue;
    }
    if (c === "(") {
      let depth = 0, j = i;
      for (; j < s.length; j++) {
        if (s[j] === "\\") { j++; continue; }
        if (s[j] === "(") depth++;
        if (s[j] === ")" && --depth === 0) break;
      }
      const inner = s.slice(i + 1, j);
      group++;
      if (/^\\d\+$|^\\S\+$/.test(inner)) nodes.push({ group, kind: "num", alts: [["", ""]] });
      else if (inner === "[+-]\\d+") nodes.push({ group, kind: "num", alts: [["+", ""], ["-", ""]] });
      else if (inner === "\\d+\\+?") nodes.push({ group, kind: "num", alts: [["", ""], ["", "+"]] });
      else if (inner === ".+") nodes.push({ group, kind: "p" });
      else if (/^[A-Za-z' -]+(\|[A-Za-z' -]+)*$/.test(inner)) nodes.push({ group, kind: "alt", alts: inner.split("|") });
      else return null;
      i = j + 1;
      continue;
    }
    if (c === "?" ) {
      const last = nodes[nodes.length - 1];
      if (!last || last.lit === undefined) return null;
      nodes[nodes.length - 1] = { opt: last.lit };
      i++; continue;
    }
    if ("[]{}*+|.".includes(c)) return null;
    nodes.push({ lit: c }); i++;
  }
  // 枝分かれを全部広げる
  let variants = [{ en: "", tok: {}, n: { "~": 0, p: 0 } }];
  for (const nd of nodes) {
    const next = [];
    for (const v of variants) {
      if (nd.lit !== undefined) { next.push({ ...v, en: v.en + nd.lit }); continue; }
      if (nd.opt !== undefined) {
        next.push({ ...v, en: v.en });
        next.push({ ...v, en: v.en + nd.opt });
        continue;
      }
      if (nd.kind === "p") {
        const n = { ...v.n, p: v.n.p + 1 };
        next.push({ en: v.en + "{p}", n, tok: { ...v.tok, [nd.group]: { t: `{p${n.p}}`, k: `{p${n.p}}` } } });
        continue;
      }
      if (nd.kind === "num") {
        for (const [pre, post] of nd.alts) {
          const n = { ...v.n, "~": v.n["~"] + 1 };
          const t = `${pre}{~${n["~"]}}${post}`;
          next.push({ en: v.en + pre + "{~}" + post, n, tok: { ...v.tok, [nd.group]: { t, k: t } } });
        }
        continue;
      }
      for (const a of nd.alts) {
        const tj = (wt.exact && wt.exact[a]) || a;
        next.push({ ...v, en: v.en + a, tok: { ...v.tok, [nd.group]: { t: tj, k: a } } });
      }
    }
    variants = next;
    if (variants.length > 400) return null;
  }
  // 置き換えの {N}（訳して入れる）・$N（そのまま入れる）
  return variants.map(v => {
    const ja = rep.replace(/\{(\d+)\}|\$(\d+)/g, (m, a, b) => {
      const g = v.tok[a || b];
      if (!g) return m;
      return a ? g.t : g.k;
    });
    return [v.en, ja];
  });
}
let patternsOk = 0, patternsBad = 0;
for (const [re, rep] of wt.patterns || []) {
  const vs = convertPattern(re, rep);
  if (!vs) { patternsBad++; report.push("変えられなかった画面の形: " + re); continue; }
  patternsOk++;
  for (const [en, ja] of vs) {
    if (gui.map.has(en)) continue;   // ぴったりの訳があればそちらを使う
    gui.add(en, ja, "Wynntils の辞書の形から");
  }
}

// ---- 3. 用語 ----

function parseCsv(s) {
  const rows = []; let row = [], f = "", q = false;
  for (let i = 0; i < s.length; i++) {
    const c = s[i];
    if (q) {
      if (c === '"') { if (s[i + 1] === '"') { f += '"'; i++; } else q = false; }
      else f += c;
    } else if (c === '"') q = true;
    else if (c === ",") { row.push(f); f = ""; }
    else if (c === "\n") { row.push(f.replace(/\r$/, "")); rows.push(row); row = []; f = ""; }
    else f += c;
  }
  if (f || row.length) { row.push(f); rows.push(row); }
  return rows;
}
const termsGlossary = new Table("terms-glossary"), termsTable = new Table("terms-table");
for (const [en, ja] of read(SRC.glossary)) {
  if (/[{}]/.test(String(en))) { termsGlossary.drop("穴の書き方を含む"); continue; }
  termsGlossary.add(en, ja);
}
const csv = parseCsv(fs.readFileSync(SRC.table, "utf8").replace(/^﻿/, "")).slice(1);
for (const [kind, en, ja, memo] of csv) {
  if (!en || !ja) { termsTable.drop("空"); continue; }
  if (/[{}]/.test(en)) { termsTable.drop("穴の書き方を含む"); continue; }
  // 「A / B」のように言い方が並んでいるものは、それぞれを入れる
  for (const e of en.split(/\s+\/\s+/)) termsTable.add(e, ja.split(/\s*[／/]\s*/)[0], kind + (memo ? "：" + memo : ""));
}

// ---- 4. クエスト名の一覧（直さずに書き出すだけ） ----

const quests = new Map();   // 英語 → { table, glossary, gui, wynnscribe }
const q = en => {
  en = en.replace(/\s+\(Quest\)$/, "").trim();
  if (!quests.has(en)) quests.set(en, {});
  return quests.get(en);
};
for (const [, , , memo] of csv) {
  const m = /^クエスト「(.+)」$/.exec(memo || "");
  if (m && !/その他の会話|チャット/.test(m[1])) q(m[1]);
}
for (const c of ws.categories) {
  const m = /\/本編クエスト\/(.+)（(.+)）$/.exec(c.name);
  if (m) q(m[2]).wynnscribe = m[1];
}
const glossaryMap = new Map(read(SRC.glossary).map(([e, j]) => [String(e), String(j)]));
const tableMap = new Map(csv.filter(r => r[1] && r[2]).map(r => [r[1], r[2]]));
for (const [en, v] of quests) {
  v.table = tableMap.get(en) || tableMap.get(en + " (Quest)") || "";
  v.glossary = glossaryMap.get(en) || "";
  v.gui = (wt.exact && wt.exact[en]) || "";
}
const tsv = ["英語\t用語表の訳\tglossary の訳\t画面の辞書の訳\tWynnscribe の分類名の訳"];
for (const [en, v] of [...quests].sort((a, b) => a[0].localeCompare(b[0]))) {
  tsv.push([en, v.table || "", v.glossary || "", v.gui || "", v.wynnscribe || ""].join("\t"));
}
fs.writeFileSync(path.join(__dirname, "クエスト名の一覧.tsv"), "﻿" + tsv.join("\n") + "\n");

// ---- 4.5 会話 ----

const dialogueDropped = {};
const dropD = why => { dialogueDropped[why] = (dialogueDropped[why] || 0) + 1; };
const dialogueLines = [];
const dialogueSeen = new Set();
for (const row of read(SRC.dialogue).rows || []) {
  const [speaker, text, ja0, quest] = row.map(v => String(v ?? ""));
  if (!text || !ja0) { dropD("空"); continue; }
  if (/^\[#\/#\]/.test(text)) { dropD("チャットの形"); continue; }
  if (!/[a-z]{2,}/.test(text)) { dropD("英字が無い"); continue; }
  const key = text.replace(/#/g, "{~}").replace(/¤/g, "{p}");
  const ja = ja0.replace(/\{#\}\s?/g, "").replace(/\{(\d+)\}/g, "{~$1}").trim();
  if (!ja) { dropD("空"); continue; }
  if (/\{(?![~p]\d*\})[^}]*\}/.test(ja) || ja.includes("{{")) { dropD("訳に読めない印"); continue; }
  const bad = check(key, ja);
  if (bad) { dropD(bad); continue; }
  const k = speaker + "\n" + key + "\n" + quest;
  if (dialogueSeen.has(k)) { dropD("同じ文"); continue; }
  dialogueSeen.add(k);
  dialogueLines.push([speaker, key, ja, quest]);
}

// ---- 4.6 段 5 の場所（空中の文字・スコアボード・ボスバー・タイトル・アクションバー・クエストの追跡） ----

// Wynnscribe の分類の種類 → 場所。会話の分類でも、鍵に :activity: の入った文（追跡の目標の文）は tracker へ
const STAGE5 = [
  [/^#wynnscribe\.(textdisplay|text-display|entity|nametag|hologram)/, "world"],
  [/^#wynnscribe\.scoreboard/, "scoreboard"],
  [/^#wynnscribe\.boss-?bar/, "bossbar"],
  [/^#wynnscribe\.(title|subtitle)/, "title"],
  [/^#wynnscribe\.action-?bar/, "actionbar"],
  [/^#wynnscribe\.(activity|tracker|objective)/, "tracker"],
];
const STAGE5_NOTE = "Wynnscribe から";
const stage5 = {};
for (const [, f] of STAGE5) stage5[f] = stage5[f] || new Table(f);
const placeOf = c => {
  for (const v of filterValues(c)) for (const [re, f] of STAGE5) if (re.test(v)) return f;
  return null;
};
for (const c of ws.categories) {
  const cat = placeOf(c);
  for (const src of c.sources) {
    const f = cat || (JSON.stringify(src.properties || {}).includes(":activity:") ? "tracker" : null);
    if (!f || !src.best || !src.best.text) continue;
    // 1 行ずつ訳す場所なので、行の数が同じなら行ごとに、違えば 1 行につないで入れる
    const en = stripTags(src.text).replace(PUA, "").split("\n").map(l => l.trim()).filter(Boolean);
    const ja = stripTags(src.best.text).replace(PUA, "").split("\n").map(l => l.trim()).filter(Boolean);
    if (/\{(re|in):/.test(src.text)) { stage5[f].drop("穴のある形"); continue; }
    if (en.length === ja.length) en.forEach((l, i) => stage5[f].add(l, ja[i], STAGE5_NOTE));
    else stage5[f].add(joinLines(en.join("\n")), joinLines(ja.join("\n")), STAGE5_NOTE);
  }
}
/** 今あるファイルの、手で足した行（Wynnscribe から来ていない行）は残す */
function keepHand(name, table) {
  let kept = 0;
  try {
    for (const e of read(path.join(outDir, name + ".json")).entries || []) {
      if (e.note === STAGE5_NOTE || table.map.has(e.en)) continue;
      table.map.set(e.en, e);
      kept++;
    }
  } catch { }
  return kept;
}

// ---- 5. 書き出し ----

fs.mkdirSync(outDir, { recursive: true });
function write(name, note, entries) {
  const body = "{\n \"format\": 1,\n \"note\": " + JSON.stringify(note) + ",\n \"entries\": [\n"
    + entries.map(e => "  " + JSON.stringify(e)).join(",\n") + "\n ]\n}\n";
  fs.writeFileSync(path.join(outDir, name), body);
}
write("tooltip.json", "アイテムの説明。翻訳口/public/ja_jp.json（Wynnscribe の形）から変換。英文は Wynncraft のもの。", tooltip.entries());
write("item_name.json", "アイテム名（カタカナ）。翻訳口/public/ja_jp.json の装備名・材料などの名前から変換。", itemName.entries());
write("gui.json", "Wynntils の画面（ガイド・コンテンツブックなど）。翻訳口/public/wynntils_ja.json から変換。", gui.entries());
fs.writeFileSync(path.join(outDir, "dialogue.json"), "{\n \"format\": 1,\n \"note\": "
  + JSON.stringify("NPC の会話。[話し手, 鍵, 訳, クエスト] をクエストの中の順に。話し手と鍵は受け口でならした形（空白なし・小文字）。翻訳口/public/dialogue_ja.json から変換。英文は Wynncraft のもの。")
  + ",\n \"lines\": [\n" + dialogueLines.map(l => "  " + JSON.stringify(l)).join(",\n") + "\n ]\n}\n");
write("terms-glossary.json", "用語表（地名・人名など）。翻訳口/src/glossary.json から変換。", termsGlossary.entries());
write("terms-table.json", "用語表（用語表.csv から変換）。terms-glossary より後に読むので、同じ言葉はこちらが勝つ。", termsTable.entries());
const STAGE5_FILES = {
  world: "空中の文字・NPC の名札・防具立ての名前。",
  scoreboard: "スコアボード（右側の欄）の行。",
  bossbar: "ボスバーの文字。",
  title: "画面のまん中の大きな文字（タイトル・サブタイトル）。",
  actionbar: "アクションバー（体力の上の文字）。会話は dialogue.json。",
  tracker: "クエストの追跡の目標の文。",
};
const handKept = {};
for (const [f, note] of Object.entries(STAGE5_FILES)) {
  handKept[f] = keepHand(f, stage5[f]);
  write(f + ".json", note + "Wynnscribe の形（翻訳口/public/ja_jp.json）から変換した行（note が「" + STAGE5_NOTE + "」）と、手で足した行。変換し直しても手で足した行は残る。", stage5[f].entries());
}
// Wynntils 自体の言葉: 鍵 → 訳 の平らな形のまま
const lang = read(SRC.lang);
fs.writeFileSync(path.join(outDir, "lang-wynntils.json"), JSON.stringify(lang, null, 1) + "\n");

// version.json: 置いてある訳ファイル全部の SHA-256 と、版番号（日付-その日の何回目）
const vPath = path.join(outDir, "version.json");
let old = {};
try { old = read(vPath); } catch { }
const files = {};
let total = 0;
for (const f of fs.readdirSync(outDir).filter(f => f.endsWith(".json") && f !== "version.json" && !f.startsWith("_")).sort()) {
  const b = fs.readFileSync(path.join(outDir, f));
  total += b.length;
  files[f] = crypto.createHash("sha256").update(b).digest("hex");
}
const d = new Date();
const today = `${d.getFullYear()}.${String(d.getMonth() + 1).padStart(2, "0")}.${String(d.getDate()).padStart(2, "0")}`;
let n = 1;
const m = String(old.version || "").match(/^(\d{4}\.\d{2}\.\d{2})-(\d+)$/);
if (m && m[1] === today) n = Number(m[2]) + (JSON.stringify(old.files) === JSON.stringify(files) ? 0 : 1);
fs.writeFileSync(vPath, JSON.stringify({ format: 1, version: `${today}-${n}`, files }, null, 2) + "\n");

// ---- 報告 ----
const why = t => Object.entries(t.dropped).map(([k, v]) => `${k} ${v}`).join("、") || "なし";
for (const t of [tooltip, itemName, gui, termsGlossary, termsTable]) {
  console.log(`${t.name}: ${t.map.size} 件（使わなかったもの: ${why(t)}）`);
}
console.log(`画面の辞書の形: ${patternsOk} 個を広げた、${patternsBad} 個は変えられなかった`);
console.log(`Wynntils 自体の言葉: ${Object.keys(lang).length} 件`);
console.log(`会話: ${dialogueLines.length} 文（使わなかったもの: ${Object.entries(dialogueDropped).map(([k, v]) => `${k} ${v}`).join("、") || "なし"}）。Wynnscribe のクエストの会話の分類 ${questCats} 個は使っていません`);
for (const f of Object.keys(STAGE5_FILES)) console.log(`${f}: ${stage5[f].map.size - handKept[f]} 件を Wynnscribe から、手で足した行 ${handKept[f]} 件はそのまま（使わなかったもの: ${why(stage5[f])}）`);
console.log(`クエスト名の一覧: ${quests.size} 件 → tools/クエスト名の一覧.tsv`);
console.log(`version.json ${today}-${n}、訳ファイル ${Object.keys(files).length} 個・合わせて ${(total / 1024 / 1024).toFixed(1)} MB`);
for (const r of report) console.log(r);
