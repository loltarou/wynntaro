package wynntaro.compat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import wynntaro.lang.LangTable;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 段 6 の続きの確かめ: 焼き込みの英語を訳す決まり（BakedWords・BakedRules・BakedRewrite）と、
 * 手元の jar（libs/ の WynnMod・WynnMarketSearch）を本当に書き換えてみた結果、道具が書き出した訳ファイル。
 *
 * jar の確かめでは、書き換えたクラスがどれも ASM の検査を通ること、目印の mixin の並びと書き換わるクラスが同じこと、
 * WynnMod が英語で見分ける文（Raid Completed など）や取引所に送る「cancel」には訳す口が付かないこと、
 * 訳す口を通る文がどれも訳ファイル（gui-wynnmod.json・gui-wms.json）に載っていることを見る。
 */
public final class BakedCheck {
    private static int passed;

    private BakedCheck() {}

    private static void eq(Object want, Object got, String what) {
        if (want == null ? got != null : !want.equals(got)) {
            throw new AssertionError(what + ": 期待 <" + want + "> 実際 <" + got + ">");
        }
        passed++;
    }

    public static int run() throws Exception {
        passed = 0;
        words();
        rules();
        synthetic();
        late();
        Path ja = Path.of("translations", "ja_jp");
        real(BakedRules.WYNNMOD, "wynnmod-", "wynnmod",
                List.of("wynntaro/compat/mixin/wynnmod/UiTextMixin", "wynntaro/compat/mixin/wynnmod/UiTextInterfaceMixin"), ja);
        real(BakedRules.WMS, "wms-", "wms", List.of("wynntaro/compat/mixin/wms/UiTextMixin"), ja);
        return passed;
    }

    private static void words() {
        Map<String, String> m = Map.of("Repair Items!", "修理して！", "Sort", "並べ替え", "send to chat", "チャットに送る");
        eq("§3修理して！", BakedWords.translate("§3Repair Items!", m::get), "頭の色の印は残して訳す");
        eq("  並べ替え ", BakedWords.translate("  Sort ", m::get), "前後の空白は残して訳す");
        eq(null, BakedWords.translate("Unknown", m::get), "訳が無ければ null");
        eq(null, BakedWords.translate("12", s -> "x"), "英字の言葉の無い文は引かない");
        eq(null, BakedWords.translate("A→Z", s -> null), "訳の無い記号まじりの文");
        eq(null, BakedWords.translate(null, m::get), "無い文");
        eq(null, BakedWords.translate("Sort", s -> "Sort"), "訳が原文と同じなら置き換えない");
        eq("Hello", BakedWords.key("§a§l Hello  "), "表を引く形（頭の色の印と空白を外す）");
        eq(null, BakedWords.key("::"), "引かない文の形");
        String[][] table = {{"LMB", "send to chat"}, {"ESC", "cancel"}};
        String[][] out = BakedWords.lines(table, m::get);
        eq("チャットに送る", out[0][1], "説明の箱の表を訳す");
        eq("cancel", out[1][1], "訳の無い行はそのまま");
        eq("send to chat", table[0][1], "元の表は変えない");
        eq(true, BakedWords.lines(table, s -> null) == table, "どれも訳が無ければ元の表のまま");
    }

    private static void rules() {
        eq(false, BakedRules.WYNNMOD.inScope("com/wynnmod/feature/Feature"), "機能の探す欄（Feature）は書き換えない");
        eq(true, BakedRules.WYNNMOD.inScope("com/wynnmod/feature/item/RepairNotificationFeature"), "機能の知らせは書き換える");
        eq(true, BakedRules.WYNNMOD.inScope("com/wynnmod/feature/FeatureManager"), "Feature と名前が似ているだけのクラス");
        eq(false, BakedRules.WYNNMOD.inScope("com/wynnmod/wynncraft/raid/RaidState"), "討伐戦の見分けは書き換えない");
        eq(false, BakedRules.WYNNMOD.inScope("com/wynnmod/mixin/events/ContainerEvents"), "WynnMod の mixin は書き換えない");
        eq(false, BakedRules.WMS.inScope("me/a0g/mixin/client/ChatHudMixin"), "WynnMarketSearch のチャットの見分けは書き換えない");
        eq(false, BakedRules.WMS.inScope("me/a0g/api/WynnItem"), "WynnMarketSearch の中身は書き換えない");
        eq(true, BakedRules.WMS.inScope("me/a0g/gui/SearchGuiScreen"), "検索の画面は書き換える");
        eq(true, Gate.isMarker("wynntaro.compat.mixin.wynnmod.UiTextMixin"), "目印の mixin");
        eq(true, Gate.isMarker("wynntaro.compat.mixin.wynnmod.UiTextInterfaceMixin"), "目印の mixin（インターフェース）");
        eq(false, Gate.isMarker("wynntaro.compat.mixin.wynnmod.DrawItemTooltipMixin"), "ほかの mixin では書き換えない");
        eq(List.of("lang-wynntils.json"), LangTable.files(false, false, false), "どの手当てもオフなら Wynntils の言葉だけ");
        eq(List.of("lang-wynntils.json", "lang-wynnventory.json", "lang-wms.json", "lang-wynnmod.json"),
                LangTable.files(true, true, true), "手当てがオンの mod の言葉を重ねる");
        eq(List.of("lang-wynntils.json", "lang-wms.json"), LangTable.files(false, true, false), "WynnMarketSearch だけオン");
    }

    /** 手で作ったクラスで、足す場所と足さない場所 */
    private static void synthetic() {
        ClassNode cn = new ClassNode();
        cn.version = Opcodes.V21;
        cn.access = Opcodes.ACC_PUBLIC;
        cn.name = "com/wynnmod/screen/Sample";
        cn.superName = "java/lang/Object";
        MethodNode m = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "build", "()V", null, null);
        m.instructions.add(new LdcInsnNode("Hello"));
        m.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "net/minecraft/class_2561", "method_43470",
                "(Ljava/lang/String;)Lnet/minecraft/class_5250;", true));
        m.instructions.add(new InsnNode(Opcodes.POP));
        m.instructions.add(new LdcInsnNode("Raid Completed"));
        m.instructions.add(new LdcInsnNode("x"));
        m.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/String", "contains",
                "(Ljava/lang/CharSequence;)Z", false));
        m.instructions.add(new InsnNode(Opcodes.POP));
        m.instructions.add(new InsnNode(Opcodes.RETURN));
        m.maxStack = 2;
        cn.methods.add(m);
        eq(1, BakedRewrite.rewrite(cn, BakedRules.WYNNMOD), "文字の定数を Component.literal に渡すところだけ訳す口を足す");
        AbstractInsnNode after = m.instructions.getFirst().getNext();
        eq(BakedRules.HELPER + ".wynnmod", after instanceof MethodInsnNode mi ? mi.owner + "." + mi.name : null, "足した呼び出し");
        eq(Opcodes.CHECKCAST, after.getNext().getOpcode(), "戻りを文字に直す");
        eq(0, BakedRewrite.rewrite(cn, BakedRules.WYNNMOD), "2 回書き換えない");
        cn.name = "com/wynnmod/wynncraft/raid/Sample";
        eq(0, BakedRewrite.rewrite(cn, BakedRules.WMS), "決まりの外のクラスは書き換えない");

        // 機能の名前を探す欄にそのまま入れる所（ConfigScreen の setSearch）には付けない。画面に出す所には付ける
        ClassNode cs = new ClassNode();
        cs.version = Opcodes.V21;
        cs.access = Opcodes.ACC_PUBLIC;
        cs.name = "com/wynnmod/screen/config/SampleScreen";
        cs.superName = "java/lang/Object";
        MethodNode s = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "open", "(Lcom/wynnmod/feature/Feature;)V", null, null);
        s.instructions.add(new org.objectweb.asm.tree.VarInsnNode(Opcodes.ALOAD, 0));
        s.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "com/wynnmod/feature/Feature", "getDisplayName", "()Ljava/lang/String;", false));
        s.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "com/wynnmod/screen/config/widget/FeatureEntryList", "setSearch",
                "(Ljava/lang/String;)V", false));
        s.instructions.add(new org.objectweb.asm.tree.VarInsnNode(Opcodes.ALOAD, 0));
        s.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "com/wynnmod/feature/Feature", "getDisplayName", "()Ljava/lang/String;", false));
        s.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "net/minecraft/class_2561", "method_43470",
                "(Ljava/lang/String;)Lnet/minecraft/class_5250;", true));
        s.instructions.add(new InsnNode(Opcodes.POP));
        s.instructions.add(new InsnNode(Opcodes.RETURN));
        s.maxStack = 1;
        s.maxLocals = 1;
        cs.methods.add(s);
        eq(1, BakedRewrite.rewrite(cs, BakedRules.WYNNMOD), "探す欄に入れる名前には付けず、画面に出す名前にだけ付ける");
        AbstractInsnNode first = s.instructions.get(1);
        eq("setSearch", first.getNext() instanceof MethodInsnNode mi ? mi.name : null, "setSearch の前はそのまま");

        // コンストラクタの中: 訳を読み込む前に動くので、描くときに訳す部品にする
        ClassNode ci = new ClassNode();
        ci.version = Opcodes.V21;
        ci.access = Opcodes.ACC_PUBLIC;
        ci.name = "com/wynnmod/feature/raid/SampleFeature";
        ci.superName = "java/lang/Object";
        MethodNode init = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.instructions.add(new org.objectweb.asm.tree.VarInsnNode(Opcodes.ALOAD, 0));
        init.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false));
        init.instructions.add(new LdcInsnNode("KILL CORES"));
        init.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "net/minecraft/class_2561", "method_43470",
                "(Ljava/lang/String;)Lnet/minecraft/class_5250;", true));
        init.instructions.add(new LdcInsnNode(" more"));
        init.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "net/minecraft/class_5250", "method_27693",
                "(Ljava/lang/String;)Lnet/minecraft/class_5250;", false));
        init.instructions.add(new InsnNode(Opcodes.POP));
        init.instructions.add(new LdcInsnNode("View"));
        init.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "net/minecraft/class_2561", "method_30163",
                "(Ljava/lang/String;)Lnet/minecraft/class_2561;", true));
        init.instructions.add(new InsnNode(Opcodes.POP));
        init.instructions.add(new InsnNode(Opcodes.RETURN));
        init.maxStack = 2;
        init.maxLocals = 1;
        ci.methods.add(init);
        eq(3, BakedRewrite.rewrite(ci, BakedRules.WYNNMOD), "コンストラクタの中の文字部品を 3 か所とも描くときに訳す部品にする");
        List<String> seq = new ArrayList<>();
        for (AbstractInsnNode in = init.instructions.getFirst(); in != null; in = in.getNext()) {
            if (in instanceof MethodInsnNode mi) seq.add(mi.name);
            else if (in.getOpcode() == Opcodes.CHECKCAST) seq.add("cast:" + ((org.objectweb.asm.tree.TypeInsnNode) in).desc);
        }
        eq(List.of("<init>", "method_43470", "wynnmodLate", "cast:net/minecraft/class_5250",
                        "wynnmodLateText", "cast:net/minecraft/class_2561", "method_10852",
                        "method_30163", "wynnmodLate", "cast:net/minecraft/class_2561"), seq,
                "literal の戻りを替え、append(String) は append(Component) に付け替える");
        try {
            new Analyzer<>(new BasicVerifier()).analyze(ci.name, init);
            passed++;
        } catch (Exception e) {
            throw new AssertionError("書き換えたコンストラクタが ASM の検査を通りません: " + e);
        }
        eq(0, BakedRewrite.rewrite(ci, BakedRules.WYNNMOD), "コンストラクタの中も 2 回書き換えない");
        eq(true, wrapped(init.instructions.get(2), BakedRules.WYNNMOD), "確かめの見分け: literal の戻りを替えた所");
    }

    /** 描くときに訳す部品と、かけらごとの訳 */
    private static void late() {
        Map<String, String> m = Map.of("Click", "押す", "here", "ここ", "View", "見る");
        eq(List.of("押す", " ", "ここ"), BakedText.pieces(List.of("Click", " ", "here"), m::get), "英字のかけらを全部訳せればかけらごとに訳す");
        eq(null, BakedText.pieces(List.of("Click", " ", "Steve"), m::get), "1 つでも訳せなければ訳さない（色や押したときの動きを消さない）");
        eq(null, BakedText.pieces(List.of("12", " / ", "30"), m::get), "英字のかけらが無ければ訳さない");

        net.minecraft.network.chat.MutableComponent c = (net.minecraft.network.chat.MutableComponent)
                BakedText.wynnmodLate(net.minecraft.network.chat.Component.literal("View"));
        eq(true, c.getContents() instanceof BakedText.LateText, "文字だけの部品を描くときに訳す部品にする");
        eq("View", c.getString(), "WynnMod が入っていなければ英語のまま");
        eq(true, c.getContents() instanceof net.minecraft.network.chat.contents.PlainTextContents p
                && p.codec() == net.minecraft.network.chat.contents.PlainTextContents.MAP_CODEC, "書き出しは文字だけの部品と同じ形");
        net.minecraft.network.chat.MutableComponent styled = net.minecraft.network.chat.Component.literal("View")
                .withStyle(net.minecraft.ChatFormatting.RED);
        eq(true, BakedText.wynnmodLate(styled) == styled, "色の付いた部品はそのまま（コンストラクタの literal の戻りには色が無い）");
        Object t = BakedText.wynnmodLateText(" more");
        eq(" more", t instanceof net.minecraft.network.chat.Component comp ? comp.getString() : null, "append に渡す文字も部品にする");
        eq(BakedText.wynnmodLate(net.minecraft.network.chat.Component.literal("View")), c, "同じ文の部品は同じとみなす");
    }

    /** jar の中で、keepFor の呼び出しのすぐ前に訳す口が付いていないか（付いていたら探す欄・比べ合わせが崩れる） */
    private static void keptPlain(ClassNode cn, BakedRules.Rules rules) {
        for (MethodNode m : cn.methods) {
            for (AbstractInsnNode in = m.instructions.getFirst(); in != null; in = in.getNext()) {
                if (!(in instanceof MethodInsnNode mi) || !rules.keepFor().contains(mi.owner + "." + mi.name + mi.desc)) continue;
                AbstractInsnNode prev = in.getPrevious();
                while (prev != null && prev.getOpcode() < 0) prev = prev.getPrevious();
                if (prev != null && prev.getOpcode() == Opcodes.CHECKCAST) {
                    AbstractInsnNode p2 = prev.getPrevious();
                    if (p2 instanceof MethodInsnNode h && h.owner.equals(BakedRules.HELPER)) {
                        throw new AssertionError("英語のまま渡す所に訳す口が付きました: " + cn.name + "." + m.name + " → " + mi.name);
                    }
                }
            }
        }
    }

    /** 手元の jar を書き換えてみる（jar が無ければ飛ばす） */
    private static void real(BakedRules.Rules rules, String jarPrefix, String id, List<String> markers, Path ja) throws Exception {
        Path jar = findJar(jarPrefix);
        if (jar == null) {
            System.out.println("（libs/ に " + rules.label() + " の jar が無いので、jar の確かめは飛ばします）");
            return;
        }
        Set<String> changed = new TreeSet<>();
        Set<String> keys = new TreeSet<>();
        int sites = 0;
        boolean linesWrapped = false;
        boolean keptChecked = false;
        try (ZipFile z = new ZipFile(jar.toFile())) {
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                String n = e.getName();
                if (!n.endsWith(".class")) continue;
                String name = n.substring(0, n.length() - 6);
                ClassNode cn = new ClassNode();
                try (InputStream in = z.getInputStream(e)) {
                    new ClassReader(in.readAllBytes()).accept(cn, 0);
                }
                int k = BakedRewrite.rewrite(cn, rules);
                if (!rules.inScope(name)) {
                    if (k != 0) throw new AssertionError("決まりの外のクラスを書き換えました: " + name);
                    continue;
                }
                if (k == 0) continue;
                keptPlain(cn, rules);
                if (name.equals("com/wynnmod/screen/config/ConfigScreen")) keptChecked = true;
                changed.add(name);
                sites += k;
                for (MethodNode m : cn.methods) {
                    if (m.instructions.size() > 0) new Analyzer<>(new BasicVerifier()).analyze(cn.name, m);
                    for (AbstractInsnNode in = m.instructions.getFirst(); in != null; in = in.getNext()) {
                        if (!wrapped(in, rules)) continue;
                        if (in instanceof LdcInsnNode ldc && ldc.cst instanceof String s) {
                            if (s.contains("Raid Completed") || s.contains("Raid Failed") || s.contains("Time Elapsed")
                                    || s.contains("Combat Experience")) {
                                throw new AssertionError("WynnMod の見分けに使う文に訳す口が付きました: " + name + " " + s);
                            }
                            if (s.equals("cancel") && name.equals("me/a0g/gui/SearchGuiScreen")) {
                                throw new AssertionError("取引所に送る cancel に訳す口が付きました");
                            }
                            String key = BakedWords.key(s);
                            if (key != null) keys.add(key);
                        }
                        if (in instanceof FieldInsnNode) linesWrapped = true;
                    }
                }
                ClassWriter w = new ClassWriter(0);
                cn.accept(w);
                new ClassReader(w.toByteArray()).accept(new ClassNode(), 0);
            }
        }
        eq(true, sites > 0, rules.label() + " に訳す口を足す所がある（" + changed.size() + " クラス・" + sites + " か所）");
        passed++; // 書き換えたクラスがどれも ASM の検査を通った
        Set<String> listed = new TreeSet<>();
        for (String mk : markers) listed.addAll(targets(mk));
        Set<String> missing = new TreeSet<>(changed);
        missing.removeAll(listed);
        Set<String> extra = new TreeSet<>(listed);
        extra.removeAll(changed);
        eq(Set.of(), missing, rules.label() + " の目印の mixin に足りないクラス");
        eq(Set.of(), extra, rules.label() + " の目印の mixin の余分なクラス（版が違う？）");
        if (rules == BakedRules.WMS) eq(true, linesWrapped, "説明の箱の表を読むところに訳す口がある");
        if (rules == BakedRules.WYNNMOD) eq(true, keptChecked, "設定画面（ConfigScreen）の探す欄に入れる名前は英語のまま（jar で見た）");

        // 訳ファイル
        Path gui = ja.resolve("gui-" + id + ".json");
        Path lang = ja.resolve("lang-" + id + ".json");
        eq(true, Files.exists(gui) && Files.exists(lang), rules.label() + " の訳ファイルがある");
        Set<String> ens = new HashSet<>();
        JsonObject g = JsonParser.parseString(Files.readString(gui, StandardCharsets.UTF_8)).getAsJsonObject();
        for (JsonElement e : g.getAsJsonArray("entries")) ens.add(e.getAsJsonObject().get("en").getAsString());
        Set<String> notListed = new TreeSet<>(keys);
        notListed.removeAll(ens);
        eq(Set.of(), notListed, rules.label() + " の訳す口を通る文が gui-" + id + ".json に載っている");
        for (String a : rules.allow()) eq(true, ens.contains(a), "直に描く文「" + a + "」が載っている");
        Map<String, String> enUs = langOf(jar, id);
        JsonObject l = JsonParser.parseString(Files.readString(lang, StandardCharsets.UTF_8)).getAsJsonObject();
        for (String k : enUs.keySet()) {
            if (!l.has(k)) throw new AssertionError("lang-" + id + ".json に鍵がありません: " + k);
        }
        passed++;
        JsonObject v = JsonParser.parseString(Files.readString(ja.resolve("version.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        eq(true, v.getAsJsonObject("files").has("gui-" + id + ".json") && v.getAsJsonObject("files").has("lang-" + id + ".json"),
                "version.json に " + rules.label() + " の訳ファイルが載っている");
        System.out.println(rules.label() + ": 訳す口 " + sites + " か所（" + changed.size() + " クラス）、焼き込みの文 "
                + ens.size() + " 件・言葉 " + l.size() + " 件の訳ファイル");
    }

    private static boolean wrapped(AbstractInsnNode in, BakedRules.Rules rules) {
        if (in instanceof MethodInsnNode) return false;
        AbstractInsnNode next = in.getNext();
        while (next != null && next.getOpcode() < 0) next = next.getNext();
        // 訳す口（helper）か、コンストラクタの中で描くときに訳す部品にする口（helperLateText）が続く
        if (next instanceof MethodInsnNode mi && mi.owner.equals(BakedRules.HELPER) && mi.name.startsWith(rules.helperName())) return true;
        // コンストラクタの中: 文字部品を作る呼び出しのあとに、描くときに訳す部品にする口（helperLate）が続く
        if (!(next instanceof MethodInsnNode sink)) return false;
        AbstractInsnNode after = sink.getNext();
        while (after != null && after.getOpcode() < 0) after = after.getNext();
        return after instanceof MethodInsnNode h && h.owner.equals(BakedRules.HELPER)
                && h.name.equals(rules.helperName() + BakedRules.LATE_SUFFIX);
    }

    /** 目印の mixin の @Mixin(targets = …) を、組み立てたクラスから読む */
    private static List<String> targets(String mixin) throws Exception {
        List<String> out = new ArrayList<>();
        try (InputStream in = BakedCheck.class.getClassLoader().getResourceAsStream(mixin + ".class")) {
            if (in == null) throw new AssertionError(mixin + " がありません");
            ClassNode cn = new ClassNode();
            new ClassReader(in.readAllBytes()).accept(cn, 0);
            List<AnnotationNode> all = new ArrayList<>();
            if (cn.invisibleAnnotations != null) all.addAll(cn.invisibleAnnotations);
            if (cn.visibleAnnotations != null) all.addAll(cn.visibleAnnotations);
            for (AnnotationNode a : all) {
                if (!a.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;") || a.values == null) continue;
                for (int i = 0; i < a.values.size(); i += 2) {
                    if (!"targets".equals(a.values.get(i))) continue;
                    Object val = a.values.get(i + 1);
                    if (val instanceof List<?> list) for (Object o : list) out.add(o.toString().replace('.', '/'));
                    else out.add(val.toString().replace('.', '/'));
                }
            }
        }
        return out;
    }

    private static Path findJar(String prefix) throws Exception {
        Path libs = Path.of("libs");
        if (!Files.isDirectory(libs)) return null;
        Path best = null;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(libs, prefix + "*.jar")) {
            for (Path p : ds) if (best == null || p.getFileName().toString().compareTo(best.getFileName().toString()) > 0) best = p;
        }
        return best;
    }

    private static Map<String, String> langOf(Path jar, String id) throws Exception {
        Map<String, String> out = new HashMap<>();
        try (ZipFile z = new ZipFile(jar.toFile())) {
            ZipEntry e = z.getEntry("assets/" + id + "/lang/en_us.json");
            if (e == null) return out;
            try (InputStream in = z.getInputStream(e)) {
                JsonObject o = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                for (Map.Entry<String, JsonElement> x : o.entrySet()) out.put(x.getKey(), x.getValue().getAsString());
            }
        }
        return out;
    }
}
