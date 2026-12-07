package app.surubim.tv;

import android.content.Context;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Filtro parental amplo (+18):
 * Bloqueia categorias adultas, canais adultos (BR e internacionais) e títulos
 * conhecidos por cenas explícitas de sexo, nudez forte, erotismo ou ecchi/hentai
 * sempre que o Controle Parental (pref_hide_adult) estiver ativado com PIN.
 */
public final class AdultContentFilter {

    private static final Pattern DIACRITICS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final Pattern ADULT_KW = Pattern.compile("(?i)(?:\\+18|18\\+|\\[18\\]|\\(18\\)|xxx+|nc[\\-\\s]?17|nsfw|\\b(?:adult|adulto|adultos|porn|porno|pornografia|pornochanchada|erotic|erotico|erotica|eroticos|eroticas|erotismo|softcore|hardcore|sensual|sensuais|proibidao|proibido\\s+para\\s+menores|sem\\s+censura|uncensored|unrated|putaria|safadeza|sacanagem|fetiche|fetish|bdsm|striptease|stripper|lap\\s*dance|menage|orgia|orgy|nudez|nudismo|nudist|milf|hentai|ecchi|doujin|gravure|jav|onlyfans|camgirl|camgirls|chaturbate|stripchat|livejasmin|myfreecams|sex\\s*hot|sexy\\s*hot|sex\\s*prive|sexprive|sextreme|canal\\s*venus|venus\\s*tv|playboy|brazzers|hustler|blue\\s*hustler|dorcel|marc\\s*dorcel|vivid\\s*tv|penthouse|private\\s*tv|private\\s*spice|redlight\\s*hd|pinko\\s*tv|superone|xxl\\s*tv|xvideos|pornhub|xnxx|redtube|xhamster|youporn|spankbang|brasileirinhas|sexy\\s*clube|hot\\s*tv|for\\s*man|manhandle|babes\\s*tv|bangbros|reality\\s*kings|naughty\\s*america|evil\\s*angel|digital\\s*playground|vixen|blacked|tushy|mofos|fake\\s*taxi|cine\\s*prive|cine\\s*bandeirantes|prive\\s*brasil)\\b)");

    private static final String[] CURATED_TITLES = new String[] {
            "120 dias de sodoma",
            "365 days",
            "365 dias",
            "40 year old virgin",
            "50 tons",
            "9 semanas e meia",
            "9 songs",
            "a casa do dragao",
            "a cor da noite",
            "a criada",
            "a dama do lotacao",
            "a favorita",
            "a guerra dos tronos",
            "a historia de o",
            "a pele que habito",
            "a professora de piano",
            "after ever happy",
            "after everything",
            "after we collided",
            "after we fell",
            "aguas profundas",
            "altered carbon",
            "american beauty",
            "american horror story",
            "american pie",
            "amizade colorida",
            "ammonite",
            "and just like that",
            "anora",
            "antichrist",
            "anticristo",
            "atracao fatal",
            "azul e a cor mais quente",
            "babygirl",
            "baise moi",
            "banshee",
            "basic instinct",
            "beleza americana",
            "beleza fatal",
            "below her mouth",
            "berserk",
            "bible black",
            "big mouth",
            "bitter moon",
            "black sails",
            "blonde",
            "blue eye samurai",
            "blue is the warmest color",
            "boardwalk empire",
            "body of evidence",
            "bonding",
            "boogie nights",
            "borat",
            "brickleberry",
            "bridgerton",
            "brokeback mountain",
            "bruna surfistinha",
            "californication",
            "caligula",
            "call me by your name",
            "carbono alterado",
            "chained soldier",
            "cinquenta tons",
            "color of night",
            "corpo em evidencia",
            "cortesas",
            "cruel intentions",
            "dangerous liaisons",
            "dark desire",
            "de pernas pro ar",
            "deep throat",
            "deep water",
            "deite se comigo",
            "delta of venus",
            "desejo sombrio",
            "devilman crybaby",
            "diario de um gigolo",
            "diario secreto de uma garota de programa",
            "diarios do sapato vermelho",
            "domestic girlfriend",
            "domestic na kanojo",
            "don jon",
            "dona flor e seus dois maridos",
            "e sua mae tambem",
            "elfen lied",
            "elisa e marcela",
            "elisa y marcela",
            "elite",
            "emanuelle",
            "emmanuelle",
            "enter the void",
            "euphoria",
            "eurotrip",
            "eyes wide shut",
            "fair play",
            "fake profile",
            "fatal attraction",
            "festa da salsicha",
            "fifty shades",
            "food wars",
            "friends with benefits",
            "futoku no guild",
            "game of thrones",
            "gantz",
            "garganta profunda",
            "garotas selvagens",
            "gen v",
            "goblin slayer",
            "gushing over magical girls",
            "habitacao em roma",
            "harem in the labyrinth",
            "harlots",
            "hazbin hotel",
            "helluva boss",
            "henry e june",
            "high school dxd",
            "highschool of the dead",
            "hilda furacao",
            "house of the dragon",
            "human resources",
            "i may destroy you",
            "ikkitousen",
            "immoral guild",
            "in the realm of the senses",
            "indecent proposal",
            "infidelidade",
            "instinto selvagem",
            "interspecies reviewers",
            "irreversible",
            "irreversivel",
            "isekai meikyuu",
            "ishuzoku reviewers",
            "jogo justo",
            "kaifuku",
            "kakegurui",
            "kangoku gakuen",
            "keijo",
            "ken park",
            "kill la kill",
            "killing me softly",
            "kiss x sis",
            "kuzu no honkai",
            "l amant",
            "la blue girl",
            "la vie d adele",
            "lady chatterley",
            "lady voyeur",
            "last tango in paris",
            "lie with me",
            "ligacoes perigosas",
            "love death robots",
            "lua de fel",
            "lucia e o sexo",
            "lucia y el sexo",
            "magic mike",
            "mahoako",
            "masters of sex",
            "mata me de prazer",
            "mato seihei",
            "maxxxine",
            "me chame pelo seu nome",
            "me diga mentiras",
            "mezzo forte",
            "misfits",
            "monster musume",
            "nine 1 2 weeks",
            "ninfomaniaca",
            "nip tuck",
            "no hard feelings",
            "no strings attached",
            "normal people",
            "nove cancoes",
            "nymphomaniac",
            "o amante",
            "o amante de lady chatterley",
            "o ditador",
            "o doce veneno do escorpiao",
            "o imperio dos sentidos",
            "o lobo de wall street",
            "o negocio",
            "o preco da traicao",
            "o segredo de brokeback mountain",
            "o ultimo tango em paris",
            "o virgem de 40 anos",
            "olhar indiscreto",
            "olhos bem fechados",
            "operacao red sparrow",
            "orange is the new black",
            "original sin",
            "orquidea selvagem",
            "os borgias",
            "os observadores",
            "os sonhadores",
            "os tudors",
            "oscuro deseo",
            "outlander",
            "overflow",
            "p valley",
            "pacificador",
            "pagando bem que mal tem",
            "paradise pd",
            "passagens",
            "passages",
            "peacemaker",
            "pecado original",
            "perfil falso",
            "pessoas normais",
            "peter grill",
            "pobres criaturas",
            "poor things",
            "porkys",
            "posso destruir voce",
            "presenca de anita",
            "prison school",
            "project x",
            "projeto x",
            "proposta indecente",
            "que horas eu te pego",
            "queen charlotte",
            "queens blade",
            "queer as folk",
            "rainha charlotte",
            "recursos humanos",
            "red shoe diaries",
            "red sparrow",
            "redo of healer",
            "room in rome",
            "salo",
            "saltburn",
            "samurai de olhos azuis",
            "sausage party",
            "scums wish",
            "secret diary of a call girl",
            "segundas intencoes",
            "seikon no qwaser",
            "sekirei",
            "sense8",
            "sex and the city",
            "sex education",
            "sex life",
            "sexo sem compromisso",
            "sexo vida",
            "shameless",
            "shinmai maou",
            "shokugeki no soma",
            "shortbus",
            "showgirls",
            "shuumatsu no harem",
            "skins",
            "sky rojo",
            "spartacus",
            "spring breakers",
            "story of o",
            "striptease",
            "tell me lies",
            "testament of sister new devil",
            "the affair",
            "the borgias",
            "the boys",
            "the deuce",
            "the dreamers",
            "the favourite",
            "the girlfriend experience",
            "the handmaiden",
            "the idol",
            "the l word",
            "the piano teacher",
            "the tudors",
            "the voyeurs",
            "the white lotus",
            "the witcher",
            "to love ru",
            "todas as flores",
            "toy boy",
            "trinity seven",
            "true blood",
            "unfaithful",
            "urotsukidoji",
            "valeria",
            "valkyrie drive",
            "velas negras",
            "verdades secretas",
            "versailles",
            "versalhes",
            "westworld",
            "wild orchid",
            "wild things",
            "wolf of wall street",
            "world s end harem",
            "xica da silva",
            "y tu mama tambien",
            "yosuga no sora",
            "zack e miri"
    };

    private AdultContentFilter() {}

    public static boolean isEnabled(Context ctx) {
        return ctx != null && ApiClient.prefs(ctx).getBoolean("pref_hide_adult", false);
    }

    public static String normalize(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String nfd = Normalizer.normalize(raw, Normalizer.Form.NFD);
        String noAcc = DIACRITICS.matcher(nfd).replaceAll("").toLowerCase(Locale.ROOT);
        return NON_ALNUM.matcher(noAcc).replaceAll(" ").trim();
    }

    public static boolean isAdultGroup(String group) {
        if (group == null || group.trim().isEmpty()) return false;
        String g = group.trim();
        if ("Todos".equalsIgnoreCase(g)) return false;
        if (ADULT_KW.matcher(g).find()) return true;
        String norm = normalize(g);
        return ADULT_KW.matcher(norm).find();
    }

    public static boolean isAdultTitle(String title, String seriesName) {
        if (matchesOne(title)) return true;
        if (seriesName != null && !seriesName.isEmpty() && matchesOne(seriesName)) return true;
        return false;
    }

    public static boolean isAdultItem(CatalogDb.Item it) {
        if (it == null) return false;
        if (isAdultGroup(it.grp)) return true;
        return isAdultTitle(it.name, it.seriesName);
    }

    public static java.util.List<CatalogDb.Item> filterList(Context ctx, java.util.List<CatalogDb.Item> src) {
        if (src == null || src.isEmpty() || !isEnabled(ctx)) return src;
        java.util.List<CatalogDb.Item> out = new java.util.ArrayList<>(src.size());
        for (CatalogDb.Item it : src) {
            if (it != null && !isAdultItem(it)) out.add(it);
        }
        return out;
    }

    private static boolean matchesOne(String raw) {
        if (raw == null || raw.trim().isEmpty()) return false;
        if (ADULT_KW.matcher(raw).find()) return true;
        String norm = normalize(raw);
        if (norm.isEmpty()) return false;
        if (ADULT_KW.matcher(norm).find()) return true;
        String padded = " " + norm + " ";
        for (String t : CURATED_TITLES) {
            if (norm.equals(t) || padded.contains(" " + t + " ")) {
                return true;
            }
        }
        return false;
    }
}
