// 段 6: 手当てをするほかの mod（Wynnventory・WynnMarketSearch・WynnMod）の、プレイヤーに見える英語の一覧を書き出す。
// あとで Claude が訳すための材料と、ja が空の訳ファイル。
//   node tools/ほかのmodの言葉を書き出す.cjs [wynnventory] [wms] [wynnmod]
//   （mod を省くと 3 つとも。jar は libs/ の中から、名前の順で最後のものを使う）
//
// 書くもの（mod ごと）:
//   tools/<mod>の言葉.tsv                 … 一覧（種類・鍵か英語・見つけた場所・今の訳）。Claude はこれを見て訳す
//   translations/ja_jp/lang-<mod>.json     … 翻訳キーの言葉。鍵 → 訳 の平らな形（Minecraft の言語表に重ねる）。
//                                            今の訳は残し、jar に増えた鍵は訳を空で足す。jar から消えた鍵は残す（"_消えた鍵" に名前を書く）
//   translations/ja_jp/gui-<mod>.json      … 英語が焼き込まれた文。画面の言葉（gui）として読まれる。
//                                            今の訳は残し、増えた文は訳を空で足す。jar から消えた文も消さない（後ろに残す）。訳が空の行は mod が飛ばす
//   translations/ja_jp/version.json        … 版を一つ進める（訳ファイルの中身が変わったときだけ。書き方は 訳ファイルを変換.cjs と同じ）
//
// 焼き込みの文の見つけ方は、mod の中の決まり（src/main/java/wynntaro/compat/BakedRules.java）に合わせてある:
// - 文字の定数をそのまま Component.literal などに渡しているところ（mod が実際に訳す口を通すところ）
// - WynnMarketSearch で文字を Font に直に渡している文（BakedRules の allow）と、説明の箱の表（InstructionsWidget.LINES）
// - WynnMod の設定の名前・説明（setDisplayName・setDescription・createTitle に渡す定数、機能と選択肢の名前）。
//   mod は設定画面で名前を読むところで訳す。ここは形で拾うので、画面に出ない文が少し混ざることがある（訳さなくてよい）
// 決まりを変えたら、ここの SINKS・ALLOW なども合わせること。
const fs = require("fs"), path = require("path"), crypto = require("crypto");
const { readJar, parseClass } = require("./jarの中を読む.cjs");

const root = path.join(__dirname, "..");
const outDir = path.join(root, "translations", "ja_jp");

// ---- 決まり（BakedRules と同じ） ----

const LITERAL = "net/minecraft/class_2561.method_43470:(Ljava/lang/String;)Lnet/minecraft/class_5250;";
const NULL_TO_EMPTY = "net/minecraft/class_2561.method_30163:(Ljava/lang/String;)Lnet/minecraft/class_2561;";
const APPEND = "net/minecraft/class_5250.method_27693:(Ljava/lang/String;)Lnet/minecraft/class_5250;";
const HINT = "net/minecraft/class_342.method_1887:(Ljava/lang/String;)V";

const MODS = {
  wynnventory: {
    label: "Wynnventory",
    jar: /^wynnventory-.*\.jar$/,
    langEntry: "assets/wynnventory/lang/en_us.json",
    tsv: "Wynnventoryの言葉.tsv",
    note: "Wynnventory に英語で焼き込まれた文（ボタン・見出し・価格の窓など）。画面の言葉（gui）として読む。ja が空の行はまだ訳していないもの（mod は飛ばす）。",
    // Wynnventory 2.2.5 で英語のまま焼き込まれている、画面に出る文（翻訳キーを通らないもの。jar の中を見て確かめたもの）。
    // 「Rare」「Mythic」「Aspects」「Lootrun」などは今の gui.json で訳せるので入れていない。
    fixed: ["Filters", "Common", "Gear", "Misc", "Reward Screen", "Mythic Aspects", "No data yet."],
  },
  wms: {
    label: "WynnMarketSearch",
    jar: /^wms-.*\.jar$/,
    langEntry: "assets/wms/lang/en_us.json",
    tsv: "WMSの言葉.tsv",
    note: "WynnMarketSearch に英語で焼き込まれた文（検索の画面の説明の箱・並べ替えと履歴の欄・検索の欄・/wms の返事）。画面の言葉（gui）として読む。ja が空の行はまだ訳していないもの（mod は飛ばす）。",
    scope: ["me/a0g/gui/", "me/a0g/command/", "me/a0g/WmsClient"],
    excluded: ["me/a0g/mixin/", "me/a0g/api/"],
    sinks: new Set([LITERAL, NULL_TO_EMPTY]),
    allow: new Set(["How it works", "Sort", "History", "(empty)", "A→Z", "Z→A"]),
    arrays: ["me/a0g/gui/widgets/InstructionsWidget.LINES"],
  },
  wynnmod: {
    label: "WynnMod",
    jar: /^wynnmod-.*\.jar$/,
    langEntry: "assets/wynnmod/lang/en_us.json",
    tsv: "WynnModの言葉.tsv",
    note: "WynnMod に英語で焼き込まれた文（設定画面の機能・設定の名前と説明、メニュー・統計などの画面、機能の知らせ）。画面の言葉（gui）として読む。ja が空の行はまだ訳していないもの（mod は飛ばす）。{p} には別の行の訳（機能の名前など）が入る。",
    scope: ["com/wynnmod/screen/", "com/wynnmod/feature/", "com/wynnmod/wynncraft/abilitytree/tree/screen/",
      "com/wynnmod/service/announcement/", "com/wynnmod/command/commands/"],
    excluded: ["com/wynnmod/feature/Feature", "com/wynnmod/mixin/"],
    sinks: new Set([LITERAL, NULL_TO_EMPTY, APPEND, HINT,
      "com/wynnmod/util/text/TextBlock.addLine:(Ljava/lang/String;)Lcom/wynnmod/util/text/TextBlock;",
      "com/wynnmod/util/text/TextBlock.addTitle:(Ljava/lang/String;)Lcom/wynnmod/util/text/TextBlock;",
      "com/wynnmod/screen/widget/RelativeContainerWidget$Builder.addTitle:(Ljava/lang/String;)V",
      "com/wynnmod/util/general/McUtils.sendError:(Ljava/lang/String;)V",
      "com/wynnmod/util/general/McUtils.sendFeedback:(Ljava/lang/String;)V",
      "com/wynnmod/util/general/McUtils.sendSuccess:(Ljava/lang/String;)V"]),
    allow: new Set(),
    arrays: [],
    // 設定の名前・説明を拾うクラス（mod は設定画面で名前を読むところで訳す）
    configScope: ["com/wynnmod/feature/", "com/wynnmod/persistent/config/", "com/wynnmod/service/vision/setting/"],
    // 設定の名前・説明を受ける呼び出し（定数のあと最初に来る呼び出しの名前）
    setters: new Set(["setDisplayName", "setDescription", "createTitle"]),
    // キー設定の名前（Minecraft はこれを翻訳キーとして引くので、言葉の訳ファイルに入れる）
    keybind: "com/wynnmod/service/keybind/KeyBindingManager",
    // 文の形の決まりで作られる行（{p} に機能の名前が入る）
    extra: ["{p} Enabled"],
  },
};

// ---- jar を読む ----

function jarPath(mod) {
  const libs = path.join(root, "libs");
  const jars = fs.readdirSync(libs).filter(f => mod.jar.test(f)).sort();
  if (!jars.length) return null;
  return path.join(libs, jars[jars.length - 1]);
}

const inScope = (name, scope, excluded) =>
  !(excluded || []).some(e => e.endsWith("/") ? name.startsWith(e) : name === e) && scope.some(s => name.startsWith(s));

// 表を引く形（BakedWords.key と同じ: 頭の色の印と前後の空白を外す）。英字の言葉が無い文は null
function key(s) {
  if (!/[A-Za-z]/.test(s)) return null;
  const m = s.match(/^((?:§.|\s)*)([\s\S]*?)(\s*)$/);
  return m && m[2] ? m[2] : null;
}

// 設定の名前らしいか（id や定数の名前を外す）
function looksLikeText(s) {
  if (s.includes("{}") || s.includes("\u0001") || /%[sd]/.test(s)) return false; // ログの形・あとで埋める形
  if (/^[a-z][A-Za-z0-9]*$/.test(s)) return false;      // chatNotification のような id
  if (/^[A-Z0-9_]+$/.test(s) && s.length > 1) return false; // START のような定数の名前
  if (/^[\w.\-]+[/:][\w./:\-]*$/.test(s)) return false;      // パス・名前空間つきの名前
  return /[A-Za-z]{2,}/.test(s);
}

function baked(mod, jar) {
  const found = new Map(); // 鍵 → 見つけた場所（クラスの短い名前）の集まり
  const keybinds = [];
  const add = (s, cls) => {
    const k = key(s);
    if (!k) return;
    if (!found.has(k)) found.set(k, new Set());
    found.get(k).add(cls.split("/").pop());
  };
  for (const n of jar.names.filter(n => n.endsWith(".class")).sort()) {
    const name = n.slice(0, -6);
    const rewrite = inScope(name, mod.scope, mod.excluded);
    const config = mod.configScope && inScope(name, mod.configScope, mod.excluded.filter(e => e !== "com/wynnmod/feature/Feature"));
    const kb = mod.keybind && !name.startsWith("com/wynnmod/mixin/");
    if (!rewrite && !config && !kb) continue;
    const c = parseClass(jar.get(n));
    for (const m of c.methods) {
      const code = m.code;
      for (let i = 0; i < code.length; i++) {
        const ins = code[i];
        if (rewrite && ins.op === 178 && mod.arrays.some(a => ins.ref && ins.ref.startsWith(a + ":"))) {
          // 説明の箱の表: 表を作るところ（<clinit>）の文を全部拾う
          for (const mm of c.methods) if (mm.name === "<clinit>") for (const x of mm.code) if (x.ldc !== undefined) add(x.ldc, name);
        }
        if (ins.ldc === undefined) continue;
        const next = code[i + 1];
        if (rewrite && (mod.allow.has(ins.ldc) || (next && next.ref && mod.sinks.has(next.ref)))) {
          add(ins.ldc, name);
          continue;
        }
        // 定数のあと最初の呼び出し（12 命令まで）
        let call = null;
        for (let k = i + 1; k < Math.min(code.length, i + 13); k++) {
          if (code[k].op >= 182 && code[k].op <= 186) { call = code[k]; break; }
        }
        if (!call || !call.ref) continue;
        const [owner, rest] = call.ref.split(".");
        const callName = rest.split(":")[0];
        if (kb && owner === mod.keybind && /^(create|cooldown|singlePress)$/.test(callName)) {
          keybinds.push(ins.ldc);
          continue;
        }
        if (!config || !looksLikeText(ins.ldc)) continue;
        // 機能の名前（親の作り方に渡す）と、選択肢・分類の名前（列挙の作り方に渡す。中身のある列挙は X$1 の作り方）
        const ctor = callName === "<init>" && m.name.startsWith("<")
          && (owner === c.superName || owner === c.name || owner.startsWith(c.name + "$"));
        if (mod.setters.has(callName) || ctor) add(ins.ldc, name);
      }
    }
  }
  for (const e of mod.extra || []) if (!found.has(e)) found.set(e, new Set(["文の形"]));
  return { found, keybinds: [...new Set(keybinds)] };
}

// ---- 書き出す ----

const read = f => JSON.parse(fs.readFileSync(f, "utf8"));
const esc = s => String(s).replace(/\t/g, " ").replace(/\n/g, "\\n");
const writeIfChanged = (f, text) => {
  let old = null;
  try { old = fs.readFileSync(f, "utf8"); } catch { }
  if (old !== text) fs.writeFileSync(f, text);
};

function run(id) {
  const mod = MODS[id];
  const jp = jarPath(mod);
  if (!jp) { console.log(`${mod.label}: libs/ に jar が無いので飛ばします`); return; }
  const jar = readJar(fs.readFileSync(jp));
  const rows = ["種類\t鍵・英語\t見つけた場所\t今の訳"];

  // 翻訳キーの言葉
  const en = JSON.parse(jar.get(mod.langEntry).toString("utf8"));
  const found = mod.fixed ? { found: new Map(mod.fixed.map(e => [e, new Set(["決めた一覧"])])), keybinds: [] } : baked(mod, jar);
  for (const k of found.keybinds) if (!(k in en)) en[k] = k;
  const keys = Object.keys(en).sort();
  const langPath = path.join(outDir, `lang-${id}.json`);
  let old = {};
  try { old = read(langPath); } catch { }
  const lang = {};
  for (const k of keys) lang[k] = typeof old[k] === "string" ? old[k] : "";
  const gone = Object.keys(old).filter(k => !k.startsWith("_") && !(k in en));
  for (const k of gone) lang[k] = old[k];
  if (gone.length) lang["_消えた鍵"] = gone.join(", ");
  writeIfChanged(langPath, JSON.stringify(lang, null, 1) + "\n");
  for (const k of keys) rows.push(`言葉\t${k}\t${esc(en[k])}\t${esc(lang[k])}`);

  // 焼き込みの文
  const guiPath = path.join(outDir, `gui-${id}.json`);
  let oldGui = [];
  try { oldGui = read(guiPath).entries || []; } catch { }
  const oldJa = new Map(oldGui.map(e => [e.en, e.ja || ""]));
  const entries = [...found.found.keys()].map(e => ({ en: e, ja: oldJa.get(e) || "" }));
  const seen = new Set(entries.map(e => e.en));
  const kept = oldGui.filter(e => !seen.has(e.en)); // jar から消えた文も消さない
  writeIfChanged(guiPath, JSON.stringify({ format: 1, note: mod.note, entries: entries.concat(kept) }, null, 1) + "\n");
  for (const e of entries) rows.push(`焼き込み\t${esc(e.en)}\t${[...found.found.get(e.en)].slice(0, 3).join(", ")}\t${esc(e.ja)}`);
  writeIfChanged(path.join(__dirname, mod.tsv), rows.join("\n") + "\n");

  const doneLang = keys.filter(k => lang[k]).length, doneGui = entries.filter(e => e.ja).length;
  console.log(`${path.basename(jp)}: 言葉 ${keys.length} 件（訳あり ${doneLang} 件）・焼き込み ${entries.length} 件（訳あり ${doneGui} 件）`
    + `${gone.length ? `、jar から消えた鍵 ${gone.length} 件` : ""}${kept.length ? `、jar から消えた文 ${kept.length} 件` : ""}`);
  console.log(`  一覧 → tools/${mod.tsv}、訳ファイル → translations/ja_jp/lang-${id}.json・gui-${id}.json`);
}

const wanted = process.argv.slice(2).filter(a => a in MODS);
for (const id of (wanted.length ? wanted : Object.keys(MODS))) run(id);

// version.json（訳ファイルを変換.cjs と同じ書き方）
const vPath = path.join(outDir, "version.json");
let oldV = {};
try { oldV = read(vPath); } catch { }
const files = {};
for (const f of fs.readdirSync(outDir).filter(f => f.endsWith(".json") && f !== "version.json" && !f.startsWith("_")).sort()) {
  files[f] = crypto.createHash("sha256").update(fs.readFileSync(path.join(outDir, f))).digest("hex");
}
const d = new Date();
const today = `${d.getFullYear()}.${String(d.getMonth() + 1).padStart(2, "0")}.${String(d.getDate()).padStart(2, "0")}`;
let n = 1;
const m = String(oldV.version || "").match(/^(\d{4}\.\d{2}\.\d{2})-(\d+)$/);
if (m && m[1] === today) n = Number(m[2]) + (JSON.stringify(oldV.files) === JSON.stringify(files) ? 0 : 1);
writeIfChanged(vPath, JSON.stringify({ format: 1, version: `${today}-${n}`, files }, null, 2) + "\n");
console.log(`version.json ${today}-${n}`);
