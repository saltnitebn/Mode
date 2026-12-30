package fr.colonie.world;

import fr.colonie.ColonieMod;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.JobType;
import fr.colonie.colony.Economy;
import fr.colonie.colony.Funds;
import fr.colonie.colony.Ranks;
import fr.colonie.colony.block.TownHallBlockEntity;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import fr.colonie.skills.Skill;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.horse.AbstractChestedHorse;
import fr.colonie.transport.CartEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Les caravanes : un marchand, son âne bâté et son escorte font l'aller-retour entre deux villes reliées par une
 * route. Loin des joueurs, elles avancent sur le papier ; près d'eux, elles marchent pour de vrai.
 * <p>
 * Rien n'y est créé de rien :
 * <ul>
 *   <li>le marchand est un habitant sans travail de sa ville, que la ville finance (le trésor lui avance sa
 *       bourse) ; il achète ses marchandises au départ et les revend à l'arrivée ;</li>
 *   <li>la <b>caravane royale</b> part de la ville du roi, avec l'argent du roi et deux de ses gardes ;</li>
 *   <li>un marchand <b>renommé</b> (riche) engage sa propre garde parmi les gens de sa ville ;</li>
 *   <li>les autres affichent un <b>contrat d'escorte</b> à la guilde des aventuriers de la ville où ils sont :
 *       un joueur peut le prendre ; sinon, au bout d'un moment, un habitant l'accepte ; sinon le marchand part
 *       seul, à ses risques ;</li>
 *   <li>l'escorte engagée est payée à l'arrivée et rentre chez elle.</li>
 * </ul>
 * Les marchandises sont de vrais objets : le marchand les achète au grenier de l'hôtel de ville de départ (ce
 * que la ville a en trop), les paie au trésor, les porte dans le coffre de son âne et les revend au grenier de la
 * ville d'arrivée. Ce que l'on prend dans le coffre de l'âne manque à la cargaison ; si l'âne meurt, son coffre
 * tombe sur la route ; si le marchand meurt, sa cargaison reste là où il est tombé.
 * Personne n'apparaît ni ne disparaît sous les yeux d'un joueur (voir {@link Wanderers#unseen}).
 */
public class Caravans extends SavedData {
    private static final String NAME = "colonie_caravans";
    /** Vitesse sur le papier, en blocs par seconde (à peu près le pas d'un marcheur). */
    public static final double SPEED = 2.2;
    /** Un joueur à moins de cette distance : la caravane apparaît. */
    private static final double SHOW = 96, HIDE = 150;
    /** Repos au marché, et attente d'une escorte (en ticks). */
    private static final long REST = 6000, CONTRACT_WAIT = 6000;
    /** Une bourse de cette taille (en pièces) fait un marchand renommé, qui a sa propre garde. */
    public static final long RENOWN = 400;
    /** Places dans le coffre de l'âne bâté (la charrette en ajoute {@link CartEntity#CHEST_SLOTS}). */
    public static final int SLOTS = 15;
    /** Le marchand garde toujours de quoi payer une escorte (en pièces). */
    private static final long RESERVE = 40;
    /** La prime de route d'une ville ne dépasse jamais cette somme (en émeraudes). */
    private static final int PRIME_MAX = 30;
    /** À l'arrivée, il vend au grenier de la ville un peu plus cher qu'il n'a acheté : c'est son gagne-pain. */
    private static final double MARGIN = 1.3;
    /** Code de « caravane » d'un habitant qui rentre chez lui (son corps n'est pas sauvegardé en route). */
    public static final int HOMEWARD = -1;

    public static final int MERCHANT = 0, ROYAL = 1;
    public static final int CONTRACT_NONE = 0, CONTRACT_POSTED = 1, CONTRACT_PLAYER = 2, CONTRACT_NPC = 3;

    /** Ânes des caravanes actuellement dans le monde (les autres, revenus d'une vieille sauvegarde, sont refusés). */
    static final Set<UUID> LIVE_DONKEYS = new HashSet<>();

    public static boolean isLiveDonkey(UUID id) {
        return LIVE_DONKEYS.contains(id);
    }

    public static final class Caravan {
        public int id;
        public int kind;
        /** Lieux de départ et d'arrivée de la route (dans le sens « aller ») ; {@code from} est chez le marchand. */
        public int from, to;
        /** Au retour : de {@code to} vers {@code from}. */
        public boolean back;
        /** Blocs parcourus sur le trajet en cours. */
        public double progress;
        public UUID merchant;
        /** Toute l'escorte (gardes à demeure et gens engagés pour ce trajet). */
        public final List<UUID> escorts = new ArrayList<>();
        /** Les gardes à demeure : gardes du roi, ou garde d'un marchand renommé. */
        public final Set<UUID> sworn = new HashSet<>();
        /**
         * Les marchandises, de vrais objets, place par place : les {@link #SLOTS} premières sont le coffre de l'âne,
         * les suivantes celui de la charrette (places vides : {@link ItemStack#EMPTY}).
         */
        public final List<ItemStack> cargo = new ArrayList<>();
        /** Marchand riche : sa charrette (l'objet, acheté à l'artisan), attelée à l'âne, avec un coffre de plus. */
        public ItemStack cartItem = ItemStack.EMPTY;
        /**
         * L'âne de bât du marchand, acheté à un éleveur, sauvegardé tel quel quand la caravane voyage sur le papier.
         * Sans âne à lui (pas d'éleveur sur sa route), il en loue un, comme avant.
         */
        @Nullable
        public CompoundTag beast;

        public boolean cart() {
            return !cartItem.isEmpty();
        }
        /** La bourse du marchand (en pièces). */
        public long purse;
        /** Repos au marché, jusqu'à ce moment (temps de jeu), ou 0 en route. */
        public long restUntil;
        /** Déjà attaquée sur ce trajet (les bandits ne frappent qu'une fois par voyage). */
        public boolean ambushed;
        /** Le contrat d'escorte de ce trajet. */
        public int contract;
        @Nullable
        public UUID contractor;
        public int pay;
        /** La prime de route (en émeraudes) que la ville d'arrivée ajoute si c'est un joueur qui mène la caravane à bon port. */
        public int prime;
        public long postedAt;
        int away;

        transient List<BlockPos> path;
        transient double[] lengths;
        @Nullable
        public transient UUID donkey;
        /** La charrette (l'entité), quand la caravane est visible. */
        @Nullable
        public transient UUID wagon;
        public transient boolean live;
        /** Déjà payé et vendu à l'arrivée (le reste attend que personne ne regarde). */
        transient boolean settled;
        /** Arrivée en vue : le marchand entre en ville avant de disparaître. */
        transient boolean entering;
        transient int enterTicks;
        /** Prochaine fois que le marchand dit quelque chose ; le feu du campement de ce soir. */
        transient long nextTalk;
        @Nullable
        public transient BlockPos fire;

        public boolean resting() {
            return restUntil > 0;
        }

        public boolean royal() {
            return kind == ROYAL;
        }

        /** Places de la caravane : un coffre, deux avec la charrette. */
        public int capacity() {
            return cart() ? SLOTS + CartEntity.CHEST_SLOTS : SLOTS;
        }

        /** Une place par case de coffre (les vides sont {@link ItemStack#EMPTY}). */
        void fit() {
            for (int i = 0; i < cargo.size(); i++) if (cargo.get(i).isEmpty()) cargo.set(i, ItemStack.EMPTY);
            while (cargo.size() < capacity()) cargo.add(ItemStack.EMPTY);
            while (cargo.size() > capacity() && cargo.get(cargo.size() - 1).isEmpty()) cargo.remove(cargo.size() - 1);
        }

        /** Porte-t-elle quelque chose (ce que les bandits viennent chercher) ? */
        public boolean laden() {
            for (ItemStack s : cargo) if (!s.isEmpty()) return true;
            return false;
        }

        /** Nombre de piles portées. */
        public int stacks() {
            int n = 0;
            for (ItemStack s : cargo) if (!s.isEmpty()) n++;
            return n;
        }

        /** Places libres. */
        int free() {
            fit();
            return capacity() - stacks();
        }

        /** Valeur des marchandises en émeraudes (au prix courant entre colons), au moins 1 si elle est chargée. */
        public int goods() {
            long coins = 0;
            for (ItemStack s : cargo) if (!s.isEmpty()) coins += (long) Economy.price(s) * s.getCount();
            return laden() ? (int) Math.max(1, coins / 10) : 0;
        }

        /** Range une pile dans la cargaison (avec les piles semblables, puis dans une place libre) ; retourne le reste. */
        ItemStack stow(ItemStack stack) {
            fit();
            ItemStack rest = stack.copy();
            for (ItemStack s : cargo) {
                if (rest.isEmpty()) break;
                if (s.isEmpty() || !ItemStack.isSameItemSameComponents(s, rest)) continue;
                int moved = Math.min(s.getMaxStackSize() - s.getCount(), rest.getCount());
                if (moved > 0) {
                    s.grow(moved);
                    rest.shrink(moved);
                }
            }
            for (int i = 0; i < cargo.size() && !rest.isEmpty(); i++) {
                if (!cargo.get(i).isEmpty()) continue;
                int moved = Math.min(rest.getMaxStackSize(), rest.getCount());
                cargo.set(i, rest.copyWithCount(moved));
                rest.shrink(moved);
            }
            return rest;
        }

        /** Combien d'objets de cette sorte tiennent encore. */
        int room(ItemStack sample) {
            int n = free() * sample.getMaxStackSize();
            for (ItemStack s : cargo) if (!s.isEmpty() && ItemStack.isSameItemSameComponents(s, sample)) n += s.getMaxStackSize() - s.getCount();
            return n;
        }

        /** Vide la cargaison et la retourne (sans les places vides). */
        List<ItemStack> takeAll() {
            List<ItemStack> out = new ArrayList<>();
            for (int i = 0; i < cargo.size(); i++) {
                if (!cargo.get(i).isEmpty()) out.add(cargo.get(i));
                cargo.set(i, ItemStack.EMPTY);
            }
            return out;
        }

        /** Ce que le contrat promet à un joueur : la paie du marchand et la prime de la ville d'arrivée. */
        public int reward() {
            return pay + prime;
        }

        /** Le lieu d'où part le trajet en cours (ou celui qui se prépare). */
        public int origin() {
            return back ? to : from;
        }

        /** Le lieu vers lequel elle marche. */
        public int dest() {
            return back ? from : to;
        }

        public double total() {
            return lengths == null || lengths.length == 0 ? 0 : lengths[lengths.length - 1];
        }

        /** Point du trajet (sens du voyage) à {@code d} blocs du départ. */
        public BlockPos at(double d) {
            if (path == null || path.isEmpty()) return BlockPos.ZERO;
            double t = Math.max(0, Math.min(total(), back ? total() - d : d));
            int i = 0;
            while (i + 1 < lengths.length && lengths[i + 1] < t) i++;
            if (i + 1 >= path.size()) return path.get(path.size() - 1);
            BlockPos a = path.get(i), b = path.get(i + 1);
            double seg = lengths[i + 1] - lengths[i], f = seg <= 0 ? 0 : (t - lengths[i]) / seg;
            return new BlockPos((int) Math.round(a.getX() + (b.getX() - a.getX()) * f), 0,
                    (int) Math.round(a.getZ() + (b.getZ() - a.getZ()) * f));
        }

        /** Distance parcourue la plus proche de cette position (on cherche autour de la progression actuelle). */
        double project(double x, double z) {
            double best = progress, bestD = Double.MAX_VALUE;
            for (double d = Math.max(0, progress - 30); d <= Math.min(total(), progress + 40); d += 2) {
                BlockPos p = at(d);
                double dx = p.getX() + 0.5 - x, dz = p.getZ() + 0.5 - z, dd = dx * dx + dz * dz;
                if (dd < bestD) {
                    bestD = dd;
                    best = d;
                }
            }
            return best;
        }

        CompoundTag save(HolderLookup.Provider registries) {
            CompoundTag t = new CompoundTag();
            t.putInt("id", id);
            t.putInt("kind", kind);
            t.putInt("from", from);
            t.putInt("to", to);
            t.putBoolean("back", back);
            t.putDouble("progress", progress);
            t.putUUID("merchant", merchant);
            ListTag l = new ListTag();
            for (UUID u : escorts) {
                CompoundTag e = new CompoundTag();
                e.putUUID("id", u);
                if (sworn.contains(u)) e.putBoolean("sworn", true);
                l.add(e);
            }
            t.put("escorts", l);
            ListTag wares = new ListTag();
            for (int i = 0; i < cargo.size(); i++) {
                ItemStack s = cargo.get(i);
                if (s.isEmpty()) continue;
                CompoundTag w = new CompoundTag();
                w.putByte("Slot", (byte) i);
                w.put("item", s.save(registries));
                wares.add(w);
            }
            t.put("cargo", wares);
            if (!cartItem.isEmpty()) t.put("cartItem", cartItem.save(registries));
            if (beast != null) t.put("beast", beast);
            t.putLong("purse", purse);
            t.putLong("rest", restUntil);
            t.putBoolean("ambushed", ambushed);
            t.putInt("contract", contract);
            if (contractor != null) t.putUUID("contractor", contractor);
            t.putInt("pay", pay);
            t.putInt("prime", prime);
            t.putLong("posted", postedAt);
            return t;
        }

        static Caravan load(CompoundTag t, HolderLookup.Provider registries) {
            Caravan c = new Caravan();
            c.id = t.getInt("id");
            c.kind = t.getInt("kind");
            c.from = t.getInt("from");
            c.to = t.getInt("to");
            c.back = t.getBoolean("back");
            c.progress = t.getDouble("progress");
            c.merchant = t.getUUID("merchant");
            for (Tag raw : t.getList("escorts", Tag.TAG_COMPOUND)) {
                CompoundTag e = (CompoundTag) raw;
                c.escorts.add(e.getUUID("id"));
                if (e.getBoolean("sworn")) c.sworn.add(e.getUUID("id"));
            }
            if (t.contains("cartItem")) c.cartItem = ItemStack.parse(registries, t.get("cartItem")).orElse(ItemStack.EMPTY);
            c.fit();
            for (Tag raw : t.getList("cargo", Tag.TAG_COMPOUND)) {
                CompoundTag w = (CompoundTag) raw;
                if (!w.contains("item")) {
                    ItemStack.parse(registries, w).ifPresent(c::stow); // première version : une simple liste
                    continue;
                }
                int slot = w.getByte("Slot") & 255;
                ItemStack.parse(registries, w.get("item")).ifPresent(st -> {
                    if (slot < c.cargo.size() && c.cargo.get(slot).isEmpty()) c.cargo.set(slot, st);
                    else c.stow(st);
                });
            }
            c.purse = t.getLong("purse");
            if (t.contains("beast", Tag.TAG_COMPOUND)) c.beast = t.getCompound("beast");
            // ancienne sauvegarde : des marchandises « sur le papier », sans objets ; le marchand les avait payées
            // dix pièces l'unité, il retrouve cet argent (rien ne se perd)
            if (t.contains("goods")) c.purse += t.getInt("goods") * 10L;
            c.restUntil = t.getLong("rest");
            c.ambushed = t.getBoolean("ambushed");
            c.contract = t.getInt("contract");
            if (t.hasUUID("contractor")) c.contractor = t.getUUID("contractor");
            c.pay = t.getInt("pay");
            c.prime = t.getInt("prime");
            c.postedAt = t.getLong("posted");
            return c;
        }
    }

    /** Quelqu'un qui rentre chez lui à pied (sur le papier) ; son corps réapparaît en ville, hors de vue. */
    private record Homecoming(UUID id, long readyAt) {}

    private final List<Caravan> caravans = new ArrayList<>();
    private final List<Homecoming> homecomings = new ArrayList<>();
    private transient int clock;
    private int nextId = 1;
    /** Route (« a-b ») → jour avant lequel on ne remplace pas une caravane perdue. */
    private final Map<String, Long> lostUntil = new HashMap<>();
    /** Les marchés : pour chaque lieu, l'écart des prix (+ : rareté, − : abondance) et sa cause, jour de la dernière baisse. */
    private final Map<Integer, Double> pressure = new HashMap<>();
    private final Map<Integer, Integer> pressureCause = new HashMap<>();
    private long marketDay = -1;
    public static final int CAUSE_ARRIVAL = 1, CAUSE_ROBBED = 2;

    public static Caravans get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(Caravans::new, Caravans::load, null), NAME);
    }

    public List<Caravan> all() {
        return caravans;
    }

    @Nullable
    public Caravan byId(int id) {
        for (Caravan c : caravans) if (c.id == id) return c;
        return null;
    }

    // ================================================================ vie des caravanes

    /** Une fois par seconde. */
    public static void tick(ServerLevel level) {
        Wanderers.tickFading(level);
        WorldPlan plan = WorldPlan.get(level);
        if (!plan.planned()) return;
        Caravans data = get(level);
        if (++data.clock % 30 == 1) data.ensure(level, plan); // toutes les 30 secondes
        data.marketDecay(level.getDayTime() / 24000L);
        for (Caravan c : new ArrayList<>(data.caravans)) data.step(level, plan, c);
        data.homecomings(level);
    }

    private static String routeKey(int kind, int a, int b) {
        return (kind == ROYAL ? "r" : "") + Math.min(a, b) + "-" + Math.max(a, b);
    }

    /** Une caravane de marchand sur chaque route entre deux villes construites, et une caravane royale sur celles du roi. */
    private void ensure(ServerLevel level, WorldPlan plan) {
        long day = level.getDayTime() / 24000L;
        java.util.Set<Site> kings = kings(level, plan);
        List<Site[]> roads = ColonieWorld.roadLinks(plan);
        List<Site[]> links = new ArrayList<>(roads);
        links.addAll(tracks(plan));
        links.addAll(seaLanes(plan));
        for (Site[] link : links) {
            Site a = link[0], b = link[1];
            if (!a.built || !b.built || a.hall == null || b.hall == null) continue;
            for (int kind : new int[]{MERCHANT, ROYAL}) {
                if (kind == ROYAL && ((!kings.contains(a) && !kings.contains(b)) || !roads.contains(link))) continue;
                String key = routeKey(kind, a.id, b.id);
                boolean exists = false;
                for (Caravan c : caravans) exists |= c.kind == kind && routeKey(kind, c.from, c.to).equals(key);
                if (exists || lostUntil.getOrDefault(key, -1L) > day) continue;
                // la caravane royale part de chez le roi ; un marchand, de la première des deux villes qui veut bien
                Site home = kind == ROYAL && !kings.contains(a) ? b : a, other = home == a ? b : a;
                Caravan c = create(level, plan, home, other, kind);
                if (c == null && kind == MERCHANT) c = create(level, plan, b, a, kind);
                if (c != null) {
                    ColonieMod.LOGGER.info("Caravane {}{} : {} ↔ {} ({} blocs), bourse {}", c.id, kind == ROYAL ? " (royale)" : "",
                            plan.byId(c.from).name, plan.byId(c.to).name, (int) c.total(), c.purse);
                }
            }
        }
    }

    /**
     * Les chemins muletiers : chaque château, mine et port commerce avec la ville la plus proche (à moins de mille
     * blocs). Il n'y a pas de route pavée : la caravane va au plus court, à travers champs.
     */
    static List<Site[]> tracks(WorldPlan plan) {
        List<Site[]> out = new ArrayList<>();
        for (Site s : plan.sites()) {
            if (s.kind != SiteKind.CHATEAU && s.kind != SiteKind.MINE && s.kind != SiteKind.PORT) continue;
            Site best = null;
            double bd = 1000.0 * 1000.0;
            for (Site t : plan.sites()) {
                if (t.kind != SiteKind.VILLE && t.kind != SiteKind.BOURG || !ColonieWorld.sameLand(s, t)) continue;
                double d = t.center.distSqr(s.center);
                if (d < bd) {
                    bd = d;
                    best = t;
                }
            }
            if (best != null) out.add(new Site[]{best, s});
        }
        return out;
    }

    /** Les villes où vit un roi (une par royaume dans « La Terre »). */
    static java.util.Set<Site> kings(ServerLevel level, WorldPlan plan) {
        java.util.Set<Site> out = new java.util.HashSet<>();
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (r.role() != NpcRole.KING || r.status() != NpcRecord.Status.VIVANT || r.hall() == null) continue;
            Site s = plan.byHall(r.hall());
            if (s != null) out.add(s);
        }
        return out;
    }

    /**
     * Les traversées de « La Terre » : le port de chaque pays commerce avec le plus proche port d'une autre terre.
     * Le marchand s'embarque avec sa cargaison : en mer, personne ne le voit ni ne l'attaque.
     */
    static List<Site[]> seaLanes(WorldPlan plan) {
        List<Site[]> out = new ArrayList<>();
        for (Site s : plan.sites()) {
            if (s.kind != SiteKind.PORT || s.country == null) continue;
            Site best = null;
            for (Site t : plan.sites()) {
                if (t.kind != SiteKind.PORT || t.country == null || ColonieWorld.sameLand(s, t)) continue;
                if (best == null || t.center.distSqr(s.center) < best.center.distSqr(s.center)) best = t;
            }
            if (best == null) continue;
            Site a = s.id < best.id ? s : best, b = a == s ? best : s;
            if (out.stream().noneMatch(l -> l[0] == a && l[1] == b)) out.add(new Site[]{a, b});
        }
        return out;
    }

    @Nullable
    private Caravan create(ServerLevel level, WorldPlan plan, Site home, Site other, int kind) {
        ColonyData data = ColonyData.get(level);
        ColonyData.Colony town = data.colony(home.hall);
        if (town == null || !town.npcOwned) return null;
        // pas de commerce avec l'ennemi, ni vers ou depuis une ville assiégée
        if (fr.colonie.politics.Politics.blocksTrade(level, home.hall, other.hall)) return null;
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        // la caravane royale : deux des meilleurs gardes du roi (s'il en reste assez pour tenir la ville)
        List<NpcRecord> guards = new ArrayList<>();
        if (kind == ROYAL) {
            List<NpcRecord> roll = new ArrayList<>();
            for (NpcRecord r : reg.all()) {
                if (r.status() == NpcRecord.Status.VIVANT && r.job() == JobType.GUARD && home.hall.equals(r.hall())
                        && r.caravan() == 0 && r.training() <= 0) {
                    Entity e = level.getEntity(r.id());
                    if (e == null || Wanderers.unseen(level, e.blockPosition())) roll.add(r);
                }
            }
            if (roll.size() < 5) return null;
            roll.sort(Comparator.comparingInt(Ranks::level).reversed());
            guards.addAll(roll.subList(0, 2));
        }
        // la ville avance la bourse : le marchand achètera de quoi vendre
        long purse = Math.min(kind == ROYAL ? 300 : 80, town.treasury / 3);
        if (purse < 20) return null;
        NpcRecord m = Wanderers.takeFromTown(level, home.hall, home.center, 0, null);
        if (m == null) return null;
        town.treasury -= purse;
        data.markDirty();
        Caravan c = new Caravan();
        c.id = nextId++;
        c.kind = kind;
        c.from = home.id;
        c.to = other.id;
        c.purse = purse;
        m.setRole(NpcRole.TRADER);
        m.setJob(null); // il laisse son ancien métier pour le commerce
        m.setCaravan(c.id);
        c.merchant = m.id();
        for (NpcRecord g : guards) {
            if (level.getEntity(g.id()) instanceof ColonistEntity body) body.vanish();
            g.setCaravan(c.id);
            c.escorts.add(g.id());
            c.sworn.add(g.id());
        }
        path(level, plan, c);
        // il est au marché de sa ville, prêt à partir
        c.back = true;
        c.progress = c.total();
        c.restUntil = level.getGameTime() + 200;
        caravans.add(c);
        setDirty();
        return c;
    }

    /** Le trajet : la route tracée si elle existe, sinon la ligne droite d'un lieu à l'autre. */
    private static void path(ServerLevel level, WorldPlan plan, Caravan c) {
        if (c.path != null) return;
        Site a = plan.byId(c.from), b = plan.byId(c.to);
        List<BlockPos> pts = plan.roadPath(c.from + "-" + c.to);
        if (pts == null) {
            List<BlockPos> rev = plan.roadPath(c.to + "-" + c.from);
            if (rev != null) {
                pts = new ArrayList<>(rev);
                java.util.Collections.reverse(pts);
            }
        }
        if (pts == null || pts.size() < 2) {
            pts = new ArrayList<>();
            if (a != null && b != null) {
                double dx = b.center.getX() - a.center.getX(), dz = b.center.getZ() - a.center.getZ();
                double len = Math.max(1, Math.hypot(dx, dz));
                double s0 = a.radius() + 10, s1 = len - b.radius() - 10;
                for (double s = s0; s <= s1; s += 12) {
                    pts.add(new BlockPos((int) (a.center.getX() + dx * s / len), 0, (int) (a.center.getZ() + dz * s / len)));
                }
            }
            if (pts.size() < 2) pts = List.of(a == null ? BlockPos.ZERO : a.center, b == null ? BlockPos.ZERO : b.center);
        }
        c.path = pts;
        c.lengths = new double[pts.size()];
        for (int i = 1; i < pts.size(); i++) {
            BlockPos p = pts.get(i - 1), q = pts.get(i);
            c.lengths[i] = c.lengths[i - 1] + Math.hypot(q.getX() - p.getX(), q.getZ() - p.getZ());
        }
    }

    private void step(ServerLevel level, WorldPlan plan, Caravan c) {
        path(level, plan, c);
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        NpcRecord mr = reg.find(c.merchant);
        if (mr == null || mr.status() != NpcRecord.Status.VIVANT) {
            lose(level, plan, c);
            return;
        }
        c.escorts.removeIf(u -> {
            NpcRecord r = reg.find(u);
            boolean gone = r == null || r.status() != NpcRecord.Status.VIVANT;
            if (gone) c.sworn.remove(u);
            return gone;
        });
        if (c.resting()) {
            market(level, plan, c);
            return;
        }
        if (c.contract == CONTRACT_PLAYER) watchContractor(level, c);
        if (c.fire != null && !camping(level, c)) breakCamp(level, c); // au matin, on éteint le feu et on repart
        ColonistEntity m = Wanderers.body(level, c.merchant);
        if (m != null) {
            c.live = true;
            if (!c.entering) c.progress = c.project(m.getX(), m.getZ());
            followDonkey(level, c, m);
            pull(level, c); // ce qu'un joueur a pris (ou mis) dans le coffre de l'âne
            talk(level, c, m);
            if (!Wanderers.playerNear(level, m.getX(), m.getZ(), HIDE)) hide(level, c);
        } else {
            if (c.live) hide(level, c); // le marchand a disparu (chunk déchargé) : le reste de la caravane aussi
            if (!c.entering && c.contract == CONTRACT_PLAYER) {
                // il ne part pas sans son escorte : il attend sur la route, et se montre quand elle arrive
                BlockPos p = c.at(c.progress);
                if (level.isPositionEntityTicking(p) && Wanderers.playerNear(level, p, SHOW)) {
                    for (int k = 0; k < 9 && !c.live; k++) {
                        BlockPos q = c.at(c.progress + (k % 2 == 0 ? 1 : -1) * (k + 1) / 2 * 8.0);
                        if (level.isPositionEntityTicking(q)) show(level, c, q);
                    }
                }
            } else if (!c.entering) {
                // la nuit, on campe au bord de la route ; sous la pluie, on avance moins vite
                // sous la pluie, on avance moins vite ; une charrette aussi
                if (!camping(level, c)) c.progress += (level.isRaining() ? SPEED * 0.6 : SPEED) * (c.cart() ? 0.85 : 1.0);
                BlockPos p = c.at(c.progress);
                if (!atSea(plan, c)) Bandits.onCaravanPassing(level, c, p);
                if (c.progress < c.total() - 4 && level.isPositionEntityTicking(p) && Wanderers.playerNear(level, p, SHOW)) {
                    show(level, c, p);
                }
            }
        }
        if (c.progress >= c.total() - 4) {
            if (c.live) {
                // il entre en ville, et ne disparaît que hors de vue (ou au bout de trois minutes)
                c.entering = true;
                c.enterTicks += 20;
                // arrivé au marché : il vend, paie son escorte, puis rentre se reposer hors de vue
                Site s = plan.byId(c.dest());
                if (!c.settled && m != null && s != null && s.hall != null && m.distanceToSqr(s.hall.getX() + 0.5, m.getY(), s.hall.getZ() + 0.5) < 20 * 20) settle(level, plan, c);
                if (allUnseen(level, c) || c.enterTicks > 3600) {
                    hide(level, c);
                    arrive(level, plan, c);
                }
            } else {
                arrive(level, plan, c);
            }
        }
        setDirty();
    }

    private static boolean allUnseen(ServerLevel level, Caravan c) {
        ColonistEntity m = Wanderers.body(level, c.merchant);
        if (m != null && !Wanderers.unseen(level, m)) return false;
        for (UUID u : c.escorts) {
            ColonistEntity e = Wanderers.body(level, u);
            if (e != null && !Wanderers.unseen(level, e)) return false;
        }
        for (UUID a : new UUID[]{c.donkey, c.wagon}) {
            Entity d = a == null ? null : level.getEntity(a);
            if (d != null && !Wanderers.unseen(level, d.blockPosition())) return false;
        }
        return true;
    }

    // ---------------------------------------------------------------- au marché

    /** Au marché : repos, achats, recherche d'une escorte, départ. */
    private void market(ServerLevel level, WorldPlan plan, Caravan c) {
        long now = level.getGameTime();
        if (c.contract == CONTRACT_POSTED) {
            Site here = plan.byId(c.origin());
            if (now - c.postedAt < CONTRACT_WAIT) return;
            // personne parmi les joueurs : un habitant de la ville accepte (le plus habile à l'épée)
            NpcRecord h = here == null ? null : Wanderers.takeFromTown(level, here.hall, here.center, 0,
                    Comparator.comparingInt((NpcRecord r) -> r.skills().level(Skill.COMBAT)).reversed());
            if (h != null) {
                h.setJob(JobType.GUARD);
                h.setCaravan(c.id);
                c.escorts.add(h.id());
                c.contract = CONTRACT_NPC;
                tellTown(level, here, Component.translatable("caravan.colonie.contract_npc", h.fullName(), describe(level, c)));
            } else {
                c.contract = CONTRACT_NONE;
                tellTown(level, here, Component.translatable("caravan.colonie.contract_nobody", describe(level, c)));
            }
            setOff(c);
            return;
        }
        if (now < c.restUntil) return;
        // le repos est fini : on prépare le prochain voyage, depuis la ville où l'on vient d'arriver
        Site here = plan.byId(c.dest());
        // une ville en quarantaine (celle-ci ou la prochaine) : on attend au marché ; une ville malade : la caravane
        // emporte peut-être la maladie avec elle
        Site next = plan.byId(c.origin());
        if (!fr.colonie.health.Epidemics.caravanLeaves(level, c.id, here == null ? null : here.hall, next == null ? null : next.hall)) {
            tellTown(level, here, Component.translatable("caravan.colonie.quarantine", describe(level, c)));
            c.restUntil = now + 6000; // on revient voir dans cinq minutes
            setDirty();
            return;
        }
        c.back = !c.back;
        c.progress = 0; // désormais au départ du prochain voyage
        ColonyData data = ColonyData.get(level);
        ColonyData.Colony town = here == null ? null : data.colony(here.hall);
        if (c.royal() && town != null && town.npcOwned && here.id == c.from && c.purse < 150) {
            long more = Math.min(150 - c.purse, town.treasury / 4); // le trésor du roi
            town.treasury -= more;
            c.purse += more;
        }
        // devenu riche, il achète une charrette à l'artisan de sa ville (ou la lui commande)
        if (!c.cart() && here != null && here.id == c.from) buyCart(level, here, town, c);
        // sans âne à lui : il en achète un à l'éleveur de la ville où il se trouve
        if (c.beast == null && here != null) buyBeast(level, here, town, c);
        // achats : ce que la ville a en trop, de quoi remplir l'âne, en gardant de quoi payer une escorte
        buy(level, here, town, c);
        data.markDirty();
        if (!c.royal() && !c.laden() && c.purse < 10) {
            retire(level, plan, c);
            return;
        }
        // l'escorte
        if (!c.royal() && c.sworn.isEmpty() && c.purse >= RENOWN && here != null && here.id == c.from) {
            // devenu renommé, il engage sa propre garde parmi les gens de sa ville
            for (int i = 0; i < 2; i++) {
                NpcRecord g = Wanderers.takeFromTown(level, here.hall, here.center, 0,
                        Comparator.comparingInt((NpcRecord r) -> r.skills().level(Skill.COMBAT)).reversed());
                if (g == null) break;
                g.setJob(JobType.GUARD);
                g.setCaravan(c.id);
                c.escorts.add(g.id());
                c.sworn.add(g.id());
            }
            if (!c.sworn.isEmpty()) tellTown(level, here, Component.translatable("caravan.colonie.renowned", describe(level, c)));
        }
        if (c.sworn.isEmpty() && here != null && hasGuild(level, here)) {
            c.pay = (int) Math.max(1, Math.min(Math.min(12, 2 + c.total() / 120), c.purse / 10));
            c.prime = prime(next == null ? null : data.colony(next.hall), c);
            c.contract = CONTRACT_POSTED;
            c.postedAt = now;
            c.restUntil = 1; // toujours au marché, mais prêt à partir
            tellTown(level, here, Component.translatable("caravan.colonie.contract_posted", describe(level, c), c.reward()));
            setDirty();
            return;
        }
        setOff(c);
    }

    /**
     * La prime de route promise par la ville d'arrivée, qui attend ces marchandises (en émeraudes) : une par soixante
     * blocs de route, et le quart de la valeur de la cargaison. Jamais plus du tiers de son trésor.
     */
    private static int prime(@Nullable ColonyData.Colony town, Caravan c) {
        if (town == null || !town.npcOwned) return 0;
        long wanted = Math.min(PRIME_MAX, Math.round(c.total() / 60 + c.goods() / 4.0));
        return (int) Math.max(0, Math.min(wanted, town.treasury / 3 / 10));
    }

    private void setOff(Caravan c) {
        c.restUntil = 0;
        c.progress = 0;
        c.ambushed = false;
        c.entering = false;
        c.enterTicks = 0;
        c.away = 0;
        setDirty();
    }

    /** Arrivée : vente des marchandises, paie de l'escorte, contrat rempli, repos. */
    private void arrive(ServerLevel level, WorldPlan plan, Caravan c) {
        c.progress = c.total();
        c.entering = false;
        c.enterTicks = 0;
        if (!c.settled) settle(level, plan, c);
        c.settled = false;
        c.restUntil = level.getGameTime() + REST;
        setDirty();
    }

    /** Au marché de la ville d'arrivée : vente des marchandises, paie de l'escorte, contrat rempli. */
    private void settle(ServerLevel level, WorldPlan plan, Caravan c) {
        c.settled = true;
        Site dest = plan.byId(c.dest());
        ColonyData data = ColonyData.get(level);
        ColonyData.Colony town = dest == null ? null : data.colony(dest.hall);
        // le joueur sous contrat est là : la ville met sa prime de côté avant de dépenser son trésor en marchandises
        ServerPlayer p = c.contract == CONTRACT_PLAYER && c.contractor != null
                ? level.getServer().getPlayerList().getPlayer(c.contractor) : null;
        BlockPos where = dest == null ? BlockPos.ZERO : dest.center;
        boolean escorted = p != null && p.level() == level
                && p.blockPosition().distSqr(new BlockPos(where.getX(), p.getBlockY(), where.getZ())) < 140 * 140;
        long prime = 0;
        if (escorted && town != null && town.npcOwned) {
            prime = Funds.withdraw(level, town, null, Math.min(c.prime, town.treasury / 10) * 10L);
        }
        sell(level, dest, town, c);
        // le marchand apporte les nouvelles de la ville d'où il vient
        Site from = plan.byId(c.origin());
        if (from != null && dest != null) fr.colonie.social.SocialLife.carry(level, from.hall, dest.hall);
        // et parfois la maladie de la ville d'où il vient
        fr.colonie.health.Epidemics.caravanArrives(level, c.id, dest == null ? null : dest.hall);
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        // l'escorte engagée est payée et rentre chez elle ; la garde à demeure a sa solde
        for (UUID u : new ArrayList<>(c.escorts)) {
            NpcRecord r = reg.find(u);
            if (r == null) continue;
            long wage = c.sworn.contains(u) ? (c.royal() ? 0 : 4) : Math.max(1, c.pay) * 10L;
            wage = Math.min(wage, c.purse);
            c.purse -= wage;
            ColonyData.Colony theirs = data.colony(r.hall());
            if (theirs != null && theirs.npcOwned) theirs.treasury += wage;
            if (!c.sworn.contains(u)) {
                c.escorts.remove(u);
                sendHome(level, r, dest == null ? null : dest.center, false);
            }
        }
        if (p != null) {
            if (escorted) {
                long wage = Math.min(c.pay, c.purse / 10) * 10L;
                c.purse -= wage;
                int em = (int) ((wage + prime) / 10);
                Funds.giveCoins(p, wage + prime);
                p.sendSystemMessage(Component.translatable("caravan.colonie.contract_done", describe(level, c), em).withStyle(ChatFormatting.GREEN));
                fr.colonie.social.Guilds.addPoints(p, fr.colonie.social.Guilds.ADVENTURER, 3);
                fr.colonie.player.Outlaw.goodDeed(p, 15);
            } else {
                p.sendSystemMessage(Component.translatable("caravan.colonie.contract_failed", describe(level, c)).withStyle(ChatFormatting.RED));
            }
        }
        c.contract = CONTRACT_NONE;
        c.contractor = null;
        c.pay = 0;
        c.prime = 0;
        data.markDirty();
        setDirty();
    }

    // ---------------------------------------------------------------- le grenier : achats et ventes

    /**
     * Le coffre de l'hôtel de ville (le grenier) de ce lieu. S'il dort loin des joueurs, son terrain est chargé un
     * instant : cela n'arrive qu'une fois par voyage, au départ ou à l'arrivée d'une caravane.
     */
    @Nullable
    private static TownHallBlockEntity granary(ServerLevel level, @Nullable Site s) {
        if (s == null || s.hall == null) return null;
        return level.getBlockEntity(s.hall) instanceof TownHallBlockEntity be ? be : null;
    }

    /** Ce que la ville garde pour elle de chaque sorte : de quoi nourrir ses gens, et un fond de réserve. */
    private static int reserve(ItemStack s, int people) {
        return s.get(DataComponents.FOOD) != null ? Math.max(16, people * 5) : 16;
    }

    /** La réserve, selon la saison : à l'automne et l'hiver, la ville garde davantage de nourriture pour elle. */
    private static int reserve(ServerLevel level, ItemStack s, int people) {
        int base = reserve(s, people);
        return s.get(DataComponents.FOOD) != null ? (int) Math.ceil(base * fr.colonie.colony.Seasons.reserveFactor(level.getServer())) : base;
    }

    /**
     * Au départ : le marchand achète au grenier ce que la ville a en trop (la moitié du surplus de chaque sorte, les
     * plus abondantes d'abord), au cours du marché de la ville, et paie le trésor. Ni argent (émeraudes, pépites)
     * ni outils : ceux-là, la ville en a besoin.
     */
    private void buy(ServerLevel level, @Nullable Site here, @Nullable ColonyData.Colony town, Caravan c) {
        if (here == null || town == null || !town.npcOwned || c.free() == 0 || c.purse <= RESERVE) return;
        TownHallBlockEntity hall = granary(level, here);
        if (hall == null) return;
        int people = fr.colonie.ai.WorkSite.members(level, town.hall).size();
        Map<Item, Integer> stock = new HashMap<>();
        Map<Item, ItemStack> sample = new HashMap<>();
        for (int i = 0; i < hall.getContainerSize(); i++) {
            ItemStack s = hall.getItem(i);
            if (s.isEmpty() || s.is(Items.EMERALD) || s.is(Items.GOLD_NUGGET) || s.getMaxStackSize() == 1) continue;
            stock.merge(s.getItem(), s.getCount(), Integer::sum);
            sample.putIfAbsent(s.getItem(), s.copyWithCount(1));
        }
        List<Item> kinds = new ArrayList<>(stock.keySet());
        kinds.sort(Comparator.comparingInt((Item it) -> stock.get(it) - reserve(level, sample.get(it), people)).reversed());
        double factor = 1.0 + pressure.getOrDefault(here.id, 0.0);
        for (Item it : kinds) {
            ItemStack like = sample.get(it);
            int surplus = stock.get(it) - reserve(level, like, people);
            if (surplus < 2) break; // triées : les suivantes n'en ont pas plus
            long unit = Math.max(1, Math.round(Economy.price(like) * factor * fr.colonie.colony.Seasons.factor(level, town.hall, like)));
            long budget = c.purse - RESERVE;
            int want = (int) Math.min(Math.min(surplus / 2, budget / unit), c.room(like));
            if (want <= 0) continue;
            ItemStack got = Economy.take(hall, st -> st.is(it), want);
            if (got.isEmpty()) continue;
            ItemStack rest = c.stow(got);
            if (!rest.isEmpty()) hall.insert(rest); // pas la place : ça reste au grenier
            long cost = unit * (got.getCount() - rest.getCount());
            c.purse -= cost;
            town.treasury += cost;
            if (c.free() == 0 || c.purse - RESERVE < 1) break;
        }
        push(level, c);
    }

    /**
     * À l'arrivée : le marchand vend sa cargaison au grenier, au cours du marché de la ville (avec sa marge), tant que
     * le trésor peut payer et que le grenier a de la place. Ce qui ne se vend pas reste dans le coffre de l'âne.
     */
    private void sell(ServerLevel level, @Nullable Site dest, @Nullable ColonyData.Colony town, Caravan c) {
        if (dest == null || town == null || !town.npcOwned || !c.laden()) return;
        TownHallBlockEntity hall = granary(level, dest);
        if (hall == null) return;
        double factor = MARGIN * (1.0 + pressure.getOrDefault(dest.id, 0.0));
        long earned = 0;
        for (ItemStack s : c.cargo) {
            if (s.isEmpty()) continue;
            long unit = Math.max(1, Math.round(Economy.price(s) * factor * fr.colonie.colony.Seasons.factor(level, town.hall, s)));
            int afford = (int) Math.min(s.getCount(), town.treasury / unit);
            if (afford <= 0) continue;
            ItemStack rest = hall.insert(s.copyWithCount(afford));
            int sold = afford - rest.getCount();
            if (sold <= 0) continue;
            s.shrink(sold);
            town.treasury -= sold * unit;
            c.purse += sold * unit;
            earned += sold * unit;
        }
        c.fit();
        push(level, c);
        // l'abondance fait baisser les prix, d'autant plus que l'arrivage est gros
        if (earned > 0) market(level, dest, -Math.min(0.25, 0.05 + earned / 10 * 0.01), CAUSE_ARRIVAL);
    }

    /**
     * La charrette : le marchand riche l'achète, toute faite, à l'artisan de sa ville (à son étal) ou au grenier,
     * au prix de l'artisan. S'il n'y en a pas, il la commande : l'artisan la fabriquera (bois, fer, coffre, roues)
     * et elle l'attendra à son prochain passage. Pour la caravane du roi, c'est le trésor qui paie.
     */
    private void buyCart(ServerLevel level, Site here, @Nullable ColonyData.Colony town, Caravan c) {
        if (town == null || !town.npcOwned) return;
        Item cart = fr.colonie.core.Reg.CART.get();
        long price = Economy.price(new ItemStack(cart));
        if (c.royal() ? town.treasury < price : c.purse < RENOWN + price) return;
        // à l'étal d'un artisan (son coffre), sinon au grenier
        ItemStack got = ItemStack.EMPTY;
        NpcRecord seller = null;
        for (NpcRecord r : fr.colonie.ai.WorkSite.members(level, town.hall)) {
            if (r.chest() == null || r.status() != NpcRecord.Status.VIVANT) continue;
            if (!(level.getBlockEntity(r.chest()) instanceof net.minecraft.world.Container box)) continue;
            got = Economy.take(box, st -> st.is(cart), 1);
            if (!got.isEmpty()) {
                seller = r;
                break;
            }
        }
        TownHallBlockEntity hall = got.isEmpty() ? granary(level, here) : null;
        if (hall != null) got = Economy.take(hall, st -> st.is(cart), 1);
        ColonyData data = ColonyData.get(level);
        if (got.isEmpty()) {
            // rien de prêt : il passe commande, à son nom ; l'artisan s'y mettra
            data.request(town.hall, cart, c.merchant, level.getGameTime());
            return;
        }
        if (c.royal()) town.treasury -= price;
        else c.purse -= price;
        if (seller != null) seller.addCoins(price);
        else town.treasury += price;
        data.clearRequests(town.hall, c.merchant, cart);
        data.markDirty();
        c.cartItem = got;
        c.fit();
        setDirty();
        tellTown(level, here, Component.translatable("caravan.colonie.cart", describe(level, c)));
    }

    /** L'âne (ou la mule) de bât, acheté à l'éleveur de la ville ; pour la caravane du roi, le trésor paie. */
    private void buyBeast(ServerLevel level, Site here, @Nullable ColonyData.Colony town, Caravan c) {
        long budget = c.royal() ? (town == null ? 0 : town.treasury) : c.purse - 20;
        fr.colonie.social.Breeders.Offer o = fr.colonie.social.Breeders.find(level, here.hall, fr.colonie.social.Breeders.Kind::pack, budget);
        if (o == null) return;
        CompoundTag t = fr.colonie.social.Breeders.buyTag(level, o, c.merchant, price -> {
            if (c.royal()) {
                if (town == null || town.treasury < price) return false;
                town.treasury -= price;
            } else {
                if (c.purse < price) return false;
                c.purse -= price;
            }
            return true;
        });
        if (t == null) return;
        t.putBoolean("ChestedHorse", true); // bâté pour la route (le coffre de bât vient avec la bête)
        c.beast = t;
        setDirty();
    }

    /** Des marchandises qui reviennent à une ville (marchand mort en route) : au grenier, et le reste devant la porte. */
    private static void deposit(ServerLevel level, @Nullable Site s, List<ItemStack> wares) {
        TownHallBlockEntity hall = granary(level, s);
        if (hall == null || s == null) return;
        for (ItemStack w : wares) {
            if (w.isEmpty()) continue;
            ItemStack rest = hall.insert(w);
            if (!rest.isEmpty()) Block.popResource(level, s.hall.above(), rest);
        }
    }

    /** La bourse d'un marchand qui s'arrête (mort ou ruiné) revient au trésor de sa ville, qui l'avait avancée. */
    private static void refund(ServerLevel level, WorldPlan plan, Caravan c) {
        Site home = plan.byId(c.from);
        ColonyData data = ColonyData.get(level);
        ColonyData.Colony town = home == null || home.hall == null ? null : data.colony(home.hall);
        if (town != null && c.purse > 0) {
            town.treasury += c.purse;
            data.markDirty();
        }
        c.purse = 0;
    }

    /** Ruiné (plus rien à vendre ni de quoi acheter) : le marchand renonce et rentre chez lui. */
    private void retire(ServerLevel level, WorldPlan plan, Caravan c) {
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        Site here = plan.byId(c.back ? c.to : c.from); // « back » vient d'être retourné
        BlockPos at = here == null ? null : here.center;
        NpcRecord m = reg.find(c.merchant);
        if (m != null) {
            m.setRole(NpcRole.NONE);
            sendHome(level, m, at, false);
        }
        for (UUID u : c.escorts) {
            NpcRecord r = reg.find(u);
            if (r != null) sendHome(level, r, at, false);
        }
        refund(level, plan, c);
        // il revend sa charrette à la ville (elle va au grenier)
        if (c.cart()) deposit(level, here, List.of(c.cartItem));
        // son âne rentre avec lui : à l'écurie de l'éleveur de la ville (ou lâché en ville)
        if (c.beast != null) {
            hideDonkey(level, c);
            fr.colonie.social.Breeders.giveBack(level, here == null ? null : here.hall, c.beast);
            c.beast = null;
        }
        caravans.remove(c);
        fr.colonie.health.Epidemics.forgetCaravan(level, c.id);
        lostUntil.put(routeKey(c.kind, c.from, c.to), level.getDayTime() / 24000L + 1);
        setDirty();
        ColonieMod.LOGGER.info("Caravane {} : {} renonce au commerce", c.id, m == null ? "?" : m.fullName());
    }

    /** Le marchand est mort : la caravane est perdue, l'escorte rentre ; une autre partira dans deux jours. */
    private void lose(ServerLevel level, WorldPlan plan, Caravan c) {
        BlockPos at = c.at(c.progress);
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        for (UUID u : c.escorts) {
            NpcRecord r = reg.find(u);
            // les gardes du roi reprennent leur service ; les autres redeviennent de simples habitants
            if (r != null && r.status() == NpcRecord.Status.VIVANT) sendHome(level, r, at, c.royal() && c.sworn.contains(u));
        }
        if (c.contract == CONTRACT_PLAYER && c.contractor != null) {
            ServerPlayer p = level.getServer().getPlayerList().getPlayer(c.contractor);
            if (p != null) p.sendSystemMessage(Component.translatable("caravan.colonie.contract_failed", describe(level, c)).withStyle(ChatFormatting.RED));
        }
        pull(level, c);
        if (c.laden()) {
            market(level, plan.byId(c.dest()), 0.1, CAUSE_ROBBED);
            if (c.donkey != null && level.getEntity(c.donkey) instanceof AbstractChestedHorse d && d.isAlive()) {
                // sous les yeux de quelqu'un : le chargement de l'âne tombe sur la route, à qui le ramassera
                for (ItemStack s : c.takeAll()) d.spawnAtLocation(s);
            } else {
                // sur le papier : ses biens reviennent à la ville la plus proche sur la route
                deposit(level, plan.byId(c.progress < c.total() / 2 ? c.origin() : c.dest()), c.takeAll());
            }
        }
        // la charrette abandonnée est ramenée à la ville la plus proche
        if (c.cart()) deposit(level, plan.byId(c.progress < c.total() / 2 ? c.origin() : c.dest()), List.of(c.cartItem));
        refund(level, plan, c);
        hideDonkey(level, c);
        // son âne, s'il vit encore, est ramené à la ville la plus proche
        if (c.beast != null) {
            Site near = plan.byId(c.progress < c.total() / 2 ? c.origin() : c.dest());
            fr.colonie.social.Breeders.giveBack(level, near == null ? null : near.hall, c.beast);
            c.beast = null;
        }
        caravans.remove(c);
        fr.colonie.health.Epidemics.forgetCaravan(level, c.id);
        lostUntil.put(routeKey(c.kind, c.from, c.to), level.getDayTime() / 24000L + 2);
        setDirty();
        ColonieMod.LOGGER.info("Caravane {} perdue", c.id);
    }

    // ---------------------------------------------------------------- guilde et contrats

    /** La ville a-t-elle une maison de la guilde des aventuriers (un maître de guilde y vit) ? */
    public static boolean hasGuild(ServerLevel level, Site s) {
        if (s.hall == null) return false;
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (r.role() == NpcRole.ADVENTURER_MASTER && r.status() == NpcRecord.Status.VIVANT && s.hall.equals(r.hall())) return true;
        }
        return false;
    }

    /** Les contrats d'escorte affichés dans la ville de ce maître de guilde. */
    public List<Caravan> contractsAt(@Nullable BlockPos hall, WorldPlan plan) {
        List<Caravan> out = new ArrayList<>();
        if (hall == null) return out;
        for (Caravan c : caravans) {
            Site here = plan.byId(c.origin());
            if (c.contract == CONTRACT_POSTED && here != null && hall.equals(here.hall)) out.add(c);
        }
        return out;
    }

    /** Un joueur prend le contrat : la caravane part tout de suite, il doit rester avec elle jusqu'au bout. */
    public boolean accept(ServerPlayer p, Caravan c) {
        if (c.contract != CONTRACT_POSTED) return false;
        for (Caravan o : caravans) {
            if (o.contract == CONTRACT_PLAYER && p.getUUID().equals(o.contractor)) {
                p.sendSystemMessage(Component.translatable("caravan.colonie.contract_busy").withStyle(ChatFormatting.RED));
                return false;
            }
        }
        c.contract = CONTRACT_PLAYER;
        c.contractor = p.getUUID();
        setOff(c);
        // il attend à la sortie de la ville
        Site here = WorldPlan.get(p.serverLevel()).byId(c.origin());
        if (here != null) c.progress = Math.min(c.total() / 3, here.radius() + 12);
        Site dest = WorldPlan.get(p.serverLevel()).byId(c.dest());
        p.sendSystemMessage(Component.translatable("caravan.colonie.contract_taken", describe(p.serverLevel(), c), c.reward(),
                dest == null ? "?" : dest.name).withStyle(ChatFormatting.GOLD));
        return true;
    }

    /** Le joueur sous contrat doit rester avec la caravane (deux minutes d'absence : contrat rompu). */
    private void watchContractor(ServerLevel level, Caravan c) {
        ServerPlayer p = c.contractor == null ? null : level.getServer().getPlayerList().getPlayer(c.contractor);
        ColonistEntity m = Wanderers.body(level, c.merchant);
        BlockPos at = m != null ? m.blockPosition() : c.at(c.progress);
        boolean near = p != null && p.level() == level
                && p.blockPosition().distSqr(new BlockPos(at.getX(), p.getBlockY(), at.getZ())) < 96 * 96;
        c.away = near ? 0 : c.away + 1;
        // avant le départ, il a cinq minutes pour rejoindre le marchand à la sortie de la ville
        int grace = c.live ? 0 : 180;
        if (c.away == 60 + grace && p != null) {
            p.sendSystemMessage(Component.translatable("caravan.colonie.contract_warn", describe(level, c)).withStyle(ChatFormatting.YELLOW));
        }
        if (c.away >= 120 + grace) {
            if (p != null) p.sendSystemMessage(Component.translatable("caravan.colonie.contract_failed", describe(level, c)).withStyle(ChatFormatting.RED));
            c.contract = CONTRACT_NONE;
            c.contractor = null;
        }
    }

    /** Le joueur qui escorte cette caravane, s'il est là. */
    @Nullable
    public static ServerPlayer contractor(ServerLevel level, Caravan c) {
        if (c.contract != CONTRACT_PLAYER || c.contractor == null) return null;
        ServerPlayer p = level.getServer().getPlayerList().getPlayer(c.contractor);
        return p != null && p.level() == level ? p : null;
    }

    private static void tellTown(ServerLevel level, @Nullable Site s, Component msg) {
        if (s == null) return;
        Wanderers.tellNear(level, s.center, s.radius() + 80, msg.copy().withStyle(ChatFormatting.YELLOW));
    }

    // ---------------------------------------------------------------- retour au foyer

    /**
     * Cette personne rentre chez elle à pied : sur le papier pendant le trajet, puis elle réapparaît en ville,
     * hors de vue. Son corps actuel (s'il est là) s'en va dès que personne ne le regarde.
     */
    void sendHome(ServerLevel level, NpcRecord r, @Nullable BlockPos from, boolean keepJob) {
        ColonistEntity body = Wanderers.body(level, r.id());
        r.setCaravan(HOMEWARD);
        if (!keepJob) r.setJob(null); // l'escorte d'un jour redevient un habitant comme les autres
        Wanderers.fade(level, body);
        long walk = from == null || r.hall() == null ? 0 : (long) (Math.sqrt(from.distSqr(r.hall())) / SPEED * 20);
        homecomings.add(new Homecoming(r.id(), level.getGameTime() + walk));
        setDirty();
    }

    // ---------------------------------------------------------------- la vie en route

    /** La nuit tombe : la caravane campe au bord de la route (sauf si la ville est toute proche). */
    public static boolean camping(ServerLevel level, Caravan c) {
        long t = level.getDayTime() % 24000L;
        return t >= 13000 && t < 23000 && !c.entering && c.total() - c.progress > 120;
    }

    /** Le marchand allume un feu à côté de lui, une fois par soir. */
    public static void lightCamp(ServerLevel level, Caravan c, ColonistEntity m) {
        if (c.fire != null) return;
        for (int i = 0; i < 8; i++) {
            BlockPos p = Wanderers.surface(level, m.getBlockX() + (i % 2 == 0 ? 2 : -2), m.getBlockZ() + (i / 2) - 1);
            if (!level.getBlockState(p).isAir() || !level.getBlockState(p.below()).isFaceSturdy(level, p.below(), net.minecraft.core.Direction.UP)) continue;
            if (!Wanderers.dry(level, p) || Math.abs(p.getY() - m.getBlockY()) > 1) continue;
            level.setBlock(p, net.minecraft.world.level.block.Blocks.CAMPFIRE.defaultBlockState(), 3);
            c.fire = p;
            Wanderers.tellNear(level, p, 48, Component.translatable("caravan.colonie.camp", describe(level, c)).withStyle(ChatFormatting.GRAY));
            return;
        }
    }

    /** Au matin, on éteint le feu (les cendres restent au bord de la route) et on repart. */
    private static void breakCamp(ServerLevel level, Caravan c) {
        BlockPos p = c.fire;
        c.fire = null;
        if (p == null || !level.isLoaded(p)) return;
        var st = level.getBlockState(p);
        if (st.is(net.minecraft.world.level.block.Blocks.CAMPFIRE)) {
            level.setBlock(p, st.setValue(net.minecraft.world.level.block.CampfireBlock.LIT, false), 3);
        }
    }

    /** De temps en temps, le marchand dit un mot à ceux qui marchent avec lui. */
    private static void talk(ServerLevel level, Caravan c, ColonistEntity m) {
        long now = level.getGameTime();
        if (now < c.nextTalk) return;
        c.nextTalk = now + 20 * (50 + level.random.nextInt(60));
        if (!Wanderers.playerNear(level, m.getX(), m.getZ(), 20)) return;
        String kind;
        int n;
        if (camping(level, c)) {
            kind = "night";
            n = 4;
        } else if (level.isRaining()) {
            kind = "rain";
            n = 4;
        } else if (c.total() - c.progress < 160) {
            kind = "near";
            n = 3;
        } else if (c.contract == CONTRACT_PLAYER && c.contractor != null) {
            kind = "escort";
            n = 4;
        } else {
            kind = "road";
            n = 6;
        }
        WorldPlan plan = WorldPlan.get(level);
        Site dest = plan.byId(c.dest());
        Component line = Component.translatable("caravan.colonie.talk." + kind + "." + level.random.nextInt(n), dest == null ? "?" : dest.name);
        Wanderers.tellNear(level, m.blockPosition(), 20,
                Component.translatable("caravan.colonie.says", m.record().fullName(), line).withStyle(ChatFormatting.YELLOW));
    }

    // ---------------------------------------------------------------- les marchés

    /** Les prix d'un marché bougent : une caravane arrive (abondance), ou n'arrivera pas (rareté). */
    void market(ServerLevel level, @Nullable Site s, double delta, int cause) {
        if (s == null) return;
        double before = pressure.getOrDefault(s.id, 0.0);
        double after = Math.max(-0.25, Math.min(0.4, before + delta));
        pressure.put(s.id, after);
        pressureCause.put(s.id, cause);
        setDirty();
        if (Math.abs(after) >= 0.1 && Math.signum(after) == Math.signum(delta)) {
            tellTown(level, s, Component.translatable(after > 0 ? "market.colonie.news_up" : "market.colonie.news_down", s.name,
                    Math.round(Math.abs(after) * 100)));
        }
    }

    /** Chaque jour, les prix reviennent peu à peu à la normale. */
    private void marketDecay(long day) {
        if (marketDay < 0 || day <= marketDay) {
            if (marketDay < 0) marketDay = day;
            return;
        }
        long days = day - marketDay;
        marketDay = day;
        pressure.replaceAll((k, v) -> Math.abs(v) < 0.02 ? 0.0 : v * Math.pow(0.75, days));
        pressure.values().removeIf(v -> v == 0.0);
        setDirty();
    }

    /** Ce que valent les marchandises dans la ville de cet hôtel de ville, par rapport à d'habitude (1 : normal). */
    public static double priceFactor(ServerLevel level, @Nullable BlockPos hall) {
        Site s = WorldPlan.get(level).byHall(hall);
        return s == null ? 1.0 : 1.0 + get(level).pressure.getOrDefault(s.id, 0.0);
    }

    /** La ligne « cours du marché » d'une ville, pour la fiche du maître de la guilde marchande. */
    public static Component marketLine(ServerLevel level, @Nullable BlockPos hall) {
        Site s = WorldPlan.get(level).byHall(hall);
        if (s == null) return Component.empty();
        Caravans d = get(level);
        double p = d.pressure.getOrDefault(s.id, 0.0);
        int pct = (int) Math.round(Math.abs(p) * 100);
        if (pct < 3) return Component.translatable("market.colonie.normal", s.name).withStyle(ChatFormatting.GRAY);
        int cause = d.pressureCause.getOrDefault(s.id, 0);
        return Component.translatable(p > 0 ? "market.colonie.high" + cause : "market.colonie.low" + cause, s.name, pct)
                .withStyle(p > 0 ? ChatFormatting.RED : ChatFormatting.GREEN);
    }

    /** Quelqu'un qui n'est pas d'une caravane (un chasseur de primes…) rentre chez lui à pied. */
    public static void walkHome(ServerLevel level, NpcRecord r, @Nullable BlockPos from) {
        get(level).sendHome(level, r, from, true);
    }

    private void homecomings(ServerLevel level) {
        if (homecomings.isEmpty()) return;
        long now = level.getGameTime();
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        ColonyData data = ColonyData.get(level);
        homecomings.removeIf(h -> {
            NpcRecord r = reg.find(h.id());
            if (r == null || r.status() != NpcRecord.Status.VIVANT || r.caravan() != HOMEWARD) return true;
            if (now < h.readyAt()) return false;
            ColonyData.Colony town = data.colony(r.hall());
            if (town == null) {
                r.setStatus(NpcRecord.Status.PARTI, fr.colonie.time.ColonieCalendar.get(level.getServer()).totalTicks());
                return true;
            }
            ColonistEntity walker = Wanderers.body(level, r.id());
            if (walker != null) {
                if (walker.blockPosition().distSqr(town.hall) > Math.pow(ColonyData.radius(town.hall), 2)) return false; // pas encore parti
                // un joueur l'a suivi des yeux tout du long : il est arrivé sur ses deux jambes
                r.setCaravan(0);
                Wanderers.stay(walker);
                walker.setTownHall(town.hall);
                walker.refreshName();
                return true;
            }
            if (!level.isLoaded(town.hall)) {
                // la ville dort : il est rentré ; son corps reviendra avec la ville (il n'y en a pas d'autre)
                return false;
            }
            // le rayon de la colonie d'un joueur n'est pas enregistré (0) : on demande le rayon réel
            int radius = ColonyData.radius(town.hall);
            BlockPos spot = Wanderers.homeSpot(level, town.hall, radius);
            // un joueur qui reste au milieu de sa colonie en terrain découvert : on entre par le bord, au loin
            if (spot == null && now > h.readyAt() + 600) spot = Wanderers.edgeSpot(level, town.hall, radius);
            if (spot == null) return false;
            r.setCaravan(0);
            ColonistEntity body = Wanderers.spawn(level, r, spot);
            if (body == null) {
                r.setCaravan(HOMEWARD);
                return false;
            }
            body.setTownHall(town.hall);
            body.refreshName();
            if (r.job() == JobType.GUARD) Ranks.equipGuard(body, Ranks.rank(r));
            if (!town.npcOwned) fr.colonie.population.PopulationService.tellLord(level.getServer(), town,
                    Component.translatable("msg.colonie.came_home", r.fullName(), ColonyData.displayName(town)).withStyle(ChatFormatting.GREEN));
            return true;
        });
        setDirty();
    }

    // ================================================================ en vrai

    /** Un trajet entre deux terres séparées par la mer. */
    private static boolean atSea(WorldPlan plan, Caravan c) {
        Site a = plan.byId(c.from), b = plan.byId(c.to);
        return a != null && b != null && !ColonieWorld.sameLand(a, b);
    }

    private static void show(ServerLevel level, Caravan c, BlockPos p) {
        BlockPos at = Wanderers.surface(level, p.getX(), p.getZ());
        if (!Wanderers.dry(level, at)) return; // sur un pont ou un gué : un peu plus loin
        if (!Wanderers.unseen(level, at)) return; // jamais sous les yeux d'un joueur
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        NpcRecord mr = reg.find(c.merchant);
        if (mr == null || Wanderers.spawn(level, mr, at) == null) return;
        int k = 0;
        for (UUID u : c.escorts) {
            NpcRecord r = reg.find(u);
            if (r == null) continue;
            BlockPos e = Wanderers.surface(level, at.getX() + (k % 2 == 0 ? 2 : -2), at.getZ() + 1 + k);
            ColonistEntity body = Wanderers.spawn(level, r, Wanderers.dry(level, e) ? e : at);
            if (body != null) {
                Ranks.equipGuard(body, c.sworn.contains(u) ? Ranks.rank(r) : Ranks.Rank.GUARD);
                if (c.royal() && k == 0) {
                    // le premier garde du roi porte l'étendard
                    body.setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, new ItemStack(Items.RED_BANNER));
                    body.setDropChance(net.minecraft.world.entity.EquipmentSlot.OFFHAND, 0f);
                }
            }
            k++;
        }
        c.donkey = spawnDonkey(level, c, at);
        if (c.cart()) c.wagon = spawnWagon(level, c);
        c.live = true;
    }

    /** L'âne bâté : son coffre porte la première part de la cargaison, objet pour objet. */
    @Nullable
    private static UUID spawnDonkey(ServerLevel level, Caravan c, BlockPos at) {
        CompoundTag t;
        if (c.beast != null) {
            // son âne à lui, tel qu'on l'a laissé
            t = c.beast.copy();
            t.remove("Items"); // le coffre est rempli d'après la cargaison
        } else {
            // pas d'âne à lui : un âne de louage, comme avant
            t = new CompoundTag();
            t.putString("id", "minecraft:donkey");
        }
        t.putBoolean("ChestedHorse", true);
        t.putBoolean("Tame", true);
        UUID id = UUID.randomUUID();
        t.putUUID("UUID", id);
        LIVE_DONKEYS.add(id);
        Entity e = EntityType.loadEntityRecursive(t, level, en -> {
            BlockPos dp = Wanderers.surface(level, at.getX(), at.getZ() - 2);
            boolean free = Math.abs(dp.getY() - at.getY()) <= 2 && Wanderers.dry(level, dp)
                    && level.getBlockState(dp).getCollisionShape(level, dp).isEmpty()
                    && level.getBlockState(dp.above()).getCollisionShape(level, dp.above()).isEmpty();
            BlockPos where = free ? dp : at;
            en.moveTo(where.getX() + 0.5, where.getY(), where.getZ() + 0.5, 0f, 0f);
            return en;
        });
        if (e == null) {
            LIVE_DONKEYS.remove(id);
            return null;
        }
        e.addTag("colonie.caravan");
        // la bourse reste à la ceinture du marchand : le coffre ne porte que les marchandises
        fill(e, c, 0);
        e.setCustomName(Component.translatable(c.royal() ? "entity.colonie.royal_donkey" : "entity.colonie.caravan_donkey"));
        if (!level.addFreshEntity(e)) {
            LIVE_DONKEYS.remove(id);
            return null;
        }
        return id;
    }

    /** La charrette du marchand riche, attelée à l'âne, avec un coffre : la seconde part de la cargaison. */
    @Nullable
    private static UUID spawnWagon(ServerLevel level, Caravan c) {
        Entity d = c.donkey == null ? null : level.getEntity(c.donkey);
        if (d == null) return null;
        CartEntity w = new CartEntity(fr.colonie.core.Reg.CART_ENTITY.get(), level);
        w.setKind(CartEntity.CART);
        w.setChests(1);
        w.moveTo(d.getX(), d.getY(), d.getZ() - 2.8, d.getYRot(), 0f);
        w.hitch(d);
        w.addTag("colonie.caravan");
        w.setCustomName(Component.translatable("entity.colonie.caravan_cart"));
        fill(w, c, 1);
        LIVE_DONKEYS.add(w.getUUID());
        if (!level.addFreshEntity(w)) {
            LIVE_DONKEYS.remove(w.getUUID());
            return null;
        }
        return w.getUUID();
    }

    private static void followDonkey(ServerLevel level, Caravan c, ColonistEntity m) {
        // l'âne suit le marchand ; la charrette, attelée, suit l'âne toute seule
        if (carrier(level, c, 0) instanceof AbstractChestedHorse d) follow(level, d, m);
    }

    private static void follow(ServerLevel level, AbstractChestedHorse d, ColonistEntity m) {
        double dd = d.distanceToSqr(m);
        if (d.isInWall()) d.teleportTo(m.getX(), m.getY(), m.getZ());
        else if (dd > 20 * 20 && Wanderers.unseen(level, d.blockPosition()) && Wanderers.unseen(level, m.blockPosition())) {
            d.teleportTo(m.getX(), m.getY(), m.getZ());
        } else if (dd > 3 * 3) d.getNavigation().moveTo(m, 2.2);
    }

    /** Retour sur le papier : les corps disparaissent (sans mourir). */
    static void hide(ServerLevel level, Caravan c) {
        ColonistEntity m = Wanderers.body(level, c.merchant);
        if (m != null) m.vanish();
        for (UUID u : c.escorts) {
            ColonistEntity e = Wanderers.body(level, u);
            if (e != null) e.vanish();
        }
        pull(level, c);
        hideDonkey(level, c);
        c.live = false;
    }

    /** Première place de la cargaison portée par l'âne ({@code k = 0}) ou la charrette ({@code k = 1}), et leur nombre. */
    private static int base(int k) {
        return k == 0 ? 0 : SLOTS;
    }

    private static int size(int k) {
        return k == 0 ? SLOTS : CartEntity.CHEST_SLOTS;
    }

    /** L'âne ({@code k = 0}) ou la charrette ({@code k = 1}), s'ils sont là. */
    @Nullable
    private static Entity carrier(ServerLevel level, Caravan c, int k) {
        UUID id = k == 0 ? c.donkey : c.wagon;
        Entity e = id == null ? null : level.getEntity(id);
        if (e instanceof AbstractChestedHorse d) return d.isAlive() && d.hasChest() ? d : null;
        return e instanceof CartEntity w && !w.isRemoved() ? w : null;
    }

    private static ItemStack slot(Entity e, int i) {
        return e instanceof CartEntity w ? w.cargo.getItem(i) : ((AbstractChestedHorse) e).getSlot(500 + i).get();
    }

    private static void setSlot(Entity e, int i, ItemStack s) {
        if (e instanceof CartEntity w) w.cargo.setItem(i, s);
        else if (e instanceof AbstractChestedHorse d) d.getSlot(500 + i).set(s);
    }

    /** Remplit le coffre de l'âne ou de la charrette avec sa part de la cargaison. */
    private static void fill(Entity e, Caravan c, int k) {
        c.fit();
        for (int i = 0; i < size(k); i++) {
            int at = base(k) + i;
            setSlot(e, i, at < c.cargo.size() ? c.cargo.get(at).copy() : ItemStack.EMPTY);
        }
    }

    /** La cargaison, c'est ce qu'il y a dans les coffres (un joueur a pu y prendre ou y mettre quelque chose). */
    private static void pull(ServerLevel level, Caravan c) {
        c.fit();
        for (int k = 0; k < 2; k++) {
            Entity e = carrier(level, c, k);
            if (e == null) continue;
            for (int i = 0; i < size(k) && base(k) + i < c.cargo.size(); i++) {
                ItemStack s = slot(e, i);
                c.cargo.set(base(k) + i, s.isEmpty() ? ItemStack.EMPTY : s.copy());
            }
        }
    }

    /** Les coffres suivent la cargaison (après une vente, un achat, un pillage). */
    private static void push(ServerLevel level, Caravan c) {
        for (int k = 0; k < 2; k++) {
            Entity e = carrier(level, c, k);
            if (e != null) fill(e, c, k);
        }
    }

    /**
     * L'âne est mort, ou la charrette a été démontée : son coffre est tombé par terre (le jeu, ou la charrette, s'en
     * charge), sa part de la cargaison avec. Une charrette démontée tombe en objet : le marchand n'en a plus.
     */
    public static void donkeyDied(ServerLevel level, UUID id) {
        Caravans data = get(level);
        for (Caravan c : data.caravans) {
            int k = id.equals(c.donkey) ? 0 : id.equals(c.wagon) ? 1 : -1;
            if (k < 0) continue;
            c.fit();
            boolean lost = false;
            for (int i = base(k); i < base(k) + size(k) && i < c.cargo.size(); i++) {
                lost |= !c.cargo.get(i).isEmpty();
                c.cargo.set(i, ItemStack.EMPTY);
            }
            if (lost) data.market(level, WorldPlan.get(level).byId(c.dest()), 0.1, CAUSE_ROBBED);
            LIVE_DONKEYS.remove(id);
            if (k == 0) {
                c.donkey = null;
                c.beast = null; // son âne est mort : il faudra en racheter un
            }
            else {
                c.wagon = null;
                c.cartItem = ItemStack.EMPTY;
                c.fit();
            }
            data.setDirty();
            return;
        }
    }

    private static void hideDonkey(ServerLevel level, Caravan c) {
        for (UUID a : new UUID[]{c.donkey, c.wagon}) {
            if (a == null) continue;
            Entity d = level.getEntity(a);
            if (d != null && a.equals(c.donkey) && c.beast != null && d.isAlive()) {
                // son âne à lui : on le garde tel qu'il est (santé, robe), le coffre suit la cargaison
                d.ejectPassengers();
                CompoundTag t = new CompoundTag();
                if (d.save(t)) {
                    t.remove("Items");
                    c.beast = t;
                }
            }
            if (d != null) d.discard();
            LIVE_DONKEYS.remove(a);
        }
        c.donkey = null;
        c.wagon = null;
    }

    /** On vide l'âne et la charrette : toute la cargaison est emportée (les coffres sont vidés). */
    static List<ItemStack> unload(ServerLevel level, Caravan c) {
        pull(level, c);
        if (c.laden()) get(level).market(level, WorldPlan.get(level).byId(c.dest()), 0.15, CAUSE_ROBBED);
        List<ItemStack> out = c.takeAll();
        push(level, c);
        get(level).setDirty();
        return out;
    }

    /**
     * Les bandits ont pillé la caravane : toutes les marchandises (les vraies piles, versées dans {@code into}, que le
     * clan rangera dans le coffre de son camp) et la moitié de la bourse. Retourne cette moitié en émeraudes (10
     * pièces l'une) : exactement ce qui sort de la bourse, rien de plus.
     */
    static int rob(ServerLevel level, Caravan c, List<ItemStack> into) {
        for (ItemStack it : unload(level, c)) into.add(fr.colonie.player.Justice.markStolen(it));
        int em = (int) (c.purse / 2 / 10);
        c.purse -= em * 10L;
        get(level).setDirty();
        return em;
    }

    /**
     * Un brigand (joueur) arrête la caravane : « Halte-là ! ». Si l'escorte ne fait pas le poids, le marchand se rend
     * et donne la moitié de sa bourse et ses marchandises ; sinon l'escorte attaque. Le marchand et l'escorte s'en
     * souviendront, et la nouvelle court jusqu'à la ville d'arrivée.
     */
    public static boolean holdUp(ServerPlayer p, ColonistEntity merchant, double strength) {
        ServerLevel level = p.serverLevel();
        Caravans data = get(level);
        Caravan c = data.byId(merchant.record().caravan());
        if (c == null || c.merchant == null || !c.merchant.equals(merchant.getUUID())) return false;
        if (c.contract == CONTRACT_PLAYER && p.getUUID().equals(c.contractor)) {
            p.displayClientMessage(Component.translatable("msg.colonie.holdup_own"), true);
            return false;
        }
        if (!c.laden() && c.purse < 10) {
            p.displayClientMessage(Component.translatable("msg.colonie.holdup_empty", describe(level, c)), true);
            return false;
        }
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        // l'escorte présente (debout), et les brigands des clans qui vous prêtent main-forte
        List<ColonistEntity> guards = new ArrayList<>();
        double defence = 0;
        for (UUID u : c.escorts) {
            ColonistEntity e = Wanderers.body(level, u);
            NpcRecord r = reg.find(u);
            if (e == null || r == null || e.isDowned() || e.distanceToSqr(merchant) > 16 * 16) continue;
            guards.add(e);
            defence += Math.max(3, Ranks.level(r)) * 1.5;
        }
        for (ColonistEntity b : level.getEntitiesOfClass(ColonistEntity.class, p.getBoundingBox().inflate(16),
                e -> e.isBandit() && !e.isDowned())) {
            strength += Math.max(3, Ranks.level(b.record()));
        }
        boolean yields = defence <= 0 || level.random.nextDouble() < strength / (strength + defence);
        fr.colonie.npc.NpcInteractions.witness(p, merchant, merchant.record(), fr.colonie.npc.TrustEvent.VOL);
        for (ColonistEntity g : guards) fr.colonie.npc.NpcInteractions.witness(p, g, g.record(), fr.colonie.npc.TrustEvent.VOL_TEMOIN);
        // le marchand et ses gardes raconteront l'attaque dans leur ville
        java.util.Set<UUID> seen = fr.colonie.social.Reputation.ids(guards);
        seen.add(merchant.getUUID());
        fr.colonie.social.Reputation.deed(p, merchant.blockPosition(), merchant.getTownHall(), fr.colonie.social.Reputation.Deed.VOL,
                Component.literal(merchant.record().fullName()), seen);
        if (!yields) {
            for (ColonistEntity g : guards) g.setTarget(p);
            p.sendSystemMessage(Component.translatable("msg.colonie.holdup_refused", describe(level, c)).withStyle(ChatFormatting.RED));
            fr.colonie.player.Outlaw.theft(p, fr.colonie.player.Outlaw.HOLDUP); // c'est tout de même un vol à main armée
            return true;
        }
        // le marchand se rend : la moitié de sa bourse (en émeraudes) et toute la cargaison de l'âne
        int em = (int) (c.purse / 2 / 10);
        c.purse -= em * 10L;
        List<ItemStack> loot = new ArrayList<>();
        for (int left = em; left > 0; left -= 64) loot.add(new ItemStack(Items.EMERALD, Math.min(64, left)));
        for (ItemStack it : unload(level, c)) loot.add(fr.colonie.player.Justice.markStolen(it));
        for (ItemStack it : loot) if (!p.getInventory().add(it)) p.drop(it, false);
        for (ColonistEntity g : guards) g.setTarget(null);
        merchant.getNavigation().stop();
        level.playSound(null, merchant.blockPosition(), net.minecraft.sounds.SoundEvents.VILLAGER_NO, net.minecraft.sounds.SoundSource.NEUTRAL, 1f, 0.9f);
        p.sendSystemMessage(Component.translatable("msg.colonie.holdup_ok", describe(level, c), em).withStyle(ChatFormatting.GOLD));
        Site dest = WorldPlan.get(level).byId(c.dest());
        Component news = Component.translatable("caravan.colonie.held_up", describe(level, c), p.getDisplayName());
        tellTown(level, dest, news);
        ColonieMod.LOGGER.info("Caravane {} détroussée par {} ({} ém.)", c.id, p.getName().getString(), em);
        fr.colonie.player.Outlaw.theft(p, fr.colonie.player.Outlaw.HOLDUP);
        return true;
    }

    /** Nom pour les nouvelles : « la caravane de Pierre Lefort (Fonroche → Unterlinden) », « la caravane royale (…) ». */
    public static Component describe(ServerLevel level, Caravan c) {
        WorldPlan plan = WorldPlan.get(level);
        Site a = plan.byId(c.back ? c.to : c.from), b = plan.byId(c.back ? c.from : c.to);
        String sa = a == null ? "?" : a.name, sb = b == null ? "?" : b.name;
        if (c.royal()) return Component.translatable("caravan.colonie.royal", sa, sb);
        NpcRecord m = NpcRegistry.get(level.getServer()).find(c.merchant);
        String who = m == null ? "?" : m.fullName();
        boolean vowel = !who.isEmpty() && "AEIOUYÉÈÊÂÎÔÛaeiouyéèêâîôû".indexOf(who.charAt(0)) >= 0;
        return Component.translatable(vowel ? "caravan.colonie.name_v" : "caravan.colonie.name", who, sa, sb);
    }

    /** Où marcher : quelques blocs plus loin sur la route ; en arrivant, vers l'hôtel de ville. */
    @Nullable
    public BlockPos nextStep(ServerLevel level, Caravan c) {
        path(level, WorldPlan.get(level), c);
        if (c.entering) {
            Site s = WorldPlan.get(level).byId(c.dest());
            if (s != null && s.hall != null) return s.hall;
        }
        BlockPos p = c.at(c.progress + 14);
        if (!level.isLoaded(p)) return null;
        return Wanderers.surface(level, p.getX(), p.getZ());
    }

    // ================================================================ sauvegarde

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag l = new ListTag();
        for (Caravan c : caravans) l.add(c.save(registries));
        tag.put("caravans", l);
        tag.putInt("next", nextId);
        CompoundTag lost = new CompoundTag();
        lostUntil.forEach(lost::putLong);
        tag.put("lost", lost);
        ListTag home = new ListTag();
        for (Homecoming h : homecomings) {
            CompoundTag t = new CompoundTag();
            t.putUUID("id", h.id());
            t.putLong("at", h.readyAt());
            home.add(t);
        }
        tag.put("homecomings", home);
        CompoundTag mk = new CompoundTag();
        pressure.forEach((k, v) -> {
            CompoundTag t = new CompoundTag();
            t.putDouble("p", v);
            t.putInt("c", pressureCause.getOrDefault(k, 0));
            mk.put(String.valueOf(k), t);
        });
        tag.put("markets", mk);
        tag.putLong("marketDay", marketDay);
        return tag;
    }

    public static Caravans load(CompoundTag tag, HolderLookup.Provider registries) {
        Caravans d = new Caravans();
        for (Tag raw : tag.getList("caravans", Tag.TAG_COMPOUND)) d.caravans.add(Caravan.load((CompoundTag) raw, registries));
        d.nextId = Math.max(1, tag.getInt("next"));
        CompoundTag lost = tag.getCompound("lost");
        for (String k : lost.getAllKeys()) d.lostUntil.put(k, lost.getLong(k));
        for (Tag raw : tag.getList("homecomings", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            d.homecomings.add(new Homecoming(t.getUUID("id"), t.getLong("at")));
        }
        CompoundTag mk = tag.getCompound("markets");
        for (String k : mk.getAllKeys()) {
            try {
                CompoundTag t = mk.getCompound(k);
                d.pressure.put(Integer.parseInt(k), t.getDouble("p"));
                d.pressureCause.put(Integer.parseInt(k), t.getInt("c"));
            } catch (NumberFormatException ignored) {
            }
        }
        d.marketDay = tag.contains("marketDay") ? tag.getLong("marketDay") : -1;
        return d;
    }
}
