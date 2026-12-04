package wynntaro;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import wynntaro.chat.ChatHook;
import wynntaro.collect.Collector;
import wynntaro.dialogue.DialogueBook;
import wynntaro.dialogue.DialogueHook;
import wynntaro.lang.LangTable;
import wynntaro.machine.Keys;
import wynntaro.machine.Machine;
import wynntaro.machine.Shared;

import java.nio.file.Path;

/**
 * wynntaro の入口:
 * 設定と鍵を読む → 訳ファイルの場所を決める → チャット・会話の受け口を Wynntils に登録 →（裏で）機械翻訳の覚えと受け口の DeepL の訳の写しを読む →
 * jar の訳を（無いものだけ）広げる → 訳を読む → 会話の本を作る →（設定がオンなら）GitHub から更新。
 */
public final class Wynntaro implements ClientModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("wynntaro");

    @Override
    public void onInitializeClient() {
        Path config = FabricLoader.getInstance().getConfigDir();
        Settings.load(config.resolve("wynntaro.json"));
        Translations.setDir(config.resolve("wynntaro").resolve("ja_jp"));
        Updater.setup(config.resolve("wynntaro").resolve("update-state.json"), version());
        Keys.load(config.resolve("wynntaro").resolve("keys.json"));
        LOG.info("[wynntaro] {}版で動きます", Collector.available() ? "ふつう" : "送らない");
        // チャット（段 2）: Wynntils がもう起きていればここで登録。まだなら毎ティック試す（MinecraftMixin）
        ChatHook.register();
        // 会話の枠（段 3）も同じ
        DialogueHook.register();

        // 読み込みと更新は裏で（起動を待たせない）
        Thread t = new Thread(() -> {
            try {
                Machine.setup(config.resolve("wynntaro").resolve("machine.json"));
                Shared.setup(config.resolve("wynntaro").resolve("machine-shared.json"));
                Collector.startShared();
                int unpacked = Updater.unpackBundled();
                Translations.reload();
                // jar の訳を広げた・入れ替えたときは、Minecraft が先に古い言葉の訳で言語表を作ったかもしれないので作り直す
                if (unpacked > 0) LangTable.requestRebuild();
                // ここから先の読み直し（更新・設定画面の「読み直す」）では、Wynntils の言葉（言語表）も作り直す。
                // 起動のときの言語表は、Minecraft がこのあと（またはもう）作るので頼まない
                Translations.onReload(LangTable::requestRebuild);
                DialogueBook.get();   // 会話の本を先に作っておく（最初の会話で待たせない）
                // 自動更新がオン、または手元に訳が 1 つも無い（初めて入れた）ときだけ GitHub を見に行く
                if (Settings.get().autoUpdate || Updater.noLocalFiles()) Updater.updateAsync();
            } catch (Throwable e) {
                LOG.warn("[wynntaro] 訳の読み込みに失敗しました: {}", e.toString());
            }
        }, "wynntaro-load");
        t.setDaemon(true);
        t.start();
    }

    public static String version() {
        return FabricLoader.getInstance().getModContainer("wynntaro")
                .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("?");
    }
}
