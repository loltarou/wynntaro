// クエスト名の訳を tools/クエスト名.tsv の訳にそろえる。
//   node tools/クエスト名を直す.cjs
// 決まり（2026-12-04）: 通じる外来語はカタカナ、通じにくい英語は意味で訳す、固有名詞はカタカナ、The/A は付けない。
// 直す所:
//   1. translations/ja_jp/*.json の {en, ja} の行: 英文がクエスト名そのもの（「 (Quest)」付きも）なら訳を置き換える。
//      英文にクエスト名が入っている行は、訳の中の古い名前（tools/クエスト名の一覧.tsv の訳）を新しい名前に替える。
//   アイテム名（item_name*.json）は替えない。言葉の表・元の表では、クエストと同じ名前のアイテム・地名の行は替えない。
//   2. 元の表（用語表.csv・翻訳口/src/glossary.json）の、英語がクエスト名そのものの行。
// tools/訳ファイルを変換.cjs で訳ファイルを作り直したあとにも、もう一度これを動かす。
const fs = require("fs"), path = require("path");
const ROOT = path.join(__dirname, "..");
const WORK = path.join(ROOT, "..", "..");
const OUT = path.join(ROOT, "translations", "ja_jp");
const tsv = f => fs.readFileSync(f, "utf8").replace(/^﻿/, "").trim().split("\n").slice(1).map(l => l.split("\t"));

const names = new Map(tsv(path.join(__dirname, "クエスト名.tsv")).map(([en, ja]) => [en, ja]));
// 古い訳（用語表・glossary・画面の辞書の訳。「（文中は…）」の添え書きは外す）
const olds = new Map();
for (const [en, ...rest] of tsv(path.join(__dirname, "クエスト名の一覧.tsv"))) {
  const set = new Set();
  for (const c of rest.slice(0, 3)) for (const o of (c || "").split(" / ")) {
    const t = o.replace(/（.*?）/g, "").trim();
    if (t.length >= 4 && t !== names.get(en)) set.add(t);
  }
  olds.set(en, [...set].sort((a, b) => b.length - a.length));
}
// クエストと同じ名前のアイテム（Apotheosis など）・地名（Lazarus Pit など）は、アイテム名・言葉の表・元の表では替えない
const items = new Set(JSON.parse(fs.readFileSync(path.join(OUT, 'item_name.json'), 'utf8')).entries.map(e => e.en));
const places = new Set(fs.readFileSync(path.join(WORK, '用語表.csv'), 'utf8').split('\n').filter(l => l.startsWith('地名,')).map(l => l.split(',')[1]));
const notQuest = en => items.has(en) || places.has(en);
const order = [...names.keys()].sort((a, b) => b.length - a.length);   // 長い名前から（Part II を Part I より先に）

let whole = 0, inside = 0;
for (const f of fs.readdirSync(OUT).filter(f => f.endsWith(".json") && f !== "version.json" && !f.startsWith("item_name"))) {
  const terms = f.startsWith("terms-");
  const p = path.join(OUT, f);
  const j = JSON.parse(fs.readFileSync(p, "utf8"));
  if (!Array.isArray(j.entries) || !j.entries.length || typeof j.entries[0] !== "object" || Array.isArray(j.entries[0])) continue;
  let changed = false;
  for (const e of j.entries) {
    if (typeof e.en !== "string" || typeof e.ja !== "string") continue;
    const bare = e.en.replace(/\s+\(Quest\)$/, "");
    if (names.has(bare) && terms && notQuest(bare)) continue;
    if (names.has(bare)) {
      if (e.ja !== names.get(bare)) { e.ja = names.get(bare); whole++; changed = true; }
      continue;
    }
    for (const en of order) {
      if (!e.en.includes(en)) continue;
      if (places.has(en) && !/Quest/i.test(e.en)) continue;   // 地名として出ている文（Lazarus Pit [World Discovery] など）は替えない
      for (const o of olds.get(en) || []) {
        if (e.ja.includes(o)) { e.ja = e.ja.split(o).join(names.get(en)); inside++; changed = true; }
      }
    }
  }
  if (!changed) continue;
  const head = Object.entries(j).filter(([k]) => k !== "entries").map(([k, v]) => ` ${JSON.stringify(k)}: ${JSON.stringify(v)}`);
  const text = "{\n" + head.join(",\n") + ',\n "entries": [\n' + j.entries.map(e => "  " + JSON.stringify(e)).join(",\n") + "\n ]\n}\n";
  fs.writeFileSync(p + ".tmp", text);
  fs.renameSync(p + ".tmp", p);
  console.log("直した: " + f);
}

// 元の表
const csvPath = path.join(WORK, "用語表.csv");
let csvN = 0;
const csvLines = fs.readFileSync(csvPath, "utf8").split("\n").map(line => {
  const m = /^([^,]*),("(?:[^"]|"")*"|[^,]*),("(?:[^"]|"")*"|[^,]*)(,.*)?$/s.exec(line);
  if (!m) return line;
  const en = m[2].replace(/^"|"$/g, "").replace(/""/g, '"').replace(/\s+\(Quest\)$/, "");
  if (!names.has(en) || m[1] === '地名' || notQuest(en)) return line;
  const ja = names.get(en);
  if (m[3] === ja) return line;
  csvN++;
  return `${m[1]},${m[2]},${ja}${m[4] || ""}`;
});
fs.writeFileSync(csvPath, csvLines.join("\n"));
const gPath = path.join(WORK, "翻訳口", "src", "glossary.json");
const g = JSON.parse(fs.readFileSync(gPath, "utf8"));
let gN = 0;
for (const row of g) if (names.has(row[0]) && !notQuest(row[0]) && row[1] !== names.get(row[0])) { row[1] = names.get(row[0]); gN++; }
if (gN) fs.writeFileSync(gPath, JSON.stringify(g));
console.log(`名前そのものの行 ${whole} 件・文の中の名前 ${inside} か所・用語表 ${csvN} 行・glossary ${gN} 行を直しました`);
