package fr.colonie.world;

import fr.colonie.ColonieMod;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.JobType;
import fr.colonie.colony.Ranks;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import fr.colonie.population.PopulationService;
import fr.colonie.skills.Skill;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Les clans de bandits. De temps en temps, une bande s'installe dans les bois près d'une route : un chef et
 * quelques brigands, dans un camp à palissade. Ils guettent les caravanes de marchands ; chaque pillage les
 * enrichit et attire de nouvelles recrues. Ils détroussent aussi les voyageurs (les joueurs) loin des villes. Quand le
 * clan devient grand (six brigands ou plus), il ose attaquer une ville : la garde se défend. Un clan dont tous les membres sont morts est anéanti, et son butin reste dans
 * le camp.
 * <p>
 * Près d'un joueur, tout se passe pour de vrai (combats, pillage) ; loin des joueurs, les combats sont tirés au
 * sort selon les niveaux des combattants, et on en parle dans tout le royaume.
 */
public class Bandits extends SavedData {
    private static final String NAME = "colonie_bandits";
    /** Assez grand pour attaquer une ville. */
    public static final int RAID_SIZE = 6;
    private static final int MAX_MEMBERS = 14;
    private static final double SHOW = 140, HIDE = 180;
    /** Les recrues viennent des villes à moins de cette distance du camp. */
    private static final double RECRUIT_RANGE = 600;

    /** Il faut au moins tant de désespérés autour d'un endroit pour qu'une bande s'y forme. */
    private static final int MIN_DESPERATE = 4;
    /** Jusqu'où la bande s'éloigne de son camp pour tendre une embuscade sur les chemins. */
    private static final double PROWL = 350;
    /** Chance (une sur tant, chaque seconde) qu'une proie à portée soit attaquée : deux minutes en moyenne. */
    private static final int PROWL_ODDS = 120;
    /** Répit d'un joueur entre deux embuscades (ticks). */
    private static final long HOLDUP_REST = 20 * 60 * 20;

    public static final int ORDER_NONE = 0, ORDER_AMBUSH = 1, ORDER_RAID = 2, ORDER_HOLDUP = 3;

    public static final class Clan {
        public int id;
        public String name = "";
        public BlockPos camp = BlockPos.ZERO;
        public boolean built;
        public boolean alive = true;
        @Nullable
        public BlockPos chest;
        /** Butin amassé (en émeraudes) et ce qui est déjà dans le coffre du camp. */
        public long loot, stashed;
        /** Marchandises volées (vraies piles d'objets), en attente d'être rangées dans le coffre du camp. */
        public final List<ItemStack> goods = new ArrayList<>();
        public long founded, lastRaidDay = -100;
        public int robberies, raids;
        /** Joueurs brigands qui ont rejoint le clan, et leur part du butin pas encore touchée (émeraudes). */
        public final Map<UUID, Long> shares = new HashMap<>();

        // ordres en cours (non sauvegardés : un redémarrage les annule)
        public transient int order;
        @Nullable
        public transient UUID ambushMerchant;
        public transient int ambushCaravan;
        /** Le joueur détroussé, et les brigands envoyés contre lui. */
        @Nullable
        public transient UUID prey;
        public final transient List<UUID> party = new ArrayList<>();
        public transient long orderEnd;
        @Nullable
        public transient BlockPos raidHall, raidSpot;
        /** La porte par où entrer (poste de garde), ou null. */
        @Nullable
        public transient BlockPos raidGate;
        transient boolean raidLive;

        CompoundTag save(HolderLookup.Provider registries) {
            CompoundTag t = new CompoundTag();
            t.putInt("id", id);
            t.putString("name", name);
            t.putLong("camp", camp.asLong());
            t.putBoolean("built", built);
            t.putBoolean("alive", alive);
            if (chest != null) t.putLong("chest", chest.asLong());
            t.putLong("loot", loot);
            t.putLong("stashed", stashed);
            t.putLong("founded", founded);
            t.putLong("lastRaid", lastRaidDay);
            t.putInt("robberies", robberies);
            t.putInt("raids", raids);
            CompoundTag sh = new CompoundTag();
            shares.forEach((u, v) -> sh.putLong(u.toString(), v));
            t.put("shares", sh);
            ListTag gl = new ListTag();
            for (ItemStack it : goods) if (!it.isEmpty()) gl.add(it.save(registries));
            t.put("goods", gl);
            return t;
        }

        static Clan load(CompoundTag t, HolderLookup.Provider registries) {
            Clan c = new Clan();
            c.id = t.getInt("id");
            c.name = t.getString("name");
            c.camp = BlockPos.of(t.getLong("camp"));
            c.built = t.getBoolean("built");
            c.alive = t.getBoolean("alive");
            if (t.contains("chest")) c.chest = BlockPos.of(t.getLong("chest"));
            c.loot = t.getLong("loot");
            c.stashed = t.getLong("stashed");
            c.founded = t.getLong("founded");
            c.lastRaidDay = t.getLong("lastRaid");
            c.robberies = t.getInt("robberies");
            c.raids = t.getInt("raids");
            CompoundTag sh = t.getCompound("shares");
            for (String k : sh.getAllKeys()) {
                try {
                    c.shares.put(UUID.fromString(k), sh.getLong(k));
                } catch (IllegalArgumentException ignored) {
                }
            }
            for (Tag g : t.getList("goods", Tag.TAG_COMPOUND)) ItemStack.parse(registries, g).ifPresent(c.goods::add);
            return c;
        }
    }

    private final List<Clan> clans = new ArrayList<>();
    private int nextId = 1;
    private long lastDay = -1;
    /** Membres vivants de chaque clan (recalculé à chaque passage). */
    private final transient Map<Integer, List<NpcRecord>> members = new HashMap<>();

    public static Bandits get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(Bandits::new, Bandits::load, null), NAME);
    }

    public List<Clan> all() {
        return clans;
    }

    @Nullable
    public Clan byId(int id) {
        for (Clan c : clans) if (c.id == id) return c;
        return null;
    }

    public List<NpcRecord> members(Clan c) {
        return members.getOrDefault(c.id, List.of());
    }

    /** Ce bandit est-il en train d'attaquer une ville ? (il s'en prend alors à tous les habitants) */
    public static boolean raiding(ServerLevel level, NpcRecord r) {
        Clan c = get(level).byId(r.clan());
        return c != null && c.order == ORDER_RAID;
    }

    // ================================================================ chaque seconde

    public static void tick(ServerLevel level) {
        WorldPlan plan = WorldPlan.get(level);
        if (!plan.planned()) return;
        Bandits data = get(level);
        data.census(level);
        long day = level.getDayTime() / 24000L;
        if (day != data.lastDay) {
            boolean first = data.lastDay < 0;
            data.lastDay = day;
            if (!first) data.daily(level, plan, day);
            data.setDirty();
        }
        for (Clan c : new ArrayList<>(data.clans)) {
            if (!c.alive) continue;
            List<NpcRecord> m = data.members(c);
            if (m.isEmpty()) {
                data.destroy(level, c);
                continue;
            }
            data.camp(level, c, m);
            data.leadAmbush(level, c);
            if (c.order == ORDER_AMBUSH) data.ambushing(level, c, m);
            else if (c.order == ORDER_RAID) data.raiding(level, plan, c, m);
            else if (c.order == ORDER_HOLDUP) data.holdingUp(level, c);
            else {
                data.lookForCaravans(level, c);
                if (c.order == ORDER_NONE) data.lookForTravellers(level, c);
            }
        }
    }

    private void census(ServerLevel level) {
        members.clear();
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (r.clan() != 0 && r.status() == NpcRecord.Status.VIVANT) members.computeIfAbsent(r.clan(), k -> new ArrayList<>()).add(r);
        }
    }

    private void daily(ServerLevel level, WorldPlan plan, long day) {
        RandomSource rnd = level.random;
        int alive = 0;
        for (Clan c : clans) {
            if (!c.alive) continue;
            alive++;
            List<NpcRecord> m = members(c);
            // de nouvelles recrues : toujours tant que la bande est petite, puis si le butin le permet
            if (m.size() < MAX_MEMBERS && (m.size() < RAID_SIZE || c.loot >= 25L * (m.size() - 3))) {
                NpcRecord r = recruit(level, c, NpcRole.BANDIT);
                if (r != null && c.built && Wanderers.playerNear(level, c.camp, SHOW) && level.isLoaded(c.camp)) spawnAtCamp(level, c, r);
            }
            for (NpcRecord r : m) Ranks.fight(r, 15); // escarmouches, chasse : ils s'aguerrissent
            // un grand clan ose attaquer une ville
            if (m.size() >= RAID_SIZE && day - c.lastRaidDay >= 3 && c.order == ORDER_NONE && rnd.nextFloat() < 0.5f) {
                BlockPos hall = target(level, c);
                if (hall != null) startRaid(level, c, hall, day);
            }
        }
        int max = Math.max(1, Math.min(4, 1 + ColonieWorld.roadLinks(plan).size() / 2));
        // pas plus de bandes que de villes peuplées : sinon elles videraient la première ville de tous ses bras
        int towns = 0;
        for (BlockPos hall : ColonyData.get(level).townHalls()) {
            ColonyData.Colony col = ColonyData.get(level).colony(hall);
            if (col != null && col.npcOwned) towns++;
        }
        max = Math.min(max, towns);
        // la toute première bande n'attend pas : un royaume a toujours ses brigands
        if (alive < max && (clans.isEmpty() || rnd.nextFloat() < 0.35f)) found(level, plan);
    }

    // ================================================================ fondation

    /** Une nouvelle bande s'installe dans les bois, près d'une route. */
    @Nullable
    public Clan found(ServerLevel level, WorldPlan plan) {
        // la toute première bande du monde vit dans les bois depuis longtemps : comme les habitants du bourg, elle fait
        // partie du peuplement de départ. Ensuite, un brigand est toujours quelqu'un qui a quitté sa ville.
        boolean old = clans.isEmpty();
        BlockPos spot = campSpot(level, plan, old);
        if (spot == null) return null;
        RandomSource rnd = level.random;
        Clan c = new Clan();
        c.id = nextId++;
        c.camp = spot;
        c.founded = level.getDayTime() / 24000L;
        NpcRecord chief = old ? outlaw(level, c, NpcRole.BANDIT_CHIEF) : recruit(level, c, NpcRole.BANDIT_CHIEF);
        if (chief == null) {
            nextId--;
            return null;
        }
        // le chef s'est fait la main avant de prendre le maquis
        if (Ranks.level(chief) < 8) chief.skills().addXp(Skill.COMBAT, 25L * 7 * 7);
        c.name = BanditNames.clan(rnd, chief.fullName());
        int n = 2 + rnd.nextInt(3);
        for (int i = 0; i < n; i++) {
            if (old) outlaw(level, c, NpcRole.BANDIT);
            else recruit(level, c, NpcRole.BANDIT);
        }
        clans.add(c);
        setDirty();
        Site near = nearestSite(plan, spot);
        Wanderers.news(level, spot, Component.translatable("bandits.colonie.founded", near == null ? "?" : near.name, c.name, chief.fullName())
                .withStyle(ChatFormatting.DARK_RED));
        ColonieMod.LOGGER.info("Bandits : nouveau clan « {} » en {} {} (chef {})", c.name, spot.getX(), spot.getZ(), chief.fullName());
        return c;
    }

    /** Ajoute des brigands au clan (commande de test). */
    public void grow(ServerLevel level, Clan c, int n) {
        for (int i = 0; i < n; i++) {
            NpcRecord r = recruit(level, c, NpcRole.BANDIT);
            if (r == null) break;
            if (c.built && level.isLoaded(c.camp) && Wanderers.playerNear(level, c.camp, SHOW)) spawnAtCamp(level, c, r);
        }
        setDirty();
    }

    /** Un brigand de la première bande : il n'a jamais été d'ici (peuplement de départ du monde). */
    private NpcRecord outlaw(ServerLevel level, Clan c, NpcRole role) {
        NpcRecord r = NpcRegistry.get(level.getServer()).getOrCreate(level.getServer(), UUID.randomUUID(), level.random);
        enlist(level, c, r, role);
        return r;
    }

    /** Il entre dans la bande, sous un surnom de brigand. */
    private void enlist(ServerLevel level, Clan c, NpcRecord r, NpcRole role) {
        r.setHall(null);
        r.setFamilyName(BanditNames.nickname(level.random, r.female()));
        r.setRole(role);
        r.setJob(null);
        r.setClan(c.id);
        members.computeIfAbsent(c.id, k -> new ArrayList<>()).add(r);
    }

    /**
     * Une recrue : un habitant sans travail ni famille d'une ville voisine (à moins de 600 blocs du camp) qui prend le
     * maquis. Rien ne se crée : s'il n'y a personne de trop en ville (voir {@link Wanderers#surplus}), le clan ne
     * grandit pas. Il quitte sa maison et sa ville,
     * et prend un surnom de brigand.
     */
    @Nullable
    private NpcRecord recruit(ServerLevel level, Clan c, NpcRole role) {
        NpcRecord r = Wanderers.takeForGood(level, c.camp, RECRUIT_RANGE,
                role == NpcRole.BANDIT_CHIEF ? Comparator.comparingInt((NpcRecord x) -> x.skills().level(Skill.COMBAT)).reversed() : null);
        if (r == null) return null;
        String before = r.fullName();
        BlockPos town = r.hall();
        fr.colonie.population.PopulationService.releaseHome(level, r);
        enlist(level, c, r, role);
        Site from = WorldPlan.get(level).byHall(town);
        if (from != null) {
            Wanderers.tellNear(level, from.center, from.radius() + 120, Component.translatable("bandits.colonie.deserted",
                    before, from.name, r.fullName()).withStyle(ChatFormatting.GRAY));
        }
        ColonieMod.LOGGER.info("Bandits : {} quitte {} et rejoint « {} »", before, from == null ? "?" : from.name, c.name);
        return r;
    }

    @Nullable
    private BlockPos campSpot(ServerLevel level, WorldPlan plan, boolean first) {
        RandomSource rnd = level.random;
        Terrain t = new Terrain(level);
        WorldBorder wb = level.getWorldBorder();
        List<Site[]> links = ColonieWorld.roadLinks(plan);
        // Au début, seules les villes déjà visitées sont peuplées : une bande ne peut se former qu'autour d'elles.
        Map<BlockPos, Integer> poor = Wanderers.surplus(level);
        List<BlockPos> towns = new ArrayList<>();
        if (first) {
            ColonyData data = ColonyData.get(level);
            for (BlockPos hall : data.townHalls()) {
                ColonyData.Colony col = data.colony(hall);
                if (col != null && col.npcOwned) towns.add(hall);
            }
        } else towns.addAll(poor.keySet());
        if (towns.isEmpty()) return null;
        for (int attempt = 0; attempt < 160; attempt++) {
            int x, z;
            if (!links.isEmpty() && attempt < 80) {
                Site[] l = links.get(rnd.nextInt(links.size()));
                double f = 0.2 + rnd.nextDouble() * 0.6;
                double ax = l[0].center.getX(), az = l[0].center.getZ(), bx = l[1].center.getX(), bz = l[1].center.getZ();
                double len = Math.max(1, Math.hypot(bx - ax, bz - az));
                double off = (45 + rnd.nextInt(50)) * (rnd.nextBoolean() ? 1 : -1);
                x = (int) (ax + (bx - ax) * f - (bz - az) / len * off);
                z = (int) (az + (bz - az) * f + (bx - ax) / len * off);
            } else {
                // pas de place le long des routes : dans les bois autour d'une ville peuplée
                BlockPos town = towns.get(rnd.nextInt(towns.size()));
                double a = rnd.nextDouble() * Math.PI * 2, d = 150 + rnd.nextDouble() * 250;
                x = (int) (town.getX() + Math.cos(a) * d);
                z = (int) (town.getZ() + Math.sin(a) * d);
            }
            if (x < wb.getMinX() + 40 || x > wb.getMaxX() - 40 || z < wb.getMinZ() + 40 || z > wb.getMaxZ() - 40) continue;
            // il faut assez de désespérés dans les villes voisines pour former une bande (la première a déjà ses hommes)
            int recruits = 0;
            for (BlockPos t0 : towns) {
                if (Math.hypot(t0.getX() - x, t0.getZ() - z) <= RECRUIT_RANGE) recruits += first ? MIN_DESPERATE : poor.get(t0);
            }
            if (recruits < MIN_DESPERATE) continue;
            boolean ok = true;
            for (Site s : plan.sites()) {
                double d = Math.hypot(s.center.getX() - x, s.center.getZ() - z);
                if (d < s.radius() + 70) ok = false;
            }
            for (Clan c : clans) {
                if (c.alive && Math.hypot(c.camp.getX() - x, c.camp.getZ() - z) < 250) ok = false;
            }
            if (!ok) continue;
            int h = t.surface(x, z);
            if (h < t.seaLevel() || t.water(x, z, h)) continue;
            // assez plat : pas de falaise sous le camp
            int spread = 0;
            for (int a = 0; a < 360 && spread < 99; a += 45) {
                for (int rr : new int[]{7, 13}) {
                    int ox = (int) Math.round(Math.cos(Math.toRadians(a)) * rr), oz = (int) Math.round(Math.sin(Math.toRadians(a)) * rr);
                    int hh = t.surface(x + ox, z + oz);
                    if (t.water(x + ox, z + oz, hh)) spread = 99;
                    spread = Math.max(spread, Math.abs(hh - h));
                }
            }
            if (spread > (attempt < 100 ? 3 : 5)) continue;
            return new BlockPos(x, h, z);
        }
        return null;
    }

    @Nullable
    static Site nearestSite(WorldPlan plan, BlockPos p) {
        return plan.sites().stream().filter(s -> s.kind.populated)
                .min(Comparator.comparingDouble(s -> s.center.distSqr(p))).orElse(null);
    }

    // ================================================================ le camp

    private void camp(ServerLevel level, Clan c, List<NpcRecord> m) {
        boolean near = Wanderers.playerNear(level, c.camp, SHOW) && level.isPositionEntityTicking(c.camp)
                && level.isLoaded(c.camp.offset(16, 0, 16)) && level.isLoaded(c.camp.offset(-16, 0, -16));
        if (near && !c.built) {
            c.chest = BanditCamp.build(level, c.camp, level.random);
            c.built = true;
            setDirty();
        }
        if (near && c.chest != null && c.loot > c.stashed) {
            int put = BanditCamp.stash(level, c.chest, (int) Math.min(64, c.loot - c.stashed));
            c.stashed = Math.min(c.loot, c.stashed + put);
            setDirty();
        }
        if (near && c.chest != null && !c.goods.isEmpty() && level.isLoaded(c.chest)
                && level.getBlockEntity(c.chest) instanceof net.minecraft.world.Container box) {
            // les marchandises volées sont rangées pour de vrai dans le coffre du camp ; ce qui ne rentre pas attend
            List<ItemStack> left = new ArrayList<>();
            for (ItemStack it : c.goods) {
                ItemStack rest = fr.colonie.population.Inheritance.insert(box, it);
                if (!rest.isEmpty()) left.add(rest);
            }
            box.setChanged();
            c.goods.clear();
            c.goods.addAll(left);
            setDirty();
        }
        boolean away = c.order == ORDER_RAID && c.raidLive;
        if (near && !away) {
            for (NpcRecord r : m) {
                if (Wanderers.body(level, r.id()) == null) spawnAtCamp(level, c, r);
            }
        }
        // loin de tout joueur : retour sur le papier
        for (NpcRecord r : m) {
            ColonistEntity b = Wanderers.body(level, r.id());
            if (b != null && !Wanderers.playerNear(level, b.getX(), b.getZ(), HIDE)) b.vanish();
        }
    }

    private static void spawnAtCamp(ServerLevel level, Clan c, NpcRecord r) {
        RandomSource rnd = level.random;
        for (int i = 0; i < 6; i++) {
            BlockPos p = Wanderers.surface(level, c.camp.getX() - 4 + rnd.nextInt(9), c.camp.getZ() - 3 + rnd.nextInt(7));
            if (!Wanderers.dry(level, p) || !level.getBlockState(p).isAir() || !Wanderers.unseen(level, p)) continue;
            arm(Wanderers.spawn(level, r, p), r, rnd);
            return;
        }
    }

    /** Armes et bourse d'un bandit qui apparaît. */
    private static void arm(@Nullable ColonistEntity b, NpcRecord r, RandomSource rnd) {
        if (b == null) return;
        boolean chief = r.role() == NpcRole.BANDIT_CHIEF;
        int lvl = Ranks.level(r);
        ItemStack weapon = new ItemStack(chief || lvl >= 16 ? Items.IRON_SWORD : lvl >= 8 ? (rnd.nextBoolean() ? Items.IRON_AXE : Items.IRON_SWORD)
                : (rnd.nextBoolean() ? Items.STONE_AXE : Items.STONE_SWORD));
        b.setItemSlot(EquipmentSlot.MAINHAND, weapon);
        b.setDropChance(EquipmentSlot.MAINHAND, 0.15f);
        // cuir sombre, et mailles pour le chef et les vieux brigands
        ItemStack hood = new ItemStack(Items.LEATHER_HELMET);
        hood.set(net.minecraft.core.component.DataComponents.DYED_COLOR, new net.minecraft.world.item.component.DyedItemColor(0x2B2B2B, false));
        b.setItemSlot(EquipmentSlot.HEAD, hood);
        b.setDropChance(EquipmentSlot.HEAD, 0.05f);
        b.setItemSlot(EquipmentSlot.CHEST, new ItemStack(chief || lvl >= 15 ? Items.CHAINMAIL_CHESTPLATE : Items.LEATHER_CHESTPLATE));
        b.setDropChance(EquipmentSlot.CHEST, 0.1f);
        if (chief || lvl >= 12) {
            b.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.LEATHER_LEGGINGS));
            b.setDropChance(EquipmentSlot.LEGS, 0.05f);
        }
        if (b.getInventory().isEmpty()) b.getInventory().addItem(new ItemStack(Items.EMERALD, (chief ? 4 : 1) + rnd.nextInt(3)));
        Ranks.applyStats(b, lvl);
        b.setHealth(b.getMaxHealth());
    }

    /** Tout le clan est mort : le camp reste, avec le butin. */
    private void destroy(ServerLevel level, Clan c) {
        c.alive = false;
        c.order = ORDER_NONE;
        setDirty();
        Wanderers.news(level, c.camp, Component.translatable("bandits.colonie.destroyed", c.name).withStyle(ChatFormatting.GOLD));
        ColonieMod.LOGGER.info("Bandits : {} anéantis", c.name);
    }

    // ================================================================ caravanes

    /** Une caravane passe près d'un camp (sur le papier) : embuscade, tirée au sort. */
    static void onCaravanPassing(ServerLevel level, Caravans.Caravan car, BlockPos p) {
        if (car.ambushed || !car.laden()) return;
        Bandits data = get(level);
        for (Clan c : data.clans) {
            if (!c.alive || c.order != ORDER_NONE) continue;
            if (Math.hypot(c.camp.getX() - p.getX(), c.camp.getZ() - p.getZ()) > 110) continue;
            if (level.random.nextInt(60) != 0) continue;
            car.ambushed = true;
            data.virtualAmbush(level, c, car);
            return;
        }
    }

    private void virtualAmbush(ServerLevel level, Clan c, Caravans.Caravan car) {
        RandomSource rnd = level.random;
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        List<NpcRecord> m = new ArrayList<>(members(c));
        java.util.Collections.shuffle(m, new java.util.Random(rnd.nextLong()));
        List<NpcRecord> party = m.subList(0, Math.min(5, m.size()));
        double attack = 0, defense = 5;
        for (NpcRecord r : party) attack += Ranks.level(r) + 3;
        List<NpcRecord> escorts = new ArrayList<>();
        for (UUID u : car.escorts) {
            NpcRecord e = reg.find(u);
            if (e != null && e.status() == NpcRecord.Status.VIVANT) {
                escorts.add(e);
                defense += Ranks.level(e) * 1.3 + 3;
            }
        }
        Site near = nearestSite(WorldPlan.get(level), c.camp);
        String place = near == null ? "?" : near.name;
        if (rnd.nextDouble() < attack / (attack + defense)) {
            int g = Caravans.rob(level, car, c.goods);
            c.loot += g;
            share(c, g);
            c.robberies++;
            for (NpcRecord e : escorts) {
                if (rnd.nextFloat() < 0.4f) kill(level, e);
                else Ranks.fight(e, 30);
            }
            for (NpcRecord r : party) Ranks.fight(r, 40);
            Wanderers.news(level, c.camp, Component.translatable("bandits.colonie.robbed", Caravans.describe(level, car), c.name, place)
                    .withStyle(ChatFormatting.RED));
        } else {
            NpcRecord dead = weakest(party);
            if (dead != null) kill(level, dead);
            for (NpcRecord e : escorts) Ranks.fight(e, 80);
            Wanderers.news(level, c.camp, Component.translatable("bandits.colonie.repelled_caravan", Caravans.describe(level, car), c.name, place)
                    .withStyle(ChatFormatting.GREEN));
        }
        setDirty();
    }

    /** Une vraie caravane passe près d'un camp habité : les bandits sortent du bois. Plus loin, ils l'attendent parfois en chemin. */
    private void lookForCaravans(ServerLevel level, Clan c) {
        if (level.random.nextInt(PROWL_ODDS) == 0) {
            for (Caravans.Caravan car : Caravans.get(level).all()) {
                if (!car.live || car.ambushed || !car.laden()) continue;
                ColonistEntity m = Wanderers.body(level, car.merchant);
                if (m == null || !onTheRoad(level, c, m.blockPosition())) continue;
                if (forceAmbush(level, c, m.blockPosition())) return;
            }
        }
        int bodies = 0;
        for (NpcRecord r : members(c)) {
            ColonistEntity b = Wanderers.body(level, r.id());
            if (b != null && b.distanceToSqr(c.camp.getX(), b.getY(), c.camp.getZ()) < 60 * 60) bodies++;
        }
        if (bodies < 2) return;
        for (Caravans.Caravan car : Caravans.get(level).all()) {
            if (!car.live || car.ambushed || !car.laden()) continue;
            ColonistEntity m = Wanderers.body(level, car.merchant);
            if (m == null || m.distanceToSqr(c.camp.getX(), m.getY(), c.camp.getZ()) > 110 * 110) continue;
            car.ambushed = true;
            c.order = ORDER_AMBUSH;
            c.ambushMerchant = car.merchant;
            c.ambushCaravan = car.id;
            c.orderEnd = level.getGameTime() + 20 * 180;
            Wanderers.tellNear(level, m.blockPosition(), 96, Component.translatable("bandits.colonie.ambush", c.name,
                    Caravans.describe(level, car)).withStyle(ChatFormatting.RED));
            return;
        }
    }

    /** Cet endroit est-il à portée du clan, et loin de toute ville ? */
    private static boolean onTheRoad(ServerLevel level, Clan c, BlockPos p) {
        if (Math.hypot(c.camp.getX() - p.getX(), c.camp.getZ() - p.getZ()) > PROWL) return false;
        for (BlockPos hall : ColonyData.get(level).townHalls()) {
            if (Math.hypot(hall.getX() - p.getX(), hall.getZ() - p.getZ()) < ColonyData.radius(hall) + 24) return false;
        }
        return true;
    }

    // ================================================================ les voyageurs détroussés

    /** Prochaine embuscade possible contre chaque joueur (temps du jeu). */
    private final transient Map<UUID, Long> spared = new HashMap<>();

    /** Un joueur voyage loin des villes, dans les parages du clan : une embuscade l'attend peut-être. */
    private void lookForTravellers(ServerLevel level, Clan c) {
        if (level.getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL) return;
        for (ServerPlayer p : level.players()) {
            if (!prey(p) || level.getGameTime() < spared.getOrDefault(p.getUUID(), 0L)) continue;
            if (level.random.nextInt(PROWL_ODDS) != 0 || !onTheRoad(level, c, p.blockPosition())) continue;
            if (p.getY() < level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getBlockX(), p.getBlockZ()) - 6) continue; // sous terre
            if (holdUp(level, c, p)) return;
        }
    }

    /** Un joueur qu'on peut détrousser : vivant, qui joue pour de vrai, et pas brigand lui-même. */
    private static boolean prey(ServerPlayer p) {
        return p.isAlive() && !p.isCreative() && !p.isSpectator() && !fr.colonie.player.PlayerData.isBrigand(p);
    }

    /** Les brigands sortent du bois contre ce joueur : deux contre un voyageur sans armure, jusqu'à quatre s'il est bien équipé. */
    public boolean holdUp(ServerLevel level, Clan c, ServerPlayer p) {
        if (c.order != ORDER_NONE) return false;
        BlockPos from = null;
        for (int t = 0; t < 24 && from == null; t++) {
            double a = level.random.nextDouble() * Math.PI * 2, d = 22 + level.random.nextInt(20);
            BlockPos s = Wanderers.surface(level, (int) (p.getX() + Math.cos(a) * d), (int) (p.getZ() + Math.sin(a) * d));
            if (Math.abs(s.getY() - p.getY()) < 14 && Wanderers.dry(level, s) && level.isPositionEntityTicking(s) && Wanderers.unseen(level, s)) from = s;
        }
        if (from == null) return false; // en terrain découvert, pas de surprise : ils attendent un meilleur moment
        int want = p.getArmorValue() < 6 ? 2 : p.getArmorValue() < 14 ? 3 : 4;
        c.party.clear();
        for (NpcRecord r : members(c)) {
            if (c.party.size() >= want) break;
            if (r.role() == NpcRole.BANDIT_CHIEF && members(c).size() > want) continue; // le chef reste au camp
            ColonistEntity b = Wanderers.body(level, r.id());
            if (b != null) {
                if (b.isDowned() || !Wanderers.unseen(level, b)) continue;
                b.vanish();
            }
            b = Wanderers.spawn(level, r, from);
            if (b == null) continue;
            arm(b, r, level.random);
            c.party.add(r.id());
        }
        if (c.party.isEmpty()) return false;
        c.order = ORDER_HOLDUP;
        c.prey = p.getUUID();
        c.orderEnd = level.getGameTime() + 20 * 120;
        spared.put(p.getUUID(), level.getGameTime() + HOLDUP_REST);
        p.sendSystemMessage(Component.translatable("bandits.colonie.holdup", c.name).withStyle(ChatFormatting.RED));
        ColonieMod.LOGGER.info("Bandits : « {} » tend une embuscade à un joueur ({} brigands)", c.name, c.party.size());
        return true;
    }

    private void holdingUp(ServerLevel level, Clan c) {
        ServerPlayer p = c.prey == null ? null : level.getServer().getPlayerList().getPlayer(c.prey);
        boolean fighting = false;
        for (UUID u : c.party) {
            ColonistEntity b = Wanderers.body(level, u);
            fighting |= b != null && !b.isDowned();
        }
        boolean gone = p == null || p.level() != level || !prey(p);
        if (fighting && !gone && level.getGameTime() < c.orderEnd) return;
        if (!fighting && !gone) p.sendSystemMessage(Component.translatable("bandits.colonie.holdup_won", c.name).withStyle(ChatFormatting.GREEN));
        for (UUID u : c.party) {
            ColonistEntity b = Wanderers.body(level, u);
            if (b == null || b.isDowned()) continue;
            b.setTarget(null);
            Wanderers.fade(level, b); // ils retournent dans les bois
        }
        c.party.clear();
        c.prey = null;
        c.order = ORDER_NONE;
    }

    // ================================================================ les joueurs du clan

    /** Un joueur brigand qui a dit au chef « je pars en embuscade » : jusqu'à quand. */
    private final transient Map<UUID, Long> leading = new HashMap<>();

    /** Une part du butin pour chaque joueur du clan (les bandits du clan comptent chacun pour une part). */
    private void share(Clan c, long gain) {
        if (c.shares.isEmpty() || gain <= 0) return;
        int heads = members(c).size() + c.shares.size();
        long part = Math.max(1, gain / Math.max(1, heads));
        c.shares.replaceAll((u, v) -> v + part);
        setDirty();
    }

    /** Le clan dont ce joueur fait partie, ou null. */
    @Nullable
    public static Clan clanOf(ServerLevel level, UUID player) {
        for (Clan c : get(level).clans) if (c.alive && c.shares.containsKey(player)) return c;
        return null;
    }

    /** Le joueur quitte son clan (de lui-même, ou parce qu'il a fait amende honorable). */
    public static void leave(ServerLevel level, ServerPlayer p) {
        Clan c = clanOf(level, p.getUUID());
        if (c == null) return;
        c.shares.remove(p.getUUID());
        get(level).setDirty();
        p.sendSystemMessage(Component.translatable("clan.colonie.left", c.name).withStyle(ChatFormatting.GRAY));
    }

    private static fr.colonie.core.network.QuestOffer action(String id, Component title, Component tip) {
        return new fr.colonie.core.network.QuestOffer(fr.colonie.social.NpcActions.PREFIX + id, title, tip, fr.colonie.core.network.QuestOffer.ACTION);
    }

    /** Ce que le chef d'un clan propose à un joueur brigand. */
    public static List<fr.colonie.core.network.QuestOffer> actions(ServerPlayer p, ColonistEntity npc) {
        List<fr.colonie.core.network.QuestOffer> out = new ArrayList<>();
        if (npc.record().role() != NpcRole.BANDIT_CHIEF || !fr.colonie.player.PlayerData.isBrigand(p)) return out;
        Clan c = get(p.serverLevel()).byId(npc.record().clan());
        if (c == null || !c.alive) return out;
        Long mine = c.shares.get(p.getUUID());
        if (mine == null) {
            out.add(action("clan_join", Component.translatable("clan.colonie.join", c.name), Component.translatable("clan.colonie.join.tip")));
            return out;
        }
        out.add(action("clan_share", Component.translatable("clan.colonie.share", mine), Component.translatable("clan.colonie.share.tip", c.loot)));
        out.add(action("clan_ambush", Component.translatable("clan.colonie.ambush"), Component.translatable("clan.colonie.ambush.tip")));
        out.add(action("clan_leave", Component.translatable("clan.colonie.leave"), Component.translatable("clan.colonie.leave.tip")));
        return out;
    }

    public static boolean handle(ServerPlayer p, ColonistEntity npc, String a) {
        if (!a.startsWith("clan_")) return false;
        ServerLevel level = p.serverLevel();
        Bandits data = get(level);
        Clan c = data.byId(npc.record().clan());
        if (npc.record().role() != NpcRole.BANDIT_CHIEF || c == null || !c.alive || !fr.colonie.player.PlayerData.isBrigand(p)) return true;
        String chief = npc.record().firstName();
        switch (a) {
            case "clan_join" -> {
                Clan old = clanOf(level, p.getUUID());
                if (old == c) return true;
                if (old != null) leave(level, p);
                c.shares.put(p.getUUID(), 0L);
                p.sendSystemMessage(Component.translatable("clan.colonie.joined", chief, c.name).withStyle(ChatFormatting.DARK_RED));
                level.playSound(null, npc.blockPosition(), net.minecraft.sounds.SoundEvents.PILLAGER_CELEBRATE, net.minecraft.sounds.SoundSource.NEUTRAL, 1f, 1f);
            }
            case "clan_share" -> {
                long mine = c.shares.getOrDefault(p.getUUID(), 0L);
                long give = Math.min(mine, Math.max(0, c.loot));
                if (give <= 0) {
                    p.sendSystemMessage(Component.translatable("clan.colonie.share_none", chief).withStyle(ChatFormatting.GRAY));
                    return true;
                }
                c.shares.put(p.getUUID(), mine - give);
                c.loot -= give;
                c.stashed = Math.min(c.stashed, c.loot);
                for (long left = give; left > 0; left -= 64) {
                    ItemStack em = new ItemStack(Items.EMERALD, (int) Math.min(64, left));
                    if (!p.getInventory().add(em)) p.drop(em, false);
                }
                p.sendSystemMessage(Component.translatable("clan.colonie.share_paid", chief, give).withStyle(ChatFormatting.GOLD));
            }
            case "clan_ambush" -> {
                data.leading.put(p.getUUID(), level.getGameTime() + 20 * 60 * 10);
                p.sendSystemMessage(Component.translatable("clan.colonie.ambush_go", chief).withStyle(ChatFormatting.DARK_RED));
            }
            case "clan_leave" -> leave(level, p);
            default -> {
            }
        }
        data.setDirty();
        return true;
    }

    /** Un joueur du clan est parti en embuscade : dès qu'il est près d'une caravane, la bande sort du bois. */
    private void leadAmbush(ServerLevel level, Clan c) {
        if (leading.isEmpty() || c.order != ORDER_NONE) return;
        for (Map.Entry<UUID, Long> e : new ArrayList<>(leading.entrySet())) {
            if (!c.shares.containsKey(e.getKey())) continue;
            ServerPlayer p = level.getServer().getPlayerList().getPlayer(e.getKey());
            if (p == null || level.getGameTime() > e.getValue()) {
                leading.remove(e.getKey());
                continue;
            }
            for (Caravans.Caravan car : Caravans.get(level).all()) {
                ColonistEntity m = Wanderers.body(level, car.merchant);
                if (m == null || !car.laden() || car.ambushed || m.distanceToSqr(p) > 40 * 40) continue;
                if (forceAmbush(level, c, m.blockPosition())) {
                    leading.remove(e.getKey());
                    p.sendSystemMessage(Component.translatable("clan.colonie.ambush_now", c.name).withStyle(ChatFormatting.DARK_RED));
                    return;
                }
            }
        }
    }

    /** Commande d'admin : le clan tend une embuscade à la caravane visible la plus proche. */
    public boolean forceAmbush(ServerLevel level, Clan c, BlockPos from) {
        Caravans.Caravan best = null;
        ColonistEntity bestM = null;
        for (Caravans.Caravan car : Caravans.get(level).all()) {
            ColonistEntity m = Wanderers.body(level, car.merchant);
            if (m == null || m.distanceToSqr(from.getX(), m.getY(), from.getZ()) > 150 * 150) continue;
            if (bestM == null || m.distanceToSqr(from.getX(), m.getY(), from.getZ()) < bestM.distanceToSqr(from.getX(), bestM.getY(), from.getZ())) {
                best = car;
                bestM = m;
            }
        }
        if (best == null || !best.laden()) return false;
        // ils sortent du bois, à une vingtaine de pas de la route
        // ils sortent du bois, hors de vue, à vingt ou quarante pas de la route
        BlockPos from0 = null;
        for (int t = 0; t < 16 && from0 == null; t++) {
            net.minecraft.world.phys.Vec3 side = bestM.getLookAngle().multiply(1, 0, 1).normalize()
                    .yRot((float) (Math.PI / 2 + (t % 2) * Math.PI + (t / 4) * 0.4)).scale(20 + (t / 2 % 2) * 20);
            BlockPos p = Wanderers.surface(level, (int) (bestM.getX() + side.x), (int) (bestM.getZ() + side.z));
            if (Wanderers.dry(level, p) && level.isPositionEntityTicking(p) && Wanderers.unseen(level, p)) from0 = p;
        }
        if (from0 == null) return false;
        int k = 0;
        for (NpcRecord r : members(c)) {
            if (k >= 5) break;
            ColonistEntity b = Wanderers.body(level, r.id());
            if (b != null && !Wanderers.unseen(level, b)) continue; // celui-là est déjà là, sous les yeux de quelqu'un
            if (b != null) b.vanish();
            BlockPos p = Wanderers.surface(level, from0.getX() + level.random.nextInt(5) - 2, from0.getZ() + level.random.nextInt(5) - 2);
            arm(Wanderers.spawn(level, r, Wanderers.dry(level, p) && Wanderers.unseen(level, p) ? p : from0), r, level.random);
            k++;
        }
        best.ambushed = true;
        c.order = ORDER_AMBUSH;
        c.ambushMerchant = best.merchant;
        c.ambushCaravan = best.id;
        c.orderEnd = level.getGameTime() + 20 * 180;
        Wanderers.tellNear(level, bestM.blockPosition(), 96, Component.translatable("bandits.colonie.ambush", c.name,
                Caravans.describe(level, best)).withStyle(ChatFormatting.RED));
        setDirty();
        return true;
    }

    private void ambushing(ServerLevel level, Clan c, List<NpcRecord> m) {
        Caravans.Caravan car = Caravans.get(level).byId(c.ambushCaravan);
        ColonistEntity merchant = Wanderers.body(level, c.ambushMerchant);
        NpcRecord mr = c.ambushMerchant == null ? null : NpcRegistry.get(level.getServer()).find(c.ambushMerchant);
        boolean fighters = false;
        for (NpcRecord r : m) fighters |= Wanderers.body(level, r.id()) != null;
        if (car != null && (mr == null || mr.status() != NpcRecord.Status.VIVANT || (merchant != null && merchant.isDowned()))) {
            // le marchand est à terre : on vide l'âne
            int g = Caravans.rob(level, car, c.goods);
            c.loot += g;
            share(c, g);
            c.robberies++;
            Wanderers.news(level, c.camp, Component.translatable("bandits.colonie.robbed", Caravans.describe(level, car), c.name,
                    placeOf(level, c)).withStyle(ChatFormatting.RED));
            c.order = ORDER_NONE;
        } else if (!fighters) {
            if (car != null && merchant != null) {
                Wanderers.tellNear(level, merchant.blockPosition(), 96, Component.translatable("bandits.colonie.repelled_caravan",
                        Caravans.describe(level, car), c.name, placeOf(level, c)).withStyle(ChatFormatting.GREEN));
            }
            c.order = ORDER_NONE;
        } else if (car == null || merchant == null || level.getGameTime() > c.orderEnd) {
            c.order = ORDER_NONE;
        }
        setDirty();
    }

    // ================================================================ attaques de villes

    /** La ville la plus proche du camp (à moins de 700 blocs) ; de préférence une ville où un joueur assistera à l'attaque. */
    @Nullable
    private BlockPos target(ServerLevel level, Clan c) {
        ColonyData data = ColonyData.get(level);
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos hall : data.townHalls()) {
            double d = hall.distSqr(new BlockPos(c.camp.getX(), hall.getY(), c.camp.getZ()));
            if (d > 700 * 700) continue;
            if (!Wanderers.playerNear(level, hall, ColonyData.radius(hall) + 40)) d += 700 * 700;
            if (d < bestD) {
                bestD = d;
                best = hall;
            }
        }
        return best;
    }

    public void startRaid(ServerLevel level, Clan c, BlockPos hall, long day) {
        c.order = ORDER_RAID;
        c.raidHall = hall;
        c.raidSpot = null;
        c.raidLive = false;
        c.orderEnd = level.getGameTime() + 20 * 240;
        c.lastRaidDay = day;
        c.raids++;
        setDirty();
    }

    private void raiding(ServerLevel level, WorldPlan plan, Clan c, List<NpcRecord> m) {
        ColonyData.Colony town = ColonyData.get(level).colony(c.raidHall);
        if (town == null) {
            c.order = ORDER_NONE;
            return;
        }
        boolean watched = level.isLoaded(town.hall) && Wanderers.playerNear(level, town.hall, Math.max(160, town.radius + 80));
        if (!c.raidLive) {
            if (!watched) {
                virtualRaid(level, c, town, m);
                c.order = ORDER_NONE;
                return;
            }
            BlockPos spot = raidSpot(level, c, town);
            if (spot == null) {
                // pas d'endroit hors de vue pour sortir du bois : ils attendent un peu, puis l'attaque se règle sur le papier
                if (level.getGameTime() < c.orderEnd - 20 * 150) return;
                virtualRaid(level, c, town, m);
                c.order = ORDER_NONE;
                return;
            }
            c.raidSpot = spot;
            c.raidLive = true;
            for (NpcRecord r : m) {
                ColonistEntity b = Wanderers.body(level, r.id());
                if (b != null && b.distanceToSqr(spot.getX(), spot.getY(), spot.getZ()) > 120 * 120 && Wanderers.unseen(level, b)) {
                    b.vanish();
                    b = null;
                }
                if (b == null) {
                    BlockPos p = Wanderers.surface(level, spot.getX() - 3 + level.random.nextInt(7), spot.getZ() - 3 + level.random.nextInt(7));
                    arm(Wanderers.spawn(level, r, Wanderers.dry(level, p) && Wanderers.unseen(level, p) ? p : spot), r, level.random);
                }
            }
            Wanderers.news(level, town.hall, Component.translatable("bandits.colonie.raid", c.name, town.name, m.size()).withStyle(ChatFormatting.DARK_RED));
            ColonieMod.LOGGER.info("Bandits : « {} » attaque {} ({} brigands)", c.name, town.name, m.size());
            return;
        }
        // l'attaque se joue pour de vrai
        int fighting = 0;
        for (NpcRecord r : m) {
            ColonistEntity b = Wanderers.body(level, r.id());
            if (b != null && !b.isDowned()) fighting++;
        }
        if (fighting == 0 && !watched) {
            // le joueur est parti : la fin se règle sur le papier
            virtualRaid(level, c, town, m);
            c.order = ORDER_NONE;
        } else if (fighting == 0) {
            Wanderers.news(level, town.hall, Component.translatable("bandits.colonie.raid_lost", town.name, c.name).withStyle(ChatFormatting.GREEN));
            c.order = ORDER_NONE;
        } else if (level.getGameTime() > c.orderEnd) {
            long stolen = steal(level, town, 0.1);
            c.loot += stolen / 10;
            share(c, stolen / 10);
            Wanderers.news(level, town.hall, Component.translatable("bandits.colonie.raid_won", c.name, town.name, stolen).withStyle(ChatFormatting.RED));
            for (NpcRecord r : m) {
                ColonistEntity b = Wanderers.body(level, r.id());
                Wanderers.fade(level, b); // ils s'enfuient avec le butin (et disparaissent hors de vue)
            }
            c.order = ORDER_NONE;
        }
        setDirty();
    }

    /** Où les brigands sortent du bois : hors des murs, du côté de leur camp. */
    @Nullable
    private static BlockPos raidSpot(ServerLevel level, Clan c, ColonyData.Colony town) {
        c.raidGate = null;
        // de préférence devant une porte (celle qui regarde vers le camp)
        if (town.garrison != null && !town.garrison.posts.isEmpty()) {
            fr.colonie.colony.Garrison.Post gate = town.garrison.posts.stream()
                    .min(Comparator.comparingDouble(p -> p.pos().distSqr(new BlockPos(c.camp.getX(), p.pos().getY(), c.camp.getZ()))))
                    .orElse(null);
            if (gate != null) {
                net.minecraft.core.Direction out = net.minecraft.core.Direction.fromYRot(gate.yaw());
                for (int d = 40; d >= 12; d -= 4) {
                    BlockPos p = gate.pos().relative(out, d);
                    if (!level.isPositionEntityTicking(p)) continue;
                    BlockPos s = Wanderers.surface(level, p.getX(), p.getZ());
                    if (Wanderers.dry(level, s) && Wanderers.unseen(level, s)) {
                        c.raidGate = gate.pos();
                        return s;
                    }
                }
            }
        }
        double ang = Math.atan2(c.camp.getZ() - town.hall.getZ(), c.camp.getX() - town.hall.getX());
        int dist = town.radius + 14;
        for (int k = 0; k < 12; k++) {
            double a = ang + (k % 2 == 0 ? 1 : -1) * (k / 2) * 0.35;
            int x = town.hall.getX() + (int) Math.round(Math.cos(a) * dist), z = town.hall.getZ() + (int) Math.round(Math.sin(a) * dist);
            BlockPos p = new BlockPos(x, town.hall.getY(), z);
            if (!level.isPositionEntityTicking(p)) continue;
            BlockPos s = Wanderers.surface(level, x, z);
            if (Wanderers.dry(level, s) && Wanderers.unseen(level, s)) return s;
        }
        return null;
    }

    private void virtualRaid(ServerLevel level, Clan c, ColonyData.Colony town, List<NpcRecord> m) {
        ColonieMod.LOGGER.info("Bandits : {} attaquent {} (loin des joueurs, réglé sur le papier)", c.name, town.name);
        RandomSource rnd = level.random;
        double attack = 0, defense = 6;
        for (NpcRecord r : m) attack += Ranks.level(r) + 2;
        List<NpcRecord> guards = new ArrayList<>();
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (r.status() == NpcRecord.Status.VIVANT && r.job() == JobType.GUARD && town.hall.equals(r.hall())) {
                guards.add(r);
                defense += r.training() > 0 ? 3 : Ranks.level(r) + 4;
            }
        }
        if (rnd.nextDouble() < attack / (attack + defense)) {
            long stolen = steal(level, town, 0.1 + rnd.nextDouble() * 0.1);
            c.loot += stolen / 10;
            share(c, stolen / 10);
            if (rnd.nextBoolean()) {
                NpcRecord dead = weakest(m);
                if (dead != null) kill(level, dead);
            }
            for (NpcRecord g : guards) Ranks.fight(g, 30);
            for (NpcRecord r : m) Ranks.fight(r, 50);
            Wanderers.news(level, town.hall, Component.translatable("bandits.colonie.raid_won", c.name, town.name, stolen).withStyle(ChatFormatting.RED));
            ColonieMod.LOGGER.info("Bandits : victoire, {} pièces volées", stolen);
        } else {
            ColonieMod.LOGGER.info("Bandits : repoussés");
            int losses = 1 + rnd.nextInt(3);
            for (int i = 0; i < losses; i++) {
                NpcRecord dead = weakest(m);
                if (dead == null) break;
                kill(level, dead);
                m.remove(dead);
            }
            for (int i = 0; i < Math.min(8, guards.size()); i++) Ranks.fight(guards.get(i), 60);
            Wanderers.news(level, town.hall, Component.translatable("bandits.colonie.raid_lost", town.name, c.name).withStyle(ChatFormatting.GREEN));
        }
        setDirty();
    }

    /** Pièces prises au trésor : un compte rond d'émeraudes (10 pièces l'une), rien ne se perd à l'arrondi. */
    private static long steal(ServerLevel level, ColonyData.Colony town, double share) {
        long s = (long) (town.treasury * share) / 10 * 10;
        town.treasury -= s;
        ColonyData.get(level).markDirty();
        return s;
    }

    // ================================================================ outils

    @Nullable
    private static NpcRecord weakest(List<NpcRecord> list) {
        NpcRecord w = null;
        for (NpcRecord r : list) {
            if (r.status() != NpcRecord.Status.VIVANT) continue;
            if (w == null || (w.role() == NpcRole.BANDIT_CHIEF && r.role() != NpcRole.BANDIT_CHIEF)
                    || (r.role() == w.role() && Ranks.level(r) < Ranks.level(w))) w = r;
        }
        return w;
    }

    /** Mort « sur le papier » (loin des joueurs). */
    private static void kill(ServerLevel level, NpcRecord r) {
        ColonistEntity b = Wanderers.body(level, r.id());
        if (b != null) {
            b.dieOf("death.colonie.killed");
            return;
        }
        PopulationService.onDeath(level, r, "death.colonie.killed");
    }

    /**
     * Un brigand mort sans famille : sa bourse (en pièces) et ses affaires reviennent au clan. Retourne false si le
     * clan n'existe plus.
     */
    public static boolean inherit(ServerLevel level, int clanId, long coins, List<ItemStack> items) {
        Bandits data = get(level);
        Clan c = data.byId(clanId);
        if (c == null || !c.alive) return false;
        long em = coins / 10;
        c.loot += em;
        if (coins - em * 10 > 0) c.goods.add(new ItemStack(Items.GOLD_NUGGET, (int) (coins - em * 10))); // la monnaie
        c.goods.addAll(items);
        data.setDirty();
        return true;
    }

    private static String placeOf(ServerLevel level, Clan c) {
        Site s = nearestSite(WorldPlan.get(level), c.camp);
        return s == null ? "?" : s.name;
    }

    // ================================================================ sauvegarde

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag l = new ListTag();
        for (Clan c : clans) l.add(c.save(registries));
        tag.put("clans", l);
        tag.putInt("next", nextId);
        tag.putLong("day", lastDay);
        return tag;
    }

    public static Bandits load(CompoundTag tag, HolderLookup.Provider registries) {
        Bandits b = new Bandits();
        for (Tag raw : tag.getList("clans", Tag.TAG_COMPOUND)) b.clans.add(Clan.load((CompoundTag) raw, registries));
        b.nextId = Math.max(1, tag.getInt("next"));
        b.lastDay = tag.contains("day") ? tag.getLong("day") : -1;
        return b;
    }
}
