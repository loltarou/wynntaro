package wynntaro.compat;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * ほかの mod への差し込み（mixin）の関所。mod ごとの mixin 設定ファイルに 1 つずつ付ける。
 *
 * 相手の mod が入っていなければ、その設定ファイルの差し込みを全部使わない。入っていても、差し込む先のクラスのファイルが
 * 見つからなければ（相手の版が変わって名前が違うなど）、その差し込みだけ使わない。どちらもクラスを読み込まずに確かめる
 * （FabricLoader に mod の有無を聞く・クラスのファイルがあるかを見るだけ）。使わないときはログに 1 行だけ書く。
 *
 * 段 6 の続き: 目印の mixin（名前が UiText で始まるもの）を当てるクラスには、当てる直前に BakedRewrite で
 * 焼き込みの英語を訳す口を足す（mod ごとの決まりは BakedRules）。書き換えに失敗したら、そのクラスは元のまま。
 */
public abstract class Gate implements IMixinConfigPlugin {
    private static final Logger LOG = LoggerFactory.getLogger("wynntaro");
    private static final Set<String> TOLD = ConcurrentHashMap.newKeySet();

    private final String modId;
    private final String label;
    /** 焼き込みの英語を訳す決まり（無い mod は null） */
    private final BakedRules.Rules rules;

    protected Gate(String modId, String label, BakedRules.Rules rules) {
        this.modId = modId;
        this.label = label;
        this.rules = rules;
    }

    /** 見る mod の id */
    String modId() {
        return modId;
    }

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        try {
            if (!FabricLoader.getInstance().isModLoaded(modId)) {
                if (TOLD.add(modId)) LOG.info("[wynntaro] {} は入っていないので、{} への手当ては使いません", label, label);
                return false;
            }
            String file = targetClassName.replace('.', '/') + ".class";
            ClassLoader cl = Gate.class.getClassLoader();
            if (cl == null || cl.getResource(file) == null) {
                if (TOLD.add(targetClassName)) {
                    LOG.warn("[wynntaro] {} の版が違うようです（{} が見つかりません）。その部分の訳だけ使いません", label, targetClassName);
                }
                return false;
            }
            return true;
        } catch (Throwable e) {
            if (TOLD.add(mixinClassName)) LOG.warn("[wynntaro] {} への手当てを確かめられないので使いません: {}", label, e.toString());
            return false;
        }
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (rules == null || !isMarker(mixinClassName)) return;
        try {
            BakedRewrite.rewrite(targetClass, rules);
        } catch (Throwable e) {
            if (TOLD.add("rewrite:" + targetClassName)) {
                LOG.warn("[wynntaro] {} の {} に訳す口を足せませんでした（そのクラスは英語のまま）: {}", label, targetClassName, e.toString());
            }
        }
    }

    /** 焼き込みの英語を訳す目印の mixin か（名前が UiText で始まる） */
    static boolean isMarker(String mixinClassName) {
        if (mixinClassName == null) return false;
        String simple = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);
        return simple.startsWith("UiText");
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    /** WynnMod の関所 */
    public static final class ForWynnMod extends Gate {
        public ForWynnMod() {
            super("wynnmod", "WynnMod", BakedRules.WYNNMOD);
        }
    }

    /** Wynnventory の関所 */
    public static final class ForWynnventory extends Gate {
        public ForWynnventory() {
            super("wynnventory", "Wynnventory", null);
        }
    }

    /** WynnMarketSearch の関所 */
    public static final class ForWms extends Gate {
        public ForWms() {
            super("wms", "WynnMarketSearch", BakedRules.WMS);
        }
    }
}
