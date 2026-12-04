package wynntaro.compat;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

/**
 * ほかの mod のクラスに、焼き込みの英語を訳す口（BakedText）の呼び出しを足す（段 6 の続き）。
 * mixin の関所（Gate）の preApply から、目印の mixin（UiTextMixin）を当てるクラスにだけ使う。
 *
 * 足すのは「値を受けて、同じ型の値を返す」呼び出し 1 つと型の確かめ（CHECKCAST）だけなので、スタックの形も
 * 飛び先も変わらない（フレームの書き直しは要らない）。コンストラクタの中だけは、append(String) を append(Component) に
 * 付け替えることもある（文字を部品にしてから渡すので、スタックの形は同じ）。訳す口は、訳が無い・手当てがオフ・原文を見るキーを押している・
 * 失敗したときは、受けた値をそのまま返す。Minecraft のクラスは使わない（関所の中で使うため）。
 */
public final class BakedRewrite {
    private BakedRewrite() {}

    /** クラスを書き換えて、足した数を返す。scope の外なら何もしない */
    public static int rewrite(ClassNode cn, BakedRules.Rules r) {
        if (cn == null || r == null || !r.inScope(cn.name)) return 0;
        int n = 0;
        for (MethodNode m : cn.methods) {
            if (m.instructions == null || m.instructions.size() == 0) continue;
            n += rewrite(cn.name, m, r);
        }
        return n;
    }

    private static int rewrite(String owner, MethodNode m, BakedRules.Rules r) {
        InsnList list = m.instructions;
        int n = 0;
        boolean ctor = m.name.equals("<init>") || m.name.equals("<clinit>");
        for (AbstractInsnNode in = list.getFirst(); in != null; in = in.getNext()) {
            Type type = null;
            if (ctor && in instanceof LdcInsnNode && sinkFollows(in, r)) {
                // コンストラクタの中: 訳を読み込む前に動くので、ここで訳さず「描くときに訳す部品」にする
                AbstractInsnNode done = late(list, in, (MethodInsnNode) real(in.getNext()), r);
                if (done != null) {
                    in = done;
                    n++;
                    continue;
                }
                if (lateHandled((MethodInsnNode) real(in.getNext()), r)) continue;
            }
            if (in instanceof LdcInsnNode ldc && ldc.cst instanceof String s) {
                if (r.allow().contains(s) || sinkFollows(in, r)) type = Type.getType(String.class);
            } else if (in instanceof MethodInsnNode mi && !mi.owner.equals(BakedRules.HELPER)) {
                Type ret = Type.getReturnType(mi.desc);
                if (ret.getSort() == Type.OBJECT && Type.getArgumentTypes(mi.desc).length == 0
                        && r.getters().matches(mi.owner, mi.name, mi.desc, owner)) {
                    type = ret;
                }
            } else if (in instanceof FieldInsnNode fi && fi.getOpcode() == Opcodes.GETSTATIC
                    && r.arrays().contains(fi.owner + "." + fi.name + fi.desc)) {
                type = Type.getType(fi.desc);
            }
            if (type == null || alreadyWrapped(in, r) || keptFollows(in, r)) continue;
            MethodInsnNode call = new MethodInsnNode(Opcodes.INVOKESTATIC, BakedRules.HELPER, r.helperName(),
                    BakedRules.HELPER_DESC, false);
            TypeInsnNode cast = new TypeInsnNode(Opcodes.CHECKCAST, type.getInternalName());
            list.insert(in, call);
            list.insert(call, cast);
            in = cast;
            n++;
        }
        return n;
    }

    /**
     * コンストラクタの中の「文字の定数 → 文字部品を作る呼び出し」を、描くときに訳す部品にする。
     * 書き換えたら最後に足した命令を返す。この形でない（ほかの呼び出し・もう書き換えた）なら null。
     */
    private static AbstractInsnNode late(InsnList list, AbstractInsnNode ldc, MethodInsnNode sink, BakedRules.Rules r) {
        String id = sink.owner + "." + sink.name + sink.desc;
        if (BakedRules.LATE_RESULT.contains(id)) {
            // Component.literal("…") の戻りを、同じ文を描くときに訳す部品に替える
            if (lateHandled(sink, r)) return null;
            MethodInsnNode call = new MethodInsnNode(Opcodes.INVOKESTATIC, BakedRules.HELPER,
                    r.helperName() + BakedRules.LATE_SUFFIX, BakedRules.HELPER_DESC, false);
            TypeInsnNode cast = new TypeInsnNode(Opcodes.CHECKCAST, Type.getReturnType(sink.desc).getInternalName());
            list.insert(sink, call);
            list.insert(call, cast);
            return cast;
        }
        if (BakedRules.LATE_APPEND.equals(id)) {
            // 部品.append("…") を 部品.append(描くときに訳す部品) に替える（スタックの形は同じ）
            MethodInsnNode call = new MethodInsnNode(Opcodes.INVOKESTATIC, BakedRules.HELPER,
                    r.helperName() + BakedRules.LATE_TEXT_SUFFIX, BakedRules.HELPER_DESC, false);
            TypeInsnNode cast = new TypeInsnNode(Opcodes.CHECKCAST, BakedRules.COMPONENT_TYPE);
            list.insert(ldc, call);
            list.insert(call, cast);
            sink.name = BakedRules.APPEND_COMPONENT_NAME;
            sink.desc = BakedRules.APPEND_COMPONENT_DESC;
            return sink;
        }
        return null;
    }

    /** 文字部品を作る呼び出しのすぐ後ろに、もう描くときに訳す口が付いているか */
    private static boolean lateHandled(MethodInsnNode sink, BakedRules.Rules r) {
        AbstractInsnNode next = real(sink.getNext());
        return next instanceof MethodInsnNode mi && mi.owner.equals(BakedRules.HELPER)
                && mi.name.equals(r.helperName() + BakedRules.LATE_SUFFIX);
    }

    /** 次の命令（印・行番号を飛ばす）が、文字を受ける呼び出しか */
    private static boolean sinkFollows(AbstractInsnNode in, BakedRules.Rules r) {
        AbstractInsnNode next = real(in.getNext());
        if (!(next instanceof MethodInsnNode mi)) return false;
        return r.sinks().contains(mi.owner + "." + mi.name + mi.desc);
    }

    /** 次の命令が、英語のまま渡すべき呼び出し（探す欄・比べ合わせ。keepFor）か */
    private static boolean keptFollows(AbstractInsnNode in, BakedRules.Rules r) {
        AbstractInsnNode next = real(in.getNext());
        return next instanceof MethodInsnNode mi && r.keepFor().contains(mi.owner + "." + mi.name + mi.desc);
    }

    /** もう訳す口を通しているか（2 回書き換えないように） */
    private static boolean alreadyWrapped(AbstractInsnNode in, BakedRules.Rules r) {
        AbstractInsnNode next = real(in.getNext());
        return next instanceof MethodInsnNode mi && mi.owner.equals(BakedRules.HELPER) && mi.name.startsWith(r.helperName());
    }

    private static AbstractInsnNode real(AbstractInsnNode in) {
        while (in != null && in.getOpcode() < 0) in = in.getNext();
        return in;
    }
}
