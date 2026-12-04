// jar（zip）とクラスファイルを、Node だけで読むための部品（ほかのmodの言葉を書き出す.cjs から使う）。
//
// - readJar(ファイル)            … jar の中のファイルの一覧と、名前を指して中身を取り出す関数
// - parseClass(バイト列)          … クラスの名前・インターフェースか・メソッドごとの命令の並び
//   命令は { op, ldc（文字の定数なら文字）, ref（メソッド・フィールドなら "持ち主.名前:形"）} の並び
//
// 外の道具（javap など）は使わない。
const zlib = require("zlib");

// ---- jar ----

function readJar(buf) {
  let eocd = -1;
  for (let i = buf.length - 22; i >= Math.max(0, buf.length - 65557); i--) {
    if (buf.readUInt32LE(i) === 0x06054b50) { eocd = i; break; }
  }
  if (eocd < 0) throw new Error("zip の終わりの印が見つかりません");
  const count = buf.readUInt16LE(eocd + 10);
  let p = buf.readUInt32LE(eocd + 16);
  const entries = new Map();
  for (let n = 0; n < count; n++) {
    if (buf.readUInt32LE(p) !== 0x02014b50) throw new Error("zip の目次が読めません");
    const method = buf.readUInt16LE(p + 10), csize = buf.readUInt32LE(p + 20);
    const nlen = buf.readUInt16LE(p + 28), elen = buf.readUInt16LE(p + 30), clen = buf.readUInt16LE(p + 32);
    const local = buf.readUInt32LE(p + 42);
    const name = buf.toString("utf8", p + 46, p + 46 + nlen);
    entries.set(name, { method, csize, local });
    p += 46 + nlen + elen + clen;
  }
  function get(name) {
    const e = entries.get(name);
    if (!e) throw new Error(name + " が jar の中にありません");
    const lnlen = buf.readUInt16LE(e.local + 26), lelen = buf.readUInt16LE(e.local + 28);
    const data = buf.subarray(e.local + 30 + lnlen + lelen, e.local + 30 + lnlen + lelen + e.csize);
    if (e.method === 0) return data;
    if (e.method === 8) return zlib.inflateRawSync(data);
    throw new Error("知らない縮め方です: " + e.method);
  }
  return { names: [...entries.keys()], get };
}

// ---- クラスファイル ----

// Java の「少し変えた UTF-8」を文字にする
function mutf8(b) {
  let s = "", i = 0;
  while (i < b.length) {
    const a = b[i++];
    if (a < 0x80) s += String.fromCharCode(a);
    else if ((a & 0xe0) === 0xc0) s += String.fromCharCode(((a & 0x1f) << 6) | (b[i++] & 0x3f));
    else { const c = b[i++], d = b[i++]; s += String.fromCharCode(((a & 0x0f) << 12) | ((c & 0x3f) << 6) | (d & 0x3f)); }
  }
  return s;
}

// 命令の長さ（可変のもの（switch・wide）は別に数える）
const LEN = new Array(256).fill(1);
for (const op of [16, 18, 21, 22, 23, 24, 25, 54, 55, 56, 57, 58, 169, 188]) LEN[op] = 2;
for (const op of [17, 19, 20, 132, 178, 179, 180, 181, 182, 183, 184, 187, 189, 192, 193, 198, 199]) LEN[op] = 3;
for (let op = 153; op <= 168; op++) LEN[op] = 3;
for (const op of [185, 186, 200, 201]) LEN[op] = 5;
LEN[197] = 4;

function parseClass(buf) {
  let p = 8;
  const n = buf.readUInt16BE(p); p += 2;
  const cp = new Array(n);
  for (let i = 1; i < n; i++) {
    const tag = buf[p++];
    switch (tag) {
      case 1: { const l = buf.readUInt16BE(p); cp[i] = { tag, s: mutf8(buf.subarray(p + 2, p + 2 + l)) }; p += 2 + l; break; }
      case 3: case 4: cp[i] = { tag }; p += 4; break;
      case 5: case 6: cp[i] = { tag }; p += 8; i++; break;
      case 7: case 8: case 16: case 19: case 20: cp[i] = { tag, a: buf.readUInt16BE(p) }; p += 2; break;
      case 9: case 10: case 11: case 12: case 17: case 18:
        cp[i] = { tag, a: buf.readUInt16BE(p), b: buf.readUInt16BE(p + 2) }; p += 4; break;
      case 15: cp[i] = { tag }; p += 3; break;
      default: throw new Error("知らない定数の種類です: " + tag);
    }
  }
  const utf = i => cp[i].s;
  const className = i => utf(cp[i].a);
  const ref = i => {
    const e = cp[i], nt = cp[e.b];
    return className(e.a) + "." + utf(nt.a) + ":" + utf(nt.b);
  };
  const access = buf.readUInt16BE(p); p += 2;
  const name = className(buf.readUInt16BE(p)); p += 2;
  const superIdx = buf.readUInt16BE(p); p += 2;
  const superName = superIdx ? className(superIdx) : null;
  const ni = buf.readUInt16BE(p); p += 2;
  const interfaces = [];
  for (let i = 0; i < ni; i++) { interfaces.push(className(buf.readUInt16BE(p))); p += 2; }
  const skipAttrs = () => {
    const na = buf.readUInt16BE(p); p += 2;
    for (let i = 0; i < na; i++) { const l = buf.readUInt32BE(p + 2); p += 6 + l; }
  };
  const nf = buf.readUInt16BE(p); p += 2;
  for (let i = 0; i < nf; i++) { p += 6; skipAttrs(); }
  const nm = buf.readUInt16BE(p); p += 2;
  const methods = [];
  for (let i = 0; i < nm; i++) {
    const mname = utf(buf.readUInt16BE(p + 2)), mdesc = utf(buf.readUInt16BE(p + 4));
    p += 6;
    const na = buf.readUInt16BE(p); p += 2;
    let code = [];
    for (let k = 0; k < na; k++) {
      const an = utf(buf.readUInt16BE(p)), l = buf.readUInt32BE(p + 2);
      if (an === "Code") {
        const clen = buf.readUInt32BE(p + 6 + 4);
        code = instructions(buf.subarray(p + 6 + 8, p + 6 + 8 + clen), cp, ref);
      }
      p += 6 + l;
    }
    methods.push({ name: mname, desc: mdesc, code });
  }
  return { name, superName, interfaces, isInterface: (access & 0x0200) !== 0, isEnum: (access & 0x4000) !== 0, methods };
}

function instructions(code, cp, ref) {
  const out = [];
  let pc = 0;
  while (pc < code.length) {
    const op = code[pc];
    const ins = { op };
    let len = LEN[op];
    if (op === 18 || op === 19) {
      const idx = op === 18 ? code[pc + 1] : code.readUInt16BE(pc + 1);
      const c = cp[idx];
      if (c && c.tag === 8) ins.ldc = cp[c.a].s;
    } else if ((op >= 178 && op <= 185) || op === 187 || op === 189 || op === 192) {
      const idx = code.readUInt16BE(pc + 1);
      const c = cp[idx];
      if (c.tag === 7) ins.ref = cp[c.a].s;
      else ins.ref = ref(idx);
    } else if (op === 170) {
      const base = (pc + 4) & ~3;
      const low = code.readInt32BE(base + 4), high = code.readInt32BE(base + 8);
      len = base - pc + 12 + (high - low + 1) * 4;
    } else if (op === 171) {
      const base = (pc + 4) & ~3;
      const npairs = code.readInt32BE(base + 4);
      len = base - pc + 8 + npairs * 8;
    } else if (op === 196) {
      len = code[pc + 1] === 132 ? 6 : 4;
    }
    out.push(ins);
    pc += len;
  }
  return out;
}

module.exports = { readJar, parseClass, mutf8 };
