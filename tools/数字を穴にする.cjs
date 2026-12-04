// 訳ファイルの英文に入っている数字を {~} の穴にする（数字だけ違う行にも当たるように）。
//   node tools/数字を穴にする.cjs translations/ja_jp/tooltip-ability.json
// 訳の側の数字は、英文と同じ数字が同じ順に並んでいれば順に {~1}… にする。順が違っても、どの数字か 1 つに決まれば
// その番号にする。決められない行（訳に無い数字がある・同じ数字が 2 度出て順も違うなど）は、そのまま残す。
// 穴にした形が同じになる行どうしで訳が食い違うときは、括弧などの全角・半角の違いだけならそろえ、それ以外はそのまま残す。
const fs = require("fs");
const NUM = /\d+(?:[.,]\d+)*/g;

function convert(en, ja) {
  if (/\{~/.test(en) || !/\d/.test(en)) return null;
  const a = en.match(NUM) || [], b = ja.match(NUM) || [];
  if (a.length !== b.length) return null;
  let order;
  if (a.every((x, i) => x === b[i])) order = a.map((_, i) => i);
  else {
    if (new Set(a).size !== a.length) return null;
    order = b.map(x => a.indexOf(x));
    if (order.some(k => k < 0) || new Set(order).size !== order.length) return null;
  }
  let k = 0;
  const ja2 = ja.replace(NUM, () => `{~${order[k++] + 1}}`);
  return { en: en.replace(NUM, "{~}"), ja: ja2 };
}

const file = process.argv[2];
const j = JSON.parse(fs.readFileSync(file, "utf8"));
const conv = j.entries.map(e => ({ e, c: convert(e.en, e.ja) }));
// 同じ形の行の訳が食い違うとき: 括弧などの全角・半角の違いだけなら、多い方（同じ数なら先の方）にそろえる
const byShape = new Map();
const loose = t => t.replace(/[（(]\s*/g, '(').replace(/\s*[）)]/g, ')').replace(/\s+/g, '');
for (const { c } of conv) if (c) {
  if (!byShape.has(c.en)) byShape.set(c.en, new Map());
  const m = byShape.get(c.en);
  m.set(c.ja, (m.get(c.ja) || 0) + 1);
}
const pick = new Map();
for (const [en, m] of byShape) {
  const list = [...m];
  if (new Set(list.map(([ja]) => loose(ja))).size !== 1) continue;
  list.sort((x, y) => y[1] - x[1]);
  pick.set(en, list[0][0]);
}
const out = [], seen = new Set();
let n = 0, kept = 0;
for (const { e, c } of conv) {
  if (c && pick.has(c.en)) {
    if (seen.has(c.en)) continue;
    seen.add(c.en);
    out.push({ en: c.en, ja: pick.get(c.en) });
    n++;
  } else {
    if (c) kept++;
    out.push(e);
  }
}
j.entries = out;
const text = '{\n "format": 1,\n "note": ' + JSON.stringify(j.note) + ',\n "entries": [\n' +
  out.map(e => "  " + JSON.stringify(e)).join(",\n") + "\n ]\n}\n";
fs.writeFileSync(file, text);
console.log(`穴にした ${n} 行・食い違うのでそのまま ${kept} 行・全部で ${out.length} 行`);
