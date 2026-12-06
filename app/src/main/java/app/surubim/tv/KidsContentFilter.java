package app.surubim.tv;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Filtro blindado do Perfil KIDS (classificação máxima 12 anos — v2 zero-vazamento):
 * - Bloqueia 100% de Canais ao Vivo (type == 0) e Esportes
 * - Bloqueia 100% de conteúdo adulto (+18) e categorias/títulos >12 anos (terror, crime, animações adultas, etc.)
 * - Política Whitelist-First sem palavras curtas ambíguas (impossível vazar "Death Wish", "Sing Sing", "Rio de Janeiro", etc.)
 */
public final class KidsContentFilter {

    private static final Pattern BLOCKED_GROUP_KW = Pattern.compile(
            "(?i)(?:\\+14|14\\+|14\\s*anos|\\+16|16\\+|16\\s*anos|\\+18|18\\+|18\\s*anos|xxx|adult|erotic|porn|terror|horror|suspense|thriller|crime|policial|guerra|war\\b|violencia|slasher|gore|zumbi|zombie|demon|sobrenatural|novela|reality|stand[\\-\\s]?up|ufc|mma|luta|seinen|ecchi|hentai|yuri|yaoi|documentario\\s*crime|true\\s*crime|faroeste|western|drama\\s*adulto|romance\\s*adulto)"
    );

    private static final Pattern ALLOWED_GROUP_KW = Pattern.compile(
            "(?i)(?:\\bkids\\b|infantil|infanto|anima[cç]|desenho|disney|pixar|dreamworks|nickelodeon|\\bcartoon\\b|discovery\\s*kids|\\bgloob\\b|familia|crian[cç]a)"
    );

    private static final Pattern BLOCKED_TITLE_KW = Pattern.compile(
            "(?i)(?:\\+14|14\\+|\\+16|16\\+|\\+18|18\\+|\\bxxx\\b|massacre|exorcista|exorcismo|invocacao\\s+do\\s+mal|annabelle|jogos\\s+mortais|terrifier|panico\\s|halloween|sexta\\s+feira\\s+13|hora\\s+do\\s+pesadelo|chucky|boneco\\s+assassino|cemiterio\\s+maldito|poltergeist|serial\\s+killer|assassino|assassinato|homicidio|cadaver|sangue|diabo|satan|lucifer|inferno|demonio|macabro|sinistro|pesadelo|cartel|mafia|vampiro|zumbi|apocalipse)"
    );

    // Animações adultas e títulos >12 anos que NUNCA podem aparecer no Perfil Kids
    private static final String[] BLOCKED_TITLES = new String[] {
            "rick and morty", "rick e morty", "south park", "family guy", "uma familia da pesada",
            "american dad", "bojack horseman", "invincible", "invencivel", "sausage party",
            "festa da salsicha", "hazbin hotel", "helluva boss", "big mouth", "castlevania",
            "berserk", "attack on titan", "shingeki no kyojin", "ataque dos titas",
            "tokyo ghoul", "chainsaw man", "jujutsu kaisen", "demon slayer", "kimetsu no yaiba",
            "goblin slayer", "death note", "cyberpunk edgerunners", "arcane", "love death robots",
            "the boys", "gen v", "vox machina", "spawn", "heavy metal", "archer",
            "solar opposites", "paradise pd", "brickleberry", "disenchantment", "desencanto",
            "primal", "blue eye samurai", "devilman", "elfen lied", "hellsing", "parasyte",
            "deadman wonderland", "akira", "perfect blue", "vinland saga", "dororo",
            "dorohedoro", "baki", "kengan ashura", "deadpool", "coringa", "joker",
            "breaking bad", "better call saul", "round 6", "squid game", "la casa de papel",
            "narcos", "peaky blinders", "euphoria", "elite", "dahmer", "stranger things",
            "wandinha", "wednesday", "the last of us", "the walking dead", "game of thrones",
            "house of the dragon", "a casa do dragao", "dexter", "hannibal", "mindhunter",
            "ozark", "tulsa king", "john wick", "bastardos inglorios", "clube da luta",
            "fight club", "pulp fiction", "scarface", "poderoso chefao", "godfather",
            "tropa de elite", "cidade de deus", "se beber nao case", "hangover", "projeto x",
            "ted", "superbad", "american pie", "saw", "scream", "it a coisa", "sobrenatural",
            "supernatural", "true detective", "the witcher", "westworld", "black mirror",
            "vikings", "sons of anarchy", "prison break", "mr robot", "fargo", "succession",
            "yellowjackets", "bridgerton", "lucifer", "shadowhunters", "teen wolf", "riverdale",
            "chilling adventures of sabrina", "fallout", "shogun", "reacher", "jack ryan",
            "sicario", "logan", "watchmen", "sin city", "gladiador", "coracao valente",
            "resgate do soldado ryan", "ate o ultimo homem", "lobo de wall street", "o poco",
            "bird box", "um lugar silencioso", "corra", "hereditario", "midsommar",
            "o telefone preto", "sorria", "fale comigo", "m3gan", "a freira", "o exorcista",
            "death wish", "sing sing", "oppenheimer", "clube de compras dallas"
    };

    // Whitelist positiva ESTRITA (apenas títulos inequívocos <= 12 anos, sem palavras curtas ambíguas!)
    private static final String[] SAFE_KIDS_TITLES = new String[] {
            "toy story", "frozen", "moana", "divertida mente", "inside out", "procurando nemo",
            "procurando dory", "carros 2", "carros 3", "os incriveis", "monstros s a",
            "universidade monstros", "viva a vida e uma festa", "encanto", "elementos",
            "wish o poder dos desejos", "zootopia", "enrolados", "ratatouille", "wall e",
            "up altas aventuras", "rei leao", "lion king", "bela e a fera", "aladdin",
            "mulan", "cinderela", "branca de neve", "pequena sereia", "lilo stitch", "lilo e stitch",
            "hercules", "tarzan", "bambi", "dumbo", "pinoquio", "peter pan", "shrek",
            "gato de botas", "madagascar", "kung fu panda", "como treinar o seu dragao",
            "meu malvado favorito", "minions", "sing quem canta", "sing 2", "pets a vida secreta",
            "trolls", "os croods", "era do gelo", "ice age", "aranhaverso", "spider verse",
            "super mario", "sonic o filme", "sonic 2", "sonic 3", "pokemon", "detetive pikachu",
            "patrulha canina", "paw patrol", "peppa pig", "galinha pintadinha", "mundo bita",
            "bolofofos", "bluey", "turma da monica", "bob esponja", "spongebob",
            "tom e jerry", "tom and jerry", "scooby doo", "pica pau", "looney tunes",
            "pernalonga", "chaves", "chapolin", "miraculous", "ladybug", "barbie",
            "hot wheels", "filme lego", "minecraft o filme", "paddington", "garfield",
            "snoopy", "peanuts", "meu amigo totoro", "viagem de chihiro", "ponyo",
            "harry potter", "cronicas de narnia", "matilda", "fantastica fabrica de chocolate",
            "wonka", "esqueceram de mim", "jumanji", "karate kid", "hotel transilvania",
            "robo selvagem", "wild robot", "transformers o inicio", "tartarugas ninja",
            "ben 10", "avatar a lenda de aang", "gravity falls", "hora de aventura",
            "apenas um show", "incrivel mundo de gumball", "steven universo", "phineas e ferb",
            "mickey mouse", "pateta", "pato donald", "ursinho pooh", "pocoyo",
            "masha e o urso", "dora a aventureira", "pj masks", "cocomelon", "baby shark",
            "my little pony", "polly pocket", "monster high", "o11ze", "carrossel",
            "chiquititas", "detetives do predio azul", "castelo ra tim bum", "sitio do picapau amarelo"
    };

    private KidsContentFilter() {}

    public static boolean isKidsGroupAllowed(String group) {
        if (group == null || group.trim().isEmpty()) return false;
        if (AdultContentFilter.isAdultGroup(group)) return false;
        String norm = AdultContentFilter.normalize(group);
        if (BLOCKED_GROUP_KW.matcher(group).find() || BLOCKED_GROUP_KW.matcher(norm).find()) return false;
        return ALLOWED_GROUP_KW.matcher(group).find() || ALLOWED_GROUP_KW.matcher(norm).find();
    }

    public static boolean isAllowed(CatalogDb.Item it) {
        if (it == null) return false;
        // 1. NUNCA permite Canais ao Vivo no Perfil Kids
        if (it.type == 0) return false;
        // 2. NUNCA permite conteúdo adulto (+18)
        if (AdultContentFilter.isAdultItem(it)) return false;
        // 3. Bloqueia categorias >12 anos
        String grp = it.grp != null ? it.grp : "";
        String normGrp = AdultContentFilter.normalize(grp);
        if (!grp.isEmpty() && (BLOCKED_GROUP_KW.matcher(grp).find() || BLOCKED_GROUP_KW.matcher(normGrp).find())) {
            return false;
        }
        // 4. Bloqueia títulos >12 anos e animações adultas
        String rawTitle = (it.type == 2 && it.seriesName != null && !it.seriesName.trim().isEmpty())
                ? it.seriesName : (it.name != null ? it.name : "");
        if (isBlockedTitle(rawTitle) || (it.name != null && isBlockedTitle(it.name))) {
            return false;
        }
        // 5. Whitelist estrita: categoria infantil/animação/família OU título infantil inequívoco
        if (isKidsGroupAllowed(grp)) return true;
        return isSafeKnownKidsTitle(rawTitle) || (it.name != null && isSafeKnownKidsTitle(it.name));
    }

    public static List<CatalogDb.Item> filterList(Context ctx, List<CatalogDb.Item> src) {
        if (src == null || src.isEmpty() || !ProfileManager.isKidsMode(ctx)) return src;
        List<CatalogDb.Item> out = new ArrayList<>();
        for (CatalogDb.Item it : src) {
            if (isAllowed(it)) out.add(it);
        }
        return out;
    }

    private static boolean isBlockedTitle(String raw) {
        if (raw == null || raw.trim().isEmpty()) return false;
        String norm = AdultContentFilter.normalize(raw);
        if (BLOCKED_TITLE_KW.matcher(raw).find() || BLOCKED_TITLE_KW.matcher(norm).find()) return true;
        String padded = " " + norm + " ";
        for (String b : BLOCKED_TITLES) {
            if (norm.equals(b) || padded.contains(" " + b + " ")) return true;
        }
        return false;
    }

    private static boolean isSafeKnownKidsTitle(String raw) {
        if (raw == null || raw.trim().isEmpty()) return false;
        String norm = AdultContentFilter.normalize(raw);
        if (norm.isEmpty()) return false;
        String padded = " " + norm + " ";
        for (String s : SAFE_KIDS_TITLES) {
            if (norm.equals(s) || padded.contains(" " + s + " ")) return true;
        }
        return false;
    }
}
