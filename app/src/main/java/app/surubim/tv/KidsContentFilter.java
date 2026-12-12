package app.surubim.tv;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Filtro blindado do Perfil KIDS (classificação máxima ATÉ 10 ANOS · 100% DESENHOS — v3 zero-brechas):
 * - Bloqueia 100% de Canais ao Vivo (type == 0) e Esportes
 * - Bloqueia 100% de conteúdo adulto (+18), adolescente (+12/+14/+16), live-action, legendados e idiomas estrangeiros
 * - Bloqueia 100% de animes violentos/shonen/seinen/ecchi e animações adultas/sombrias em PT, EN, ES e JP
 * - Política Whitelist-First ESTRITA: somente categorias puras de desenho/animação infantil OU desenhos <= 10 anos confirmados
 */
public final class KidsContentFilter {

    // Bloqueia faixas etárias >10 anos, live-action, gêneros não infantis, animes e idiomas/legendas estrangeiras
    private static final Pattern BLOCKED_GROUP_KW = Pattern.compile(
            "(?i)(?:\\+12|12\\+|12\\s*anos|\\+13|13\\+|pg[\\-\\s]?13|\\+14|14\\+|14\\s*anos|tv[\\-\\s]?14|\\+16|16\\+|16\\s*anos|\\+18|18\\+|18\\s*anos|tv[\\-\\s]?ma|nc[\\-\\s]?17|r[\\-\\s]?rated|"
                    + "xxx|adult|erotic|porn|hentai|ecchi|yuri|yaoi|seinen|shonen|shounen|anime|animes|manga|tokusatsu|dorama|k[\\-\\s]?drama|j[\\-\\s]?drama|c[\\-\\s]?drama|"
                    + "live[\\-\\s]?action|infanto|juvenil|teen|adolesc|familia|family|comedia\\s*romantica|romance|drama|novela|novelas|reality|stand[\\-\\s]?up|talk\\s*show|show\\s*ao\\s*vivo|"
                    + "terror|horror|suspense|thriller|misterio|mystery|crime|policial|true\\s*crime|guerra|\\bwar\\b|violencia|slasher|gore|zumbi|zombie|demon|sobrenatural|supernatural|ocultismo|bruxaria|vampiro|vampire|"
                    + "\\bacao\\b|\\baction\\b|\\bluta\\b|ufc|mma|boxe|faroeste|western|ficcao\\s*cientifica|sci[\\-\\s]?fi|marvel|star\\s*wars|\\bdc\\b|dc\\s*comics|herois\\s*live|documentario|biografia|historico|religioso|gospel|musical\\s*adulto|"
                    + "legendad[oa]s?|\\[\\s*leg\\s*\\]|\\(\\s*leg\\s*\\)|\\bleg\\b|\\bsubbed\\b|subtitulad[oa]s?|fansub|\\braw\\b|dual\\s*leg|"
                    + "japones|japanese|coreano|korean|chines|chinese|russo|russian|turco|turkish|indiano|hindi|bollywood|arabe|arabic|frances|french|alemao|german|italiano|italian|espanhol|spanish|latino|english|ingles|portugal)"
    );

    // Somente categorias inequívocas de DESENHOS e ANIMAÇÕES INFANTIS (<= 10 anos)
    private static final Pattern ALLOWED_GROUP_KW = Pattern.compile(
            "(?i)(?:\\bkids\\b|infantil|anima[cç][aão]|anima[cç]oes|desenho|desenhos|pixar|dreamworks|illumination|"
                    + "disney\\s*(?:junior|kids|anima|desenho|classic|pixar)|nick\\s*jr|nickelodeon\\s*kids|"
                    + "discovery\\s*kids|cartoon\\s*network|\\bcartoon\\b|cartoons|\\bgloob\\b|gloobinho|boomerang|baby\\s*tv|crian[cç]a|turma\\s*da\\s*monica)"
    );

    // Bloqueia tags de legenda/idioma, classificações >10 anos e vocabulário violento/assustador/adulto em PT, EN, ES e JP
    private static final Pattern BLOCKED_TITLE_KW = Pattern.compile(
            "(?i)(?:\\+12|12\\+|12\\s*anos|\\+13|13\\+|pg[\\-\\s]?13|\\+14|14\\+|14\\s*anos|tv[\\-\\s]?14|\\+16|16\\+|16\\s*anos|\\+18|18\\+|18\\s*anos|tv[\\-\\s]?ma|nc[\\-\\s]?17|"
                    + "\\[\\s*leg\\s*\\]|\\(\\s*leg\\s*\\)|\\blegendad[oa]s?\\b|\\bsubbed\\b|\\bsubtitulad[oa]s?\\b|\\bfansub\\b|\\buncensored\\b|\\bunrated\\b|sem\\s+censura|director.?s\\s*cut|live[\\-\\s]?action|"
                    + "\\bjapones\\b|\\bjapanese\\b|\\bcoreano\\b|\\bkorean\\b|\\bchines\\b|\\bchinese\\b|\\brusso\\b|\\bturco\\b|\\bindiano\\b|\\barabe\\b|\\bfrances\\b|\\balemao\\b|\\bitaliano\\b|\\bespanhol\\b|\\blatino\\b|\\benglish\\b|\\bingles\\b|"
                    + "\\bxxx\\b|porn|erotic|hentai|ecchi|sensual|sexo|sexual|nudez|strip|prostitu|bordel|"
                    + "massacre|slaughter|carnage|chacina|exorcista|exorcismo|exorcist|invocacao\\s+do\\s+mal|annabelle|jogos\\s+mortais|terrifier|panico\\s|halloween|sexta\\s+feira\\s+13|hora\\s+do\\s+pesadelo|chucky|boneco\\s+assassino|cemiterio\\s+maldito|poltergeist|"
                    + "serial\\s+killer|assassino|assassinato|homicidio|murder|killer|\\bkill\\b|killing|matar|matanca|morte\\b|morto\\b|mortos\\b|death\\b|dead\\b|dying\\b|cadaver|autopsia|necro|canibal|cannibal|"
                    + "sangue|sangrento|blood\\b|bloody|gore|slasher|tortura|torture|suicidio|suicide|depressao|"
                    + "diabo|satan|satanico|lucifer|inferno|\\bhell\\b|demonio|demon\\b|demons\\b|devil\\b|macabro|sinistro|pesadelo|nightmare|assombracao|maldicao|amaldi[cç]|possessao|bruxaria|ocultismo|ritual|sacrificio|"
                    + "cartel|mafia|yakuza|narco|trafico|cocaina|drogas|gangue|milicia|favela|pistoleiro|tiroteio|fuzil|metralhadora|sniper|francotirador|mercenario|terrorista|guerra\\b|nazista|hitler|holocausto|"
                    + "vampiro|vampire|zumbi|zombie|lobisomem|werewolf|apocalipse|apocalypse|sequestro|kidnap|estupro|crime\\b|criminal|prisao|presidio|psicopata|psychopath|stalker|vinganca|revenge|vendetta|"
                    + "horror|terror|scary|creepypasta|backrooms|slenderman|siren\\s*head|huggy\\s*wuggy|poppy\\s*playtime|skibidi|"
                    + "\\bfuck\\b|\\bshit\\b|\\bbitch\\b|caralho|porra|foda|puta\\b)"
    );

    // Animações adultas, animes violentos/shonen/seinen, animações sombrias e títulos >10 anos (PT/EN/ES/JP)
    private static final String[] BLOCKED_TITLES = new String[] {
            // Animações adultas e comédia ácida
            "rick and morty", "rick e morty", "south park", "family guy", "uma familia da pesada",
            "american dad", "os simpsons", "the simpsons", "simpsons", "futurama", "bojack horseman",
            "cleveland show", "king of the hill", "beavis and butt head", "ren and stimpy",
            "robot chicken", "drawn together", "aqua teen", "squidbillies", "metalocalypse",
            "venture bros", "superjail", "mr pickles", "happy tree friends", "salad fingers",
            "sausage party", "festa da salsicha", "hazbin hotel", "helluva boss", "big mouth",
            "human resources", "solar opposites", "paradise pd", "brickleberry", "farzar",
            "disenchantment", "desencanto", "archer", "boondocks", "harley quinn", "arlequina",
            "velma", "inside job", "departamento de conspiracoes", "final space", "close enough",
            "tuca and bertie", "f is for family", "hoops", "chicago party aunt", "mulligan",
            "q force", "crossing swords", "modok", "hit monkey", "creature commandos",
            "love death robots", "amor morte e robos", "invincible", "invencivel", "vox machina",
            "the legend of vox machina", "primal", "blue eye samurai", "samurai de olhos azuis",
            "castlevania", "blood of zeus", "sangue de zeus", "dota dragons blood", "twilight of the gods",
            "cyberpunk edgerunners", "arcane", "spawn", "heavy metal", "fritz the cat",
            "watership down", "plague dogs", "felidae", "sausage", "anomalisa", "waltz with bashir",
            "persepolis", "grave of the fireflies", "tumulo dos vagalumes", "perfect blue",
            "paprika", "akira", "ghost in the shell", "fantasma do futuro", "ninja scroll",
            "vampire hunter d", "wicked city", "berserk", "devilman", "elfen lied", "hellsing",
            "gantz", "claymore", "corpse party", "higurashi", "another", "mirai nikki",
            "deadman wonderland", "parasyte", "kiseijuu", "made in abyss", "promised neverland",
            "yakusoku no neverland", "tokyo ghoul", "chainsaw man", "jujutsu kaisen",
            "demon slayer", "kimetsu no yaiba", "goblin slayer", "attack on titan",
            "shingeki no kyojin", "ataque dos titas", "death note", "vinland saga", "dororo",
            "dorohedoro", "baki", "kengan ashura", "solo leveling", "dandadan", "hell s paradise",
            "jigokuraku", "akame ga kill", "highschool dxd", "highschool of the dead",
            "food wars", "shokugeki no soma", "kill la kill", "neon genesis evangelion", "evangelion",
            "cowboy bebop", "samurai champloo", "trigun", "fullmetal alchemist", "steins gate",
            "code geass", "psycho pass", "monster", "pluto", "erased", "re zero", "overlord",
            "mushoku tensei", "sword art online", "shield hero", "tate no yuusha",
            "seven deadly sins", "nanatsu no taizai", "jojo", "jojo s bizarre adventure",
            "my hero academia", "boku no hero", "one punch man", "mob psycho", "spy x family",
            "naruto", "boruto", "bleach", "one piece", "dragon ball", "cavaleiros do zodiaco",
            "saint seiya", "yu yu hakusho", "hunter x hunter", "black clover", "fairy tail",
            "fire force", "soul eater", "blue exorcist", "ao no exorcist", "noragami",
            "dr stone", "frieren", "blue lock", "haikyuu", "inuyasha", "ranma", "yu gi oh",
            "digimon", "sailor moon", "sakura card captors", "akira", "in this corner of the world",
            // Animações sombrias / >10 anos / super-heróis violentos
            "coraline", "a noiva cadaver", "corpse bride", "estranho mundo de jack",
            "nightmare before christmas", "frankenweenie", "a casa monstro", "monster house",
            "paranorman", "kubo", "9 a salvacao", "o gigante de ferro", "mortal kombat",
            "resident evil", "injustice", "liga da justica sombria", "justice league dark",
            "esquadrao suicida", "suicide squad", "batman a piada mortal", "batman", "coringa",
            "joker", "constantine", "hellboy", "deadpool", "wolverine", "x men 97", "what if",
            "venom", "carnificina", "morbius", "blade", "punisher", "justiceiro", "watchmen",
            "sin city", "starship troopers", "apenas um show", "regular show", "hora de aventura",
            "adventure time", "fionna and cake", "steven universo", "gravity falls",
            "over the garden wall", "o segredo alem do jardim", "infinity train", "the owl house",
            "a casa coruja", "amphibia", "hazbin", "five nights at freddy", "fnaf",
            // Live-action, filmes/séries adolescentes e adultos
            "the boys", "gen v", "breaking bad", "better call saul", "round 6", "squid game",
            "la casa de papel", "narcos", "peaky blinders", "euphoria", "elite", "dahmer",
            "stranger things", "wandinha", "wednesday", "the last of us", "the walking dead",
            "game of thrones", "house of the dragon", "a casa do dragao", "dexter", "hannibal",
            "mindhunter", "ozark", "tulsa king", "john wick", "bastardos inglorios", "clube da luta",
            "fight club", "pulp fiction", "scarface", "poderoso chefao", "godfather",
            "tropa de elite", "cidade de deus", "se beber nao case", "hangover", "projeto x",
            "ted", "superbad", "american pie", "saw", "scream", "it a coisa", "sobrenatural",
            "supernatural", "true detective", "the witcher", "westworld", "black mirror",
            "vikings", "sons of anarchy", "prison break", "mr robot", "fargo", "succession",
            "yellowjackets", "bridgerton", "lucifer", "shadowhunters", "teen wolf", "riverdale",
            "chilling adventures of sabrina", "fallout", "shogun", "reacher", "jack ryan",
            "sicario", "logan", "gladiador", "coracao valente", "resgate do soldado ryan",
            "ate o ultimo homem", "lobo de wall street", "o poco", "bird box", "um lugar silencioso",
            "corra", "hereditario", "midsommar", "o telefone preto", "sorria", "fale comigo",
            "m3gan", "a freira", "o exorcista", "death wish", "sing sing", "oppenheimer",
            "clube de compras dallas", "harry potter", "jumanji", "karate kid", "percy jackson",
            "crepusculo", "twilight", "jogos vorazes", "hunger games", "maze runner", "divergente",
            "velozes e furiosos", "fast and furious", "transformers", "jurassic park", "jurassic world",
            "piratas do caribe", "pirates of the caribbean", "senhor dos aneis", "lord of the rings",
            "hobbit", "star wars", "vingadores", "avengers", "homem aranha", "spider man",
            "pantera negra", "doutor estranho", "thor", "homem de ferro", "capitao america",
            "guardioes da galaxia", "avatar", "duna", "dune", "matrix", "exterminador",
            "chaves", "chapolin", "carrossel", "chiquititas", "rebelde", "malhacao", "o11ze"
    };

    // Whitelist positiva ESTRITA: SOMENTE DESENHOS E ANIMAÇÕES INEQUÍVOCOS ATÉ 10 ANOS (0 live-action!)
    private static final String[] SAFE_KIDS_TITLES = new String[] {
            // Filmes de animação infantil (Pixar, Disney, DreamWorks, Illumination, Blue Sky)
            "toy story", "frozen", "moana", "divertida mente", "inside out", "procurando nemo",
            "procurando dory", "carros", "os incriveis", "monstros s a", "universidade monstros",
            "viva a vida e uma festa", "encanto", "elementos", "wish o poder dos desejos",
            "zootopia", "enrolados", "ratatouille", "wall e", "up altas aventuras", "rei leao",
            "lion king", "bela e a fera", "aladdin", "mulan", "cinderela", "branca de neve",
            "pequena sereia", "lilo stitch", "lilo e stitch", "hercules", "tarzan", "bambi",
            "dumbo", "pinoquio", "peter pan", "shrek", "gato de botas", "madagascar",
            "kung fu panda", "como treinar o seu dragao", "meu malvado favorito", "minions",
            "sing quem canta", "sing 2", "pets a vida secreta", "trolls", "os croods",
            "era do gelo", "ice age", "super mario", "robo selvagem", "wild robot",
            "hotel transilvania", "garfield", "snoopy", "peanuts", "meu amigo totoro", "ponyo",
            "valente", "luca", "red crescer e uma fera", "soul", "dois irmaos", "raya e o ultimo dragao",
            "detona ralph", "wifi ralph", "operacao big hero", "bolt supercao", "a princesa e o sapo",
            "o bom dinossauro", "vida de inseto", "a fuga das galinhas", "ta chovendo hamburguer",
            "o poderoso chefinho", "os pinguins de madagascar", "rio 2", "ferdinando",
            "o lorax", "horton e o mundo dos quem", "o grinch", "a familia mitchell",
            "patos", "migration", "orion e o escuro", "leo", "filme lego", "uma aventura lego",
            "barbie", "hot wheels", "my little pony", "polly pocket", "smurfs", "os smurfs",
            "angry birds", "tinker bell", "sininho", "winnie the pooh", "ursinho pooh",
            // Desenhos e séries infantis (até 10 anos)
            "patrulha canina", "paw patrol", "peppa pig", "galinha pintadinha", "mundo bita",
            "bolofofos", "bluey", "turma da monica", "bob esponja", "spongebob",
            "tom e jerry", "tom and jerry", "scooby doo", "pica pau", "looney tunes",
            "pernalonga", "miraculous", "ladybug", "pocoyo", "masha e o urso",
            "dora a aventureira", "pj masks", "cocomelon", "baby shark", "pequeno reino de ben e holly",
            "show da luna", "o show da luna", "peixonauta", "doki", "backyardigans",
            "os backyardigans", "bubble guppies", "blaze e os monster machines", "shimmer e shine",
            "patrulha pata", "super wings", "robocar poli", "thomas e seus amigos",
            "curioso george", "george o curioso", "clifford", "caillou", "arthur",
            "os octonautas", "octonautas", "daniel tigre", "vampirina", "doutora brinquedos",
            "princesinha sofia", "elena de avalor", "a guarda do leao", "mickey mouse",
            "a casa do mickey", "clube do mickey", "pateta", "pato donald", "ducktales",
            "phineas e ferb", "incrivel mundo de gumball", "ursos sem curso", "os jovens titas em acao",
            "ben 10", "as meninas superpoderosas", "o laboratorio de dexter", "johny bravo",
            "os flintstones", "os jetsons", "corrida maluca", "ze colmeia", "pantera cor de rosa",
            "pink panther", "shaun o carneiro", "shaun the sheep", "timmy time", "larva",
            "oggy e as baratas", "zig e sharko", "grizzy e os lemmings", "mr bean animado",
            "hello kitty", "moranguinho", "strawberry shortcake", "ursinhos carinhosos",
            "care bears", "barbie dreamhouse", "monica toy", "bita", "3 palavrinhas",
            "tres palavrinhas", "palavrinhas", "bento e toto", "jacarelvis", "bob zoom",
            "pingu", "pororo", "tayo", "molang", "simon", "hey duggee", "sarah e pato",
            "bing", "numberblocks", "alphablocks", "gabby s dollhouse", "a casa magica da gabby",
            "spidey e seus amigos espetaculares", "spidey", "batwheels", "pokemon"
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
        // 3. Bloqueia categorias >10 anos, live-action, animes e idiomas/legendas estrangeiras
        String grp = it.grp != null ? it.grp : "";
        String normGrp = AdultContentFilter.normalize(grp);
        if (!grp.isEmpty() && (BLOCKED_GROUP_KW.matcher(grp).find() || BLOCKED_GROUP_KW.matcher(normGrp).find())) {
            return false;
        }
        // 4. Bloqueia títulos >10 anos, live-action, legendados, idiomas estrangeiros e animações adultas/violentas
        String rawTitle = (it.type == 2 && it.seriesName != null && !it.seriesName.trim().isEmpty())
                ? it.seriesName : (it.name != null ? it.name : "");
        if (isBlockedTitle(rawTitle) || (it.name != null && isBlockedTitle(it.name))) {
            return false;
        }
        // 5. Whitelist estrita: categoria pura de desenho/animação infantil OU desenho <= 10 anos confirmado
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
