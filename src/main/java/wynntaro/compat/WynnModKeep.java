package wynntaro.compat;

import java.util.List;
import java.util.regex.Pattern;

/**
 * WynnMod が英語のまま読んで見分けている文（jar で確かめたもの。WynnMod 2.4.3 の RaidState）。
 * WynnMod が入っている間は、これらの文の入ったチャットとタイトルを訳さずに英語のまま残す
 * （討伐戦の終わり・かかった時間・もらった経験値を WynnMod が数えられるように）。
 *
 * - タイトル: 「Raid Completed」「Raid Failed」を含むか（onTitle）
 * - チャット: 「Raid Completed!」「Raid Failed!」と、そのあとの「Time Elapsed: 分:秒」、「Hover for more … Combat Experience」
 *   （raidEndData・onChat）
 * - チャット: 「○○ has chosen the ○○ buff!」（BUFF_TAKEN_PATTERN。誰がどの強化を取ったか）
 * - チャット: 「（アイコン）○○ would like to start ○○!」（RAID_START_PATTERN。パーティーの討伐戦を始める誘い）
 */
public final class WynnModKeep {
    private static final List<Pattern> KEEP = List.of(
            Pattern.compile("Raid Completed"),
            Pattern.compile("Raid Failed"),
            Pattern.compile("Time Elapsed: ?\\d{0,2}:\\d{0,2}"),
            Pattern.compile("Hover for more\\D*\\d.*Combat Experience", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\S has chosen the .+? buff!"),
            Pattern.compile("\\s+[^:]+?\\s+would like to start\\s+.+?!\\s*$"));

    private WynnModKeep() {}

    /** 文（色の印を外した形）が WynnMod の見分けに使われるものか */
    public static boolean matches(String plain) {
        if (plain == null || plain.isEmpty()) return false;
        for (Pattern p : KEEP) if (p.matcher(plain).find()) return true;
        return false;
    }

    /** WynnMod が入っていて、この文を英語のまま残すか */
    public static boolean keep(String plain) {
        return OtherMod.WYNNMOD.present() && matches(plain);
    }
}
