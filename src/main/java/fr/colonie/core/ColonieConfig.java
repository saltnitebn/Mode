package fr.colonie.core;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Configuration d'équilibrage (fichier {@code config/colonie-server.toml}).
 * Les durées « en minutes » sont des minutes de jeu à vitesse normale (20 ticks/s, 1 jour = 20 min).
 */
public final class ColonieConfig {
    private ColonieConfig() {}

    public static final ForgeConfigSpec SPEC;

    // ---- temps ----
    public static final ForgeConfigSpec.IntValue DAYS_PER_MONTH;
    public static final ForgeConfigSpec.IntValue MONTHS_PER_YEAR;
    public static final ForgeConfigSpec.BooleanValue SEASONS;

    // ---- population ----
    public static final ForgeConfigSpec.IntValue PREGNANCY_MINUTES;
    public static final ForgeConfigSpec.IntValue ADULTHOOD_MINUTES;
    public static final ForgeConfigSpec.IntValue LIFESPAN_MIN_MINUTES;
    public static final ForgeConfigSpec.IntValue LIFESPAN_MAX_MINUTES;
    public static final ForgeConfigSpec.DoubleValue BIRTH_CHANCE_PER_DAY;
    public static final ForgeConfigSpec.IntValue COUPLE_AFFINITY;
    public static final ForgeConfigSpec.DoubleValue ARRIVAL_CHANCE_PER_DAY;
    public static final ForgeConfigSpec.IntValue DOWNED_SECONDS;

    // ---- colonie ----
    public static final ForgeConfigSpec.IntValue COLONY_RADIUS;
    public static final ForgeConfigSpec.IntValue MAX_COLONISTS;
    public static final ForgeConfigSpec.IntValue FOUNDING_MIN_MEMBERS;
    public static final ForgeConfigSpec.IntValue FOUNDING_PROVISIONS;
    public static final ForgeConfigSpec.IntValue RECRUIT_VILLAGER_REPUTATION;

    // ---- monde ----
    public static final ForgeConfigSpec.IntValue MAP_SIZE;
    public static final ForgeConfigSpec.IntValue BUILD_DISTANCE;
    public static final ForgeConfigSpec.BooleanValue SITES_IN_NORMAL_WORLDS;
    public static final ForgeConfigSpec.BooleanValue NEWS_BY_RUMOR;
    public static final ForgeConfigSpec.BooleanValue EPIDEMICS;
    public static final ForgeConfigSpec.BooleanValue RELIGION;
    public static final ForgeConfigSpec.IntValue BUILD_BUDGET_MS;
    public static final ForgeConfigSpec.DoubleValue TRIBUTE_RATE;
    public static final ForgeConfigSpec.IntValue BUILD_TICKS_PER_BLOCK;
    public static final ForgeConfigSpec.IntValue TREE_GROWTH_SLOWDOWN;
    public static final ForgeConfigSpec.BooleanValue WARS;
    public static final ForgeConfigSpec.BooleanValue WARS_ON_PLAYERS;
    public static final ForgeConfigSpec.IntValue MAX_WARS;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.comment("Calendrier").push("temps");
        DAYS_PER_MONTH = b.comment("Jours Minecraft par mois").defineInRange("joursParMois", 5, 1, 120);
        MONTHS_PER_YEAR = b.comment("Mois par an").defineInRange("moisParAn", 12, 1, 24);
        SEASONS = b.comment("Saisons : en hiver les cultures à ciel ouvert ne poussent plus, les prix de la nourriture suivent les stocks")
                .define("saisons", true);
        b.pop();

        b.comment("Population (durées en minutes de jeu ; 1 jour Minecraft = 20 minutes)").push("population");
        PREGNANCY_MINUTES = b.comment("Durée d'une grossesse").defineInRange("grossesseMinutes", 20, 1, 100_000);
        ADULTHOOD_MINUTES = b.comment("Âge auquel un enfant devient adulte").defineInRange("ageAdulteMinutes", 120, 1, 1_000_000);
        LIFESPAN_MIN_MINUTES = b.comment("Espérance de vie minimale (mort de vieillesse)").defineInRange("vieMinMinutes", 1200, 10, 10_000_000);
        LIFESPAN_MAX_MINUTES = b.comment("Espérance de vie maximale (mort de vieillesse)").defineInRange("vieMaxMinutes", 1800, 10, 10_000_000);
        BIRTH_CHANCE_PER_DAY = b.comment("Chance par jour qu'un couple éligible attende un enfant").defineInRange("chanceNaissanceParJour", 0.35, 0.0, 1.0);
        COUPLE_AFFINITY = b.comment("Affinité (0-100) à partir de laquelle deux colons forment un couple").defineInRange("affiniteCouple", 80, 1, 100);
        ARRIVAL_CHANCE_PER_DAY = b.comment("Chance de base par jour qu'un voyageur s'installe (multipliée par l'attrait de la colonie)").defineInRange("chanceArriveeParJour", 0.12, 0.0, 1.0);
        EPIDEMICS = b.comment("Épidémies : fièvre, flux et peste, contagion, guérisseurs et quarantaines")
                .define("epidemies", true);
        DOWNED_SECONDS = b.comment("Secondes passées « à terre » avant de mourir (un soin ou une pomme dorée le sauve)").defineInRange("aTerreSecondes", 60, 1, 3600);
        b.pop();

        b.comment("Colonie").push("colonie");
        COLONY_RADIUS = b.comment("Rayon de la zone d'une colonie autour de l'hôtel de ville (blocs)").defineInRange("rayon", 48, 16, 512);
        MAX_COLONISTS = b.comment("Nombre maximal de PNJ actifs par colonie").defineInRange("maxColons", 100, 1, 1000);
        FOUNDING_MIN_MEMBERS = b.comment("Personnes nécessaires pour fonder un village (dont au moins un bâtisseur)").defineInRange("membresFondation", 5, 1, 100);
        FOUNDING_PROVISIONS = b.comment("Provisions à réunir dans l'hôtel de ville pour fonder (points de nourriture : un pain = 5)").defineInRange("provisionsFondation", 120, 0, 100_000);
        RECRUIT_VILLAGER_REPUTATION = b.comment("Réputation (celle du jeu de base : commerce, guérison…) nécessaire auprès d'un villageois pour le recruter").defineInRange("reputationRecrutement", 20, 0, 1000);
        b.pop();

        b.comment("Monde").push("monde");
        MAP_SIZE = b.comment("Côté de la carte en blocs (bordure du monde Colonie)").defineInRange("tailleCarte", 2048, 256, 60_000);
        SITES_IN_NORMAL_WORLDS = b.comment("Placer aussi les lieux (bourg de départ, villages, villes, châteaux…) dans les mondes normaux, pas seulement dans le type de monde Colonie")
                .define("lieuxDansLesMondesNormaux", true);
        NEWS_BY_RUMOR = b.comment("Les nouvelles lointaines (pillages, raids, clans…) n'arrivent aux joueurs que par les rumeurs, de ville en ville ; faux : tout le monde les apprend tout de suite")
                .define("nouvellesParRumeurs", true);
        RELIGION = b.comment("Religion : messe le dimanche (quête et aumône), jours saints à chaque saison (Pâques, Saint-Jean, Moissons, Noël) et pèlerinages entre villes")
                .define("religion", true);
        BUILD_DISTANCE = b.comment("Distance (au-delà du rayon du lieu) à laquelle un lieu prévu est construit quand un joueur approche").defineInRange("distanceConstruction", 128, 16, 1024);
        BUILD_BUDGET_MS = b.comment("Temps de calcul (ms) accordé par tick aux chantiers des lieux générés").defineInRange("budgetChantierMs", 12, 1, 45);
        TRIBUTE_RATE = b.comment("Part du trésor d'un vassal versée chaque jour à son suzerain").defineInRange("tribut", 0.05, 0.0, 0.5);
        BUILD_TICKS_PER_BLOCK = b.comment("Ticks pour qu'un bâtisseur moyen pose un bloc (divisé par son efficacité)").defineInRange("ticksParBloc", 10, 1, 200);
        TREE_GROWTH_SLOWDOWN = b.comment("Les pousses mettent N fois plus de temps à devenir des arbres (1 : vitesse du jeu de base ; la poudre d'os marche toujours)")
                .defineInRange("lenteurArbres", 6, 1, 100);
        WARS = b.comment("Politique entre villes : humeurs, traités, guerres pour les mines et les ports, sièges, mercenaires")
                .define("guerres", true);
        WARS_ON_PLAYERS = b.comment("Les puissances de PNJ peuvent déclarer la guerre à la colonie libre d'un joueur (faux : seul le joueur déclare ses guerres)")
                .define("guerresContreJoueurs", false);
        MAX_WARS = b.comment("Nombre de guerres en même temps dans le monde").defineInRange("guerresMax", 2, 0, 20);
        b.pop();

        SPEC = b.build();
    }

    /** Minutes de jeu → ticks. */
    public static long minutesToTicks(int minutes) {
        return minutes * 1200L;
    }
}
