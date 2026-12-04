// wynntaro が手当てしている mod（Wynntils・Mod Menu・WynnMod・Wynnventory・WynnMarketSearch）に、
// libs/ に置いた版より新しい版（Minecraft 1.21.11・Fabric 向け）が Modrinth に出ていないかを見る。
//   node tools/連携MODの更新を見る.cjs
// 見るだけで、何も入れ替えない。新しい版があれば、名前・版・出た日と、変更点の先頭を数行出す。
const fs = require("fs"), path = require("path");
const LIBS = path.join(__dirname, "..", "libs");
const MC = "1.21.11";
// Modrinth の名前と、libs/ の jar の名前の頭
const MODS = [
  { slug: "wynntils", file: /^wynntils-(.+?)-fabric/ },
  { slug: "modmenu", file: /^modmenu-(.+?)\.jar$/ },
  { slug: "wynnmod", file: /^wynnmod-(.+?)\.jar$/ },
  { slug: "wynnventory", file: /^wynnventory-(.+?)-fabric/ },
  { slug: "wynnmarketsearch", file: /^wms-(.+?)\+/ },
];

(async () => {
  const libs = fs.readdirSync(LIBS);
  let any = false;
  for (const m of MODS) {
    const jar = libs.find(f => m.file.test(f));
    const have = jar ? m.file.exec(jar)[1] : null;
    const q = `game_versions=${encodeURIComponent(JSON.stringify([MC]))}&loaders=${encodeURIComponent(JSON.stringify(["fabric"]))}`;
    const res = await fetch(`https://api.modrinth.com/v2/project/${m.slug}/version?${q}`, { headers: { "User-Agent": "wynntaro-tools" } });
    if (!res.ok) { console.log(`${m.slug}: 調べられませんでした（${res.status}）`); continue; }
    const vers = await res.json();
    // libs の版より後に出たもの（libs の版が一覧に無ければ、いちばん新しいものだけ）
    const at = vers.findIndex(v => v.version_number.includes(have));
    const newer = at < 0 ? vers.slice(0, 1) : vers.slice(0, at);
    if (!newer.length) { console.log(`${m.slug}: 変わりなし（${have}）`); continue; }
    any = true;
    console.log(`${m.slug}: 手元 ${have ?? "なし"} → 新しい版 ${newer.length} 件`);
    for (const v of newer.slice(0, 5)) {
      const log = (v.changelog || "").split("\n").map(s => s.trim()).filter(Boolean).slice(0, 4).join(" / ");
      console.log(`  ${v.version_number}（${v.date_published.slice(0, 10)}、${v.version_type}）${log ? "  " + log.slice(0, 300) : ""}`);
    }
  }
  if (any) console.log("→ 新しい版で wynntaro の手当て（訳す口）がずれていないか、libs/ を入れ替えて組み立てて確かめる");
})();
