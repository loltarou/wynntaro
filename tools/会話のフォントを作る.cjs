// 会話の枠に使う日本語フォントの定義を、Wynncraft のリソースパックのフォント定義から作る。
//   node tools/会話のフォントを作る.cjs [Wynncraft のリソースパックのファイル]
//
// ファイルを渡さなければ、ModrinthApp の Wynncraft のプロファイルの downloads/ の下から、
// 会話の本文のフォント定義が入っているいちばん新しいファイルを探す。
//
// 読むもの（パックの中）:
//   assets/minecraft/font/hud/dialogue/text/wynncraft/body_N.json   … 本文の行 N のフォント（ascent で上下の位置が決まる）
//   assets/minecraft/font/hud/dialogue/text/wynncraft/choice_N.json … 選択肢の行 N のフォント
//   その中の bitmap の画像（字の上端が画像の何段目から始まるかを見る）
// 書くもの:
//   src/main/resources/assets/wynntaro/dialogue_layout.json      … 本文・選択肢の行の高さ（mod が設定に合わせて計算し直すのに使う）
//   src/main/resources/assets/wynntaro/font/dialogue/line_K.json  … 日本語の行 K（0 から。設定の行の間で並べる）
//   src/main/resources/assets/wynntaro/font/dialogue/choice_N.json … 日本語の選択肢 N（Wynncraft の choice_N と同じ高さ）
//   src/main/resources/assets/wynntaro/font/dialogue/plain.json    … ふつうの高さの日本語（会話の履歴の画面で使う）
//
// 考え方: Minecraft の標準の字は高さ 8・ascent 7（字の上端が基準線より 7 上）。Wynncraft の本文の字は
// ascent を大きくして上へずらしてある（body_0 は 34 → 標準より 27 上）。日本語のフォント（TrueType）には ascent が無いので、
// 同じだけ shift（下へ正）でずらす: shift = 基準の位置 + (7 - 字の上端の高さ) + K × 行の間。
// 基準の位置・字の大きさ・行の間は仮の値（ゲームで見て設定で合わせる）。mod は同じ式で設定から作り直す（FontManagerMixin）。
// サーバーのパックは、中の local header がわざと壊してあるので、central directory から読む。
const fs = require("fs"), path = require("path"), zlib = require("zlib"), crypto = require("crypto");

const root = path.join(__dirname, "..");
const outRes = path.join(root, "src", "main", "resources", "assets", "wynntaro");
const DEFAULTS = { size: 9, oversample: 4, base: 1, gap: 12 };
const MAX_LINES = 8;      // 用意する日本語の行の数（行の間を詰めたときに増える分も込み）
const STANDARD_ASCENT = 7; // 標準の字の ascent

// ---- パックを探す ----
function findPack() {
  if (process.argv[2]) return process.argv[2];
  const base = "E:/ModrinthApp/profiles/Wynncraft/downloads";
  const files = [];
  (function walk(d) {
    for (const e of fs.readdirSync(d, { withFileTypes: true })) {
      const p = path.join(d, e.name);
      if (e.isDirectory()) walk(p);
      else if (fs.statSync(p).size > 1_000_000) files.push(p);
    }
  })(base);
  files.sort((a, b) => fs.statSync(b).mtimeMs - fs.statSync(a).mtimeMs);
  for (const f of files) if (fs.readFileSync(f).includes("font/hud/dialogue/text/wynncraft/body_0.json")) return f;
  throw new Error("Wynncraft のリソースパックが見つかりません（ゲームで一度 Wynncraft に入るか、ファイルを渡してください）");
}

// ---- zip を central directory から読む ----
function readZip(file) {
  const data = fs.readFileSync(file);
  const sig = Buffer.from([0x50, 0x4b, 1, 2]);
  const out = new Map();
  let i = 0;
  while ((i = data.indexOf(sig, i)) >= 0) {
    try {
      const meth = data.readUInt16LE(i + 10), cs = data.readUInt32LE(i + 20), nl = data.readUInt16LE(i + 28);
      const off = data.readUInt32LE(i + 42);
      const name = data.slice(i + 46, i + 46 + nl).toString();
      out.set(name, () => {
        const lnl = data.readUInt16LE(off + 26), lel = data.readUInt16LE(off + 28);
        const st = off + 30 + lnl + lel;
        const raw = data.slice(st, st + cs);
        return meth === 8 ? zlib.inflateRawSync(raw, { finishFlush: zlib.constants.Z_SYNC_FLUSH }) : raw;
      });
    } catch { }
    i += 4;
  }
  return { out, sha: crypto.createHash("sha256").update(data).digest("hex") };
}

// ---- PNG を読んで、各段の字の上端（いちばん上の色のある画素の行）を出す ----
function pngInkTop(buf, rows) {
  let p = 8, idat = [], w = 0, h = 0, depth = 0, color = 0, trns = null;
  while (p < buf.length) {
    const len = buf.readUInt32BE(p), type = buf.slice(p + 4, p + 8).toString();
    const body = buf.slice(p + 8, p + 8 + len);
    if (type === "IHDR") { w = body.readUInt32BE(0); h = body.readUInt32BE(4); depth = body[8]; color = body[9]; }
    else if (type === "IDAT") idat.push(body);
    else if (type === "tRNS") trns = body;
    p += 12 + len;
  }
  const channels = { 0: 1, 2: 3, 3: 1, 4: 2, 6: 4 }[color];
  const bitsPerPixel = channels * depth;
  const stride = Math.ceil(w * bitsPerPixel / 8);
  const bpp = Math.max(1, bitsPerPixel >> 3);
  // 中の検査の値も壊してあることがあるので、頭の 2 バイトを飛ばして生のまま広げる
  const raw = zlib.inflateRawSync(Buffer.concat(idat).slice(2), { finishFlush: zlib.constants.Z_SYNC_FLUSH });
  const lines = [];
  let prev = Buffer.alloc(stride), q = 0;
  for (let y = 0; y < h; y++) {
    const f = raw[q++], cur = Buffer.from(raw.slice(q, q + stride));
    q += stride;
    for (let x = 0; x < stride; x++) {
      const a = x >= bpp ? cur[x - bpp] : 0, b = prev[x], c = x >= bpp ? prev[x - bpp] : 0;
      if (f === 1) cur[x] = (cur[x] + a) & 255;
      else if (f === 2) cur[x] = (cur[x] + b) & 255;
      else if (f === 3) cur[x] = (cur[x] + ((a + b) >> 1)) & 255;
      else if (f === 4) {
        const pp = a + b - c, pa = Math.abs(pp - a), pb = Math.abs(pp - b), pc = Math.abs(pp - c);
        cur[x] = (cur[x] + (pa <= pb && pa <= pc ? a : pb <= pc ? b : c)) & 255;
      }
    }
    lines.push(cur);
    prev = cur;
  }
  // 色のある画素か（透明でない）
  const transparentGray = trns && color === 0 ? trns.readUInt16BE(0) : -1;
  const ink = (x, y) => {
    const row = lines[y];
    if (depth < 8) {
      const v = (row[(x * bitsPerPixel) >> 3] >> (8 - depth - ((x * bitsPerPixel) & 7))) & ((1 << depth) - 1);
      return color === 0 ? v !== transparentGray : v !== 0;
    }
    if (color === 6) return row[x * 4 + 3] > 0;
    if (color === 4) return row[x * 2 + 1] > 0;
    if (color === 0) return row[x] !== transparentGray;
    return true;
  };
  const cell = h / rows;
  let top = Infinity;
  for (let r = 0; r < rows; r++) {
    for (let y = 0; y < cell; y++) {
      let found = false;
      for (let x = 0; x < w && !found; x++) if (ink(x, r * cell + y)) found = true;
      if (found) { top = Math.min(top, y); break; }
    }
  }
  return { width: w, height: h, cell, top: top === Infinity ? 0 : top };
}

// ---- 本文・選択肢のフォント定義から、字の上端の高さを出す ----
function topOf(zip, fontPath) {
  const get = zip.out.get(fontPath);
  if (!get) return null;
  const def = JSON.parse(get().toString("utf8"));
  // 英字の入った bitmap（いちばん字の多いもの）
  const bitmaps = (def.providers || []).filter(p => p.type === "bitmap" && Array.isArray(p.chars));
  bitmaps.sort((a, b) => b.chars.join("").length - a.chars.join("").length);
  const bm = bitmaps.find(p => p.chars.join("").includes("A"));
  if (!bm) throw new Error(fontPath + " に英字の bitmap がありません");
  const [ns, file] = bm.file.includes(":") ? bm.file.split(":") : ["minecraft", bm.file];
  const png = zip.out.get(`assets/${ns}/textures/${file}`);
  if (!png) throw new Error(fontPath + " の画像 " + bm.file + " がありません");
  const info = pngInkTop(png(), bm.chars.length);
  const height = bm.height ?? 8;
  const scale = height / info.cell;
  // 字の上端の、基準線からの高さ（標準の字なら 7）
  const top = bm.ascent - info.top * scale;
  return { ascent: bm.ascent, height, cell: info.cell, inkTop: info.top, scale, top };
}

const packFile = findPack();
const zip = readZip(packFile);
const dir = "assets/minecraft/font/hud/dialogue/text/wynncraft/";
const body = [], choice = [];
for (let n = 0; ; n++) {
  const t = topOf(zip, `${dir}body_${n}.json`);
  if (!t) break;
  body.push(t);
}
for (let n = 0; ; n++) {
  const t = topOf(zip, `${dir}choice_${n}.json`);
  if (!t) break;
  choice.push(t);
}
if (body.length < 2) throw new Error("本文のフォントが 2 つ以上見つかりません: " + body.length);
for (const t of [...body, ...choice]) {
  if (Math.abs(t.scale - 1) > 1e-6) console.log(`注意: 字の倍率が 1 でありません（${t.scale}）。字の大きさも合わせて見てください`);
}

const r1 = x => Math.round(x * 1000) / 1000;
const layout = {
  format: 1,
  note: "tools/会話のフォントを作る.cjs が Wynncraft のリソースパックの会話のフォント定義から作ったもの。手で直さない",
  standardTop: STANDARD_ASCENT,
  body: body.map(t => r1(t.top)),
  choice: choice.map(t => r1(t.top)),
  maxLines: MAX_LINES,
  defaults: DEFAULTS,
  pack: { file: path.basename(packFile), sha256: zip.sha.slice(0, 16) },
};

// mod の Layout と同じ式（変えるときは両方）
function lineCount(l, gap) {
  const area = (l.body[0] - l.body[l.body.length - 1]) + (l.body[0] - l.body[1]);
  return Math.max(1, Math.min(l.maxLines, Math.floor(area / gap + 1e-6)));
}
function lineShift(l, k, base, gap) { return r1(base + (l.standardTop - l.body[0]) + k * gap); }
function choiceShift(l, n, base) { return r1(base + (l.standardTop - l.choice[n])); }

function fontJson(shiftY, size, oversample) {
  return JSON.stringify({
    providers: [{ type: "ttf", file: "wynntaro:mplus1p-regular.ttf", size, oversample, shift: [0, shiftY] }],
  }, null, 2) + "\n";
}

const fontDir = path.join(outRes, "font", "dialogue");
fs.mkdirSync(fontDir, { recursive: true });
for (const f of fs.readdirSync(fontDir)) if (/^(line|choice)_\d+\.json$/.test(f)) fs.unlinkSync(path.join(fontDir, f));
for (let k = 0; k < MAX_LINES; k++) {
  fs.writeFileSync(path.join(fontDir, `line_${k}.json`), fontJson(lineShift(layout, k, DEFAULTS.base, DEFAULTS.gap), DEFAULTS.size, DEFAULTS.oversample));
}
for (let n = 0; n < choice.length; n++) {
  fs.writeFileSync(path.join(fontDir, `choice_${n}.json`), fontJson(choiceShift(layout, n, DEFAULTS.base), DEFAULTS.size, DEFAULTS.oversample));
}
// 履歴の画面などで使う、ふつうの高さの日本語の字
fs.writeFileSync(path.join(fontDir, "plain.json"), fontJson(r1(DEFAULTS.base), DEFAULTS.size, DEFAULTS.oversample));
fs.writeFileSync(path.join(outRes, "dialogue_layout.json"), JSON.stringify(layout, null, 2) + "\n");

console.log(`パック: ${packFile}`);
console.log(`本文の行 ${body.length} 個: 字の上端 ${layout.body.join(", ")}（ascent ${body.map(t => t.ascent).join(", ")}、画像の段の高さ ${body[0].cell}、字は段の ${body[0].inkTop} 行目から）`);
console.log(`選択肢の行 ${choice.length} 個: 字の上端 ${layout.choice.join(", ")}`);
console.log(`既定（字の大きさ ${DEFAULTS.size}・行の間 ${DEFAULTS.gap}）で日本語の行は ${lineCount(layout, DEFAULTS.gap)} 行。フォント定義 line_0〜${MAX_LINES - 1}・choice_0〜${choice.length - 1} を書きました`);
