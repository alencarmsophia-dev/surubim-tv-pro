package app.surubim.tv;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Filtro silencioso ultra-amplo e de alta precisão (v2) na organização do catálogo:
 * - Remove legendados em PT/EN/ES/FR/JP/KR, abreviações curtas, variações e erros de digitação
 * - Remove adultos/+18 em PT/EN/ES/FR/IT/DE, canais, estúdios, abreviações e variantes
 * - Protege títulos dublados normais (Lego, O Legado, A Lenda, Hotel Transilvânia, Hot Wheels, Análise, Futebol Amador)
 */
public final class ContentFilter {
    private static final Pattern DIACRITICS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");

    // 1. LEGENDADO — Nível de categoria/grupo (amplo: PT, EN, ES, FR, JP, KR, abreviações e erros comuns)
    private static final Pattern SUB_GRP = Pattern.compile(
            "\\blegend[a-z]*\\b"
            + "|\\b(?:lgd|lgn|lgnd|legd|legnd|subt|subs|subbed|subtitled|subtitulad[oa]s?|vose|vost|vostfr|vostpt|fansub|hardsub|softsub|multisub|multi[\\s\\-]?sub|engsub|ptsub|brsub|espsub|latino|raw)\\b"
            + "|(?:^|[\\s|\\[\\(\\{\\-–—/:•·+])(?:leg|sub|orig|en|eng|us|usa|jp|jpn|kr|kor|es|esp|fr|de|it|ru|tr|ar)\\.?(?:$|[\\s|\\]\\)\\}\\-–—/:•·+])"
            + "|[\\[\\(\\{]\\s*l\\s*[\\]\\)\\}]"
            + "|(?:^|[\\s|\\-–—/:•·])l(?:$|[\\s|\\-–—/:•·])"
            + "|\\b(?:eng|pt|pt[\\s\\-]?br|br|es|esp)\\s*sub\\b"
            + "|\\bsub[\\s\\-]?(?:pt|br|en|eng|es|esp)\\b"
            + "|\\b(?:com\\s+legenda|c/\\s*legenda|c/\\s*leg|s/\\s*dub|sem\\s+dublagem|sem\\s+dub|nao\\s+dublado|so\\s+leg|somente\\s+leg|audio\\s+original|original\\s+audio|versao\\s+original|idioma\\s+original)\\b"
            + "|(?:^|[\\s|\\-–—/:•·])(?:ingles|english|japones|japanese|coreano|korean|espanhol|spanish|frances|french|italiano|italian|alemao|german|russo|russian|arabe|arabic|turco|turkish|chines|chinese|mandarim|indiano|hindi|tailandes|thai|filipino)(?:$|[\\s|\\-–—/:•·])"
    );

    // 2. LEGENDADO — Nível de título / série (abreviações, colchetes, sufixos, multi-idiomas)
    private static final Pattern SUB_ITEM = Pattern.compile(
            "\\blegend[a-z]*\\b"
            + "|\\b(?:lgd|lgn|lgnd|legd|legnd|subt|subbed|subtitled|subtitulad[oa]s?|vose|vost|vostfr|vostpt|fansub|hardsub|softsub|multisub|multi[\\s\\-]?sub|engsub|ptsub|brsub|espsub)\\b"
            + "|[\\[\\(\\{]\\s*(?:l|leg\\.?|sub\\.?|orig\\.?|raw|en|eng|jp|jpn|kr|kor|es|esp|lat|vose|vost)\\s*[\\]\\)\\}]"
            + "|(?:[\\s|\\-–—/:•·\\[\\(\\{])(?:leg|sub|lgd|lgn)\\.?(?:$|[\\s|\\-–—/:•·\\]\\)\\}])"
            + "|(?:[\\s|\\-–—/:•·])l$"
            + "|\\b(?:eng|pt|pt[\\s\\-]?br|br|es|esp)\\s*sub\\b"
            + "|\\bsub[\\s\\-]?(?:pt|br|en|eng|es|esp)\\b"
            + "|\\b(?:com\\s+legenda|c/\\s*legenda|c/\\s*leg|s/\\s*dub|sem\\s+dublagem|sem\\s+dub|nao\\s+dublado|so\\s+leg|somente\\s+leg|audio\\s+original|original\\s+audio|versao\\s+original)\\b"
    );

    private static final Pattern DUB_OVERRIDE = Pattern.compile(
            "\\b(?:dublad[oa]s?|dual\\s*audio|nacional)\\b"
    );

    // 3. ADULTO / +18 — Ultra-amplo (PT/EN/ES/FR/IT/DE, abreviações, estúdios, canais e gírias)
    private static final Pattern ADULT_ANY = Pattern.compile(
            "(?<!\\d)\\+\\s*18(?!\\d)|(?<!\\d)18\\s*\\+(?!\\d)|[\\[\\(\\{]\\s*18\\s*[\\]\\)\\}]|\\b(?:x18|18x|r18|r\\-18|nc17|nc\\-17|ma18|x\\-?rated)\\b"
            + "|\\b(?:adulto?s?|adulta?s?|adlt|maior(?:es)?\\s+de\\s+18|proibidao|proibidona|proibido\\s+para\\s+menores|so\\s+para\\s+adultos|apenas\\s+adultos|for\\s+adults|only\\s+adults|solo\\s+adultos|zona\\s+proibida)\\b"
            + "|\\b(?:xxx+|porn[a-z]*|prn|sexo|sexy|sexhot|sexyhot|sexy\\s*hot|sex\\s*prive|sexprive|sexzone|sex\\s*zone|sextreme|sex\\s*extreme|sexon|sex\\s*on|sextv|sex\\s*(?:tv|hd|fhd|sd|4k|uhd|club|channel|cinema|movie|time|brasil))\\b"
            + "|\\b(?:erot[a-z]*|sensual|softcore|hardcore|nsfw|hentai|ecchi|yaoi|yuri|doujin|gravure|av\\s*idol)\\b"
            + "|\\b(?:playboy|brazzers|xbrazzers|pornhub|xvideos|xnxx|redtube|youporn|spankbang|eporner|bangbros|naughty\\s*america|reality\\s*kings|blacked|vixen|tushy|deeper|digital\\s*playground|evil\\s*angel|jules\\s*jordan|kink|metart|twistys|mofos|fake\\s*taxi|public\\s*agent|team\\s*skeet|mylf|momxxx|pure\\s*taboo|ddf|babestation|dorcel|marc\\s*dorcel|hustler|blue\\s*hustler|penthouse|vivid\\s*(?:tv|red|touch)|visit[\\s\\-]?x|pink\\s*(?:o|erotic)|pinko|redlight|red\\s*light|centoxcento|cento\\s*x\\s*cento|passion\\s*xxx|beate\\s*uhse|manhandle|man\\-?x|x\\-?mo|xtsy|extasy\\s*tv|superone|true\\s*amateurs|brasileirinhas?|cine\\s*prive|cineprive|sexy\\s*clube|sexyclub|emmanuelle|onlyfans|camgirl)\\b"
            + "|\\b(?:putaria|boquete|suruba|orgias?|fetiche|fetish|bdsm|strip(?:per|tease)|milf|safad[ao]s?|pelad[ao]s?|nudes?|orgasmo|menage|swinger|shemale|travesti|lesbic[ao]s?|lesbian|gay\\s*xxx|trans\\s*xxx|webcam\\s*xxx|anal\\s*xxx|novinhas?\\s+(?:pelad|safad|xxx|put|gostos)\\w*)\\b"
            + "|\\b(?:canal\\s+adulto|canais\\s+adulto|filmes?\\s+adulto|series?\\s+adulto|prive\\s*(?:tv|hd|fhd|sd|4k|club|brasil)|hot\\s*(?:tv|hd|fhd|sd|4k|club|xxx))\\b"
    );

    // 4. ADULTO — Nível de categoria/grupo (cobre termos curtos que em categoria são sempre adultos, sem afetar filmes normais)
    private static final Pattern ADULT_GRP = Pattern.compile(
            "\\bhot\\b(?!\\s*(?:wheels|dog|shots|fuzz|tub))"
            + "|\\b(?:private|prive|venus|sct|xxl|xx|18\\s*anos|sem\\s+censura|uncensored|unrated|proibid[ao]s?|amador(?:es)?|caseiro?s?|gostosas?|novinhas?|nuas?|naked|nude|privacy|exotica|babes|jav|anal)\\b"
    );

    // 5. ADULTO — Nível de canal direto (evita falsos positivos em documentários ou filmes)
    private static final Pattern ADULT_CHANNEL = Pattern.compile(
            "^(?:venus|private|prive|sct|sex|hot|xxl|playboy|hustler|dorcel|redlight|vivid|sexhot|sexyhot|sexy\\s*hot|sex\\s*prive|exotica|extasy|passion|babes|pinko|visitx)(?:\\s+(?:tv|hd|fhd|sd|4k|uhd|h265|br|brasil|red|gold|spicy|extreme|club|channel|plus|xxx|\\d+))*$"
    );

    private ContentFilter() {}

    public static String norm(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String n = Normalizer.normalize(raw, Normalizer.Form.NFD);
        n = DIACRITICS.matcher(n).replaceAll("");
        return n.toLowerCase(Locale.ROOT).trim();
    }

    public static boolean isGroupBlocked(String grp) {
        String g = norm(grp);
        if (g.isEmpty()) return false;
        if (ADULT_ANY.matcher(g).find() || ADULT_GRP.matcher(g).find()) return true;
        if (SUB_GRP.matcher(g).find() && !DUB_OVERRIDE.matcher(g).find()) return true;
        return false;
    }

    public static boolean isItemBlocked(String name, String seriesName, String grp) {
        if (isGroupBlocked(grp)) return true;
        return isItemTextBlocked(name, seriesName);
    }

    public static boolean isItemTextBlocked(String name, String seriesName) {
        String n = norm(name);
        if (!n.isEmpty()) {
            if (ADULT_ANY.matcher(n).find() || ADULT_CHANNEL.matcher(n).matches()) return true;
            if (SUB_ITEM.matcher(n).find() && !DUB_OVERRIDE.matcher(n).find()) return true;
        }
        if (seriesName != null && !seriesName.isEmpty() && !seriesName.equals(name)) {
            String s = norm(seriesName);
            if (!s.isEmpty()) {
                if (ADULT_ANY.matcher(s).find()) return true;
                if (SUB_ITEM.matcher(s).find() && !DUB_OVERRIDE.matcher(s).find()) return true;
            }
        }
        return false;
    }
}
