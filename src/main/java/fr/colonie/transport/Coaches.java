package fr.colonie.transport;

import fr.colonie.ColonieMod;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.colony.JobType;
import fr.colonie.colony.block.TownHallBlockEntity;
import fr.colonie.core.Reg;
import fr.colonie.core.network.QuestOffer;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import fr.colonie.player.PlayerData;
import fr.colonie.player.PlayerProfile;
import fr.colonie.social.Breeders;
import fr.colonie.social.Commerce;
import fr.colonie.social.NpcActions;
import fr.colonie.world.Caravans;
import fr.colonie.world.Site;
import fr.colonie.world.SiteKind;
import fr.colonie.world.Wanderers;
import fr.colonie.world.WorldPlan;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;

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
 * Cochers et compagnies de transport.
 * <ul>
 *   <li><b>Le cocher d'un joueur</b> : qui a un carrosse peut engager un habitant (libre) comme cocher, à la
 *       semaine ; ses gages lui sont payés d'avance (ils vont dans sa bourse). Assis sur le siège, il conduit le
 *       carrosse, son cheval et ses voyageurs jusqu'à la ville choisie. Gages finis : il rentre chez lui à pied.
 *       Sans cocher, le joueur conduit lui-même (il attelle et monte en selle).</li>
 *   <li><b>Les compagnies de transport</b> : dans une ville ou un bourg, un habitant qui a fait fortune fonde la
 *       sienne. Il achète un carrosse à l'artisan (ou le lui commande) et un cheval de trait, et engage un cocher. Le
 *       carrosse attend près de l'hôtel de ville ; le voyageur paie sa place, le patron en garde l'essentiel, le
 *       cocher a sa part. Après le voyage, la voiture rentre sur le papier (le temps du trajet). Le patron mort, la
 *       compagnie ferme : le carrosse revient au grenier.</li>
 * </ul>
 * Rien n'y est créé de rien : le carrosse est un vrai objet, payé ; l'argent des places et des gages passe de
 * main en main.
 */
public class Coaches extends SavedData {
    private static final String NAME = "colonie_coaches";
    /** Code de « caravane » d'un cocher en service (son corps est assis sur le siège ; voir NpcRecord.caravan). */
    public static final int ON_DUTY = -2;
    /** Gages d'un cocher, en émeraudes par jour, payés à la semaine. */
    public static final int WAGE = 2, WEEK = 7;
    /** Fortune (en pièces) qu'il faut pour fonder une compagnie. */
    public static final long FOUNDING = 250;
    /** Vitesse d'un carrosse sur le papier (blocs par seconde), pour le retour d'une voiture de compagnie. */
    private static final double SPEED = 6;

    /** Voitures et chevaux des compagnies actuellement dans le monde (les autres, revenus d'une sauvegarde, sont refusés). */
    static final Set<UUID> LIVE = new HashSet<>();

    public static boolean isLive(UUID id) {
        return LIVE.contains(id);
    }

    /** Un cocher engagé par un joueur, payé jusqu'à ce jour. */
    record Contract(UUID coachman, UUID employer, long paidUntil) {}

    /** Une compagnie de transport. */
    static final class Company {
        int id;
        int site;
        UUID owner;
        @Nullable
        UUID coachman;
        ItemStack coach = ItemStack.EMPTY;
        /** Le cheval de trait, acheté à l'éleveur, gardé à la remise (sauvegardé) quand la voiture n'est pas dehors. */
        @Nullable
        CompoundTag horseTag;
        /** Sur la route du retour jusqu'à ce moment (temps de jeu). */
        long busyUntil;
        @Nullable
        transient UUID cart, horse;
        /** Essais d'achat d'un cheval sans succès (au-delà, la ville prête un cheval, comme avant). */
        transient int horseWait;
        /** Secondes passées sans voyageur, loin de chez elle. */
        transient int idle;

        CompoundTag save(HolderLookup.Provider reg) {
            CompoundTag t = new CompoundTag();
            t.putInt("id", id);
            t.putInt("site", site);
            t.putUUID("owner", owner);
            if (coachman != null) t.putUUID("coachman", coachman);
            if (!coach.isEmpty()) t.put("coach", coach.save(reg));
            if (horseTag != null) t.put("horse", horseTag);
            t.putLong("busy", busyUntil);
            return t;
        }

        static Company load(CompoundTag t, HolderLookup.Provider reg) {
            Company c = new Company();
            c.id = t.getInt("id");
            c.site = t.getInt("site");
            c.owner = t.getUUID("owner");
            if (t.hasUUID("coachman")) c.coachman = t.getUUID("coachman");
            if (t.contains("coach")) c.coach = ItemStack.parse(reg, t.get("coach")).orElse(ItemStack.EMPTY);
            c.busyUntil = t.getLong("busy");
            if (t.contains("horse", Tag.TAG_COMPOUND)) c.horseTag = t.getCompound("horse");
            return c;
        }
    }

    /** Un carrosse en route : il réapparaît à l'arrivée, avec son cheval et ses voyageurs, dès que le terrain est prêt. */
    record Arrival(CompoundTag cart, @Nullable CompoundTag horse, List<UUID> riders, BlockPos at, long since) {}

    private final Map<UUID, Contract> contracts = new HashMap<>();
    private final List<Company> companies = new ArrayList<>();
    private final transient List<Arrival> arrivals = new ArrayList<>();
    private int nextId = 1;
    private transient int clock;

    public static Coaches get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(Coaches::new, Coaches::load, null), NAME);
    }

    // ================================================================ chaque seconde

    public static void tick(ServerLevel level) {
        Coaches d = get(level);
        d.arrivals(level);
        d.clock++;
        if (d.clock % 20 == 3) d.wages(level);
        if (d.clock % 30 == 11) d.found(level);
        for (Company c : new ArrayList<>(d.companies)) d.run(level, c);
    }

    // ================================================================ le cocher d'un joueur

    /** Gages finis : le cocher quitte son siège et rentre chez lui. */
    private void wages(ServerLevel level) {
        long day = level.getDayTime() / 24000L;
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        for (Contract k : new ArrayList<>(contracts.values())) {
            NpcRecord r = reg.find(k.coachman());
            if (r == null || r.status() != NpcRecord.Status.VIVANT) {
                contracts.remove(k.coachman());
                setDirty();
                continue;
            }
            if (day < k.paidUntil()) continue;
            ServerPlayer p = level.getServer().getPlayerList().getPlayer(k.employer());
            if (p != null) p.sendSystemMessage(Component.translatable("coach.colonie.quits", r.fullName()).withStyle(ChatFormatting.YELLOW));
            release(level, r);
            contracts.remove(k.coachman());
            setDirty();
        }
    }

    /** Le cocher redevient un habitant comme les autres, et rentre chez lui à pied. */
    private static void release(ServerLevel level, NpcRecord r) {
        ColonistEntity body = Wanderers.body(level, r.id());
        BlockPos from = body != null ? body.blockPosition() : r.hall();
        if (body != null) body.stopRiding();
        r.setRole(NpcRole.NONE);
        r.setCaravan(0);
        Caravans.walkHome(level, r, from);
    }

    /** Le carrosse de ce joueur, à moins de 24 blocs, sans cocher. */
    @Nullable
    private static CartEntity ownCoach(ServerPlayer p) {
        for (CartEntity c : p.serverLevel().getEntitiesOfClass(CartEntity.class, p.getBoundingBox().inflate(24))) {
            if (c.coach() && c.coachman() == null && p.getUUID().equals(c.owner())) return c;
        }
        return null;
    }

    /** Le carrosse sur lequel ce cocher est assis. */
    @Nullable
    private static CartEntity seat(ColonistEntity coachman) {
        return coachman.getVehicle() instanceof CartEntity c ? c : null;
    }

    // ================================================================ les compagnies

    @Nullable
    private Company byId(int id) {
        for (Company c : companies) if (c.id == id) return c;
        return null;
    }

    @Nullable
    private Company bySite(int site) {
        for (Company c : companies) if (c.site == site) return c;
        return null;
    }

    /** Ce qu'il faut à un marchand riche pour se lancer : {@code least} pièces au moins, {@code wanted} pour être à l'aise. */
    public record Need(long least, long wanted) {}

    /** Ce marchand peut-il emprunter pour une compagnie ? Pour fonder celle de sa ville, ou acheter le carrosse de la sienne. */
    @Nullable
    public static Need need(ServerLevel level, ColonyData.Colony town, NpcRecord r) {
        Site s = WorldPlan.get(level).byId(town.siteId);
        if (s == null || (s.kind != SiteKind.VILLE && s.kind != SiteKind.BOURG) || !founder(r, level.getGameTime())) return null;
        // pas d'artisan, pas de carrosse : il s'endetterait pour rien
        boolean artisan = false;
        for (NpcRecord o : fr.colonie.ai.WorkSite.members(level, town.hall)) artisan |= o.job() == JobType.ARTISAN;
        if (!artisan) return null;
        long coach = Economy.price(new ItemStack(Reg.COACH.get()));
        Company c = get(level).bySite(s.id);
        if (c == null) return new Need(FOUNDING, FOUNDING + coach);
        return c.owner.equals(r.id()) && c.coach.isEmpty() ? new Need(coach, coach + 60) : null;
    }

    /** Qui peut fonder : un habitant libre, ou un marchand établi (son échoppe continue, le cocher fait la route). */
    private static boolean founder(NpcRecord r, long now) {
        return Wanderers.free(r, now) || r.job() == JobType.MERCHANT && r.role() == NpcRole.NONE && r.status() == NpcRecord.Status.VIVANT
                && r.caravan() == 0 && r.clan() == 0 && !r.fence() && r.companion() == null;
    }

    /** Dans chaque ville et chaque bourg, l'habitant le plus riche (s'il l'est assez) fonde une compagnie. */
    private void found(ServerLevel level) {
        WorldPlan plan = WorldPlan.get(level);
        ColonyData data = ColonyData.get(level);
        long now = level.getGameTime();
        for (Site s : plan.sites()) {
            if ((s.kind != SiteKind.VILLE && s.kind != SiteKind.BOURG) || !s.built || s.hall == null || bySite(s.id) != null) continue;
            ColonyData.Colony town = data.colony(s.hall);
            if (town == null || !town.npcOwned) continue;
            NpcRecord best = null;
            for (NpcRecord r : fr.colonie.ai.WorkSite.members(level, town.hall)) {
                if (!founder(r, now) || r.coins() < FOUNDING) continue;
                if (best == null || r.coins() > best.coins()) best = r;
            }
            if (best == null) continue;
            Company c = new Company();
            c.id = nextId++;
            c.site = s.id;
            c.owner = best.id();
            companies.add(c);
            setDirty();
            Wanderers.tellNear(level, s.center, s.radius() + 80, Component.translatable("coach.colonie.founded", best.fullName(), s.name)
                    .withStyle(ChatFormatting.GOLD));
            ColonieMod.LOGGER.info("Compagnie de transport {} fondée à {} par {}", c.id, s.name, best.fullName());
        }
    }

    /** La vie d'une compagnie : carrosse, cocher, voiture qui attend les voyageurs ou rentre de voyage. */
    private void run(ServerLevel level, Company c) {
        WorldPlan plan = WorldPlan.get(level);
        Site home = plan.byId(c.site);
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        NpcRecord owner = reg.find(c.owner);
        if (home == null || home.hall == null || owner == null || owner.status() != NpcRecord.Status.VIVANT) {
            close(level, c, home);
            return;
        }
        NpcRecord driver = c.coachman == null ? null : reg.find(c.coachman);
        if (driver != null && (driver.status() != NpcRecord.Status.VIVANT || driver.role() != NpcRole.COACHMAN)) {
            c.coachman = null;
            driver = null;
            setDirty();
        }
        Entity cart = c.cart == null ? null : level.getEntity(c.cart);
        if (cart instanceof CartEntity w && !w.isRemoved()) {
            // la voiture est dans le monde : à la station, ou arrivée au bout d'un voyage
            boolean riders = false;
            for (Entity e : w.getPassengers()) riders |= e instanceof ServerPlayer;
            boolean athome = w.blockPosition().distSqr(home.hall) < 120 * 120;
            boolean near = Wanderers.playerNear(level, w.getX(), w.getZ(), athome ? 160 : 32);
            c.idle = riders ? 0 : c.idle + 1;
            if (!near || (!athome && c.idle > 30 && Wanderers.unseen(level, w.blockPosition()))) {
                // personne pour la voir : elle rentre (ou reste) à la remise, sur le papier
                if (!athome) c.busyUntil = level.getGameTime() + (long) (Math.sqrt(w.blockPosition().distSqr(home.hall)) / SPEED * 20);
                despawn(level, c, driver);
                setDirty();
            }
            return;
        }
        if (c.cart != null) despawn(level, c, driver); // démontée, ou déchargée avec son terrain
        if (level.getGameTime() < c.busyUntil || !level.isLoaded(home.hall)) return;
        if (clock % 30 != 17) return; // achats et embauche : de temps en temps
        if (c.coach.isEmpty()) {
            buyCoach(level, c, home, owner);
            return;
        }
        if (driver == null) {
            hireDriver(level, c, home, owner);
            return;
        }
        if (c.horseTag == null && !buyHorse(level, c, home, owner) && Breeders.hasBreeder(level, home.hall)
                && ++c.horseWait < 60) {
            return; // l'éleveur n'a pas encore de cheval à vendre : la voiture attend (une demi-heure au plus)
        }
        if (Wanderers.playerNear(level, home.hall, 96)) spawn(level, c, home, driver);
    }

    /** Le patron achète un carrosse à l'étal de l'artisan, ou au grenier ; sinon il le commande. */
    private void buyCoach(ServerLevel level, Company c, Site home, NpcRecord owner) {
        Item coach = Reg.COACH.get();
        long price = Economy.price(new ItemStack(coach));
        if (owner.coins() < price) return;
        ColonyData data = ColonyData.get(level);
        ItemStack got = ItemStack.EMPTY;
        NpcRecord seller = null;
        for (NpcRecord r : fr.colonie.ai.WorkSite.members(level, home.hall)) {
            if (r.chest() == null || r.status() != NpcRecord.Status.VIVANT) continue;
            if (!(level.getBlockEntity(r.chest()) instanceof Container box)) continue;
            got = Economy.take(box, st -> st.is(coach), 1);
            if (!got.isEmpty()) {
                seller = r;
                break;
            }
        }
        if (got.isEmpty() && level.getBlockEntity(home.hall) instanceof TownHallBlockEntity hall) got = Economy.take(hall, st -> st.is(coach), 1);
        if (got.isEmpty()) {
            data.request(home.hall, coach, owner.id(), level.getGameTime());
            return;
        }
        owner.addCoins(-price);
        if (seller != null) seller.addCoins(price);
        else {
            ColonyData.Colony town = data.colony(home.hall);
            if (town != null) town.treasury += price;
        }
        data.clearRequests(home.hall, owner.id(), coach);
        data.markDirty();
        c.coach = got;
        setDirty();
    }

    /** Le patron achète un cheval de trait à l'éleveur de la ville (l'argent va à l'éleveur). */
    private boolean buyHorse(ServerLevel level, Company c, Site home, NpcRecord owner) {
        Breeders.Offer o = Breeders.find(level, home.hall, k -> k == Breeders.Kind.HORSE, owner.coins());
        if (o == null) return false;
        CompoundTag t = Breeders.buyTag(level, o, owner.id(), price -> {
            if (owner.coins() < price) return false;
            owner.addCoins(-price);
            return true;
        });
        if (t == null) return false;
        c.horseTag = t;
        setDirty();
        return true;
    }

    /** Le cheval de la compagnie est mort : il faudra en racheter un. */
    public static void horseDied(ServerLevel level, UUID id) {
        Coaches d = get(level);
        for (Company c : d.companies) {
            if (!id.equals(c.horse)) continue;
            c.horse = null;
            c.horseTag = null;
            LIVE.remove(id);
            d.setDirty();
            return;
        }
    }

    /** Le patron engage un cocher parmi les habitants libres (le plus éloquent : il parle aux voyageurs). */
    private void hireDriver(ServerLevel level, Company c, Site home, NpcRecord owner) {
        long now = level.getGameTime();
        NpcRecord best = null;
        for (NpcRecord r : fr.colonie.ai.WorkSite.members(level, home.hall)) {
            if (r.id().equals(owner.id()) || !Wanderers.free(r, now)) continue;
            if (best == null || r.skills().level(fr.colonie.skills.Skill.PERSUASION) > best.skills().level(fr.colonie.skills.Skill.PERSUASION)) best = r;
        }
        if (best == null) return;
        best.setRole(NpcRole.COACHMAN);
        best.setJob(null);
        if (level.getEntity(best.id()) instanceof ColonistEntity body) body.refreshName();
        c.coachman = best.id();
        setDirty();
    }

    /** La voiture de la compagnie attend près de l'hôtel de ville, attelée, le cocher sur son siège. */
    private void spawn(ServerLevel level, Company c, Site home, NpcRecord driver) {
        BlockPos at = Wanderers.homeSpot(level, home.hall, Math.max(16, home.radius() / 2));
        if (at == null) return;
        // son cheval, sorti de la remise ; une ville sans éleveur prête encore un cheval (comme avant)
        AbstractHorse horse = null;
        if (c.horseTag != null) {
            CompoundTag ht = c.horseTag.copy();
            if (ht.hasUUID("UUID") && level.getEntity(ht.getUUID("UUID")) != null) ht.putUUID("UUID", UUID.randomUUID());
            Entity loaded = EntityType.loadEntityRecursive(ht, level, e -> e);
            if (loaded instanceof AbstractHorse h) horse = h;
        } else horse = EntityType.HORSE.create(level);
        CartEntity cart = Reg.CART_ENTITY.get().create(level);
        if (horse == null || cart == null) return;
        horse.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        horse.setTamed(true);
        horse.addTag("colonie.company");
        horse.setCustomName(Component.translatable("entity.colonie.company_horse", home.name));
        cart.setKind(CartEntity.COACH);
        cart.moveTo(at.getX() + 0.5, at.getY(), at.getZ() - 2.3, 0f, 0f);
        cart.hitch(horse);
        cart.setCompany(c.id);
        cart.addTag("colonie.company");
        cart.setCustomName(Component.translatable("entity.colonie.company_coach", home.name));
        LIVE.add(horse.getUUID());
        LIVE.add(cart.getUUID());
        if (!level.addFreshEntity(horse) || !level.addFreshEntity(cart)) {
            horse.discard();
            cart.discard();
            LIVE.remove(horse.getUUID());
            LIVE.remove(cart.getUUID());
            return;
        }
        ColonistEntity body = Wanderers.body(level, driver.id());
        if (body != null) body.vanish(); // il quitte la rue pour son siège
        driver.setCaravan(ON_DUTY);
        cart.setCoachman(driver.id());
        c.cart = cart.getUUID();
        c.horse = horse.getUUID();
        c.idle = 0;
    }

    /** La voiture quitte le monde (rentrée à la remise) ; le cocher reprend sa vie en ville. */
    private void despawn(ServerLevel level, Company c, @Nullable NpcRecord driver) {
        for (UUID u : new UUID[]{c.cart, c.horse}) {
            if (u == null) continue;
            Entity e = level.getEntity(u);
            if (e != null && u.equals(c.horse) && c.horseTag != null && e.isAlive()) {
                // le cheval rentre à la remise, tel qu'il est
                e.ejectPassengers();
                CompoundTag t = new CompoundTag();
                if (e.save(t)) c.horseTag = t;
            }
            if (e != null) {
                e.ejectPassengers();
                e.discard();
            }
            LIVE.remove(u);
        }
        c.cart = null;
        c.horse = null;
        if (driver != null && driver.caravan() == ON_DUTY) {
            ColonistEntity body = Wanderers.body(level, driver.id());
            BlockPos from = body != null ? body.blockPosition() : driver.hall();
            if (body != null) body.vanish();
            driver.setCaravan(0);
            Caravans.walkHome(level, driver, from);
        }
    }

    /** Le patron est mort : la compagnie ferme, le carrosse revient au grenier, le cocher redevient un habitant. */
    private void close(ServerLevel level, Company c, @Nullable Site home) {
        NpcRecord driver = c.coachman == null ? null : NpcRegistry.get(level.getServer()).find(c.coachman);
        despawn(level, c, driver);
        if (driver != null && driver.role() == NpcRole.COACHMAN) driver.setRole(NpcRole.NONE);
        // le cheval retourne à l'éleveur de la ville (ou il est lâché en ville) : il ne disparaît pas
        if (c.horseTag != null && home != null) Breeders.giveBack(level, home.hall, c.horseTag);
        c.horseTag = null;
        if (!c.coach.isEmpty() && home != null && home.hall != null && level.getBlockEntity(home.hall) instanceof TownHallBlockEntity hall) {
            ItemStack rest = Economy.insert(hall, c.coach);
            if (!rest.isEmpty()) net.minecraft.world.level.block.Block.popResource(level, home.hall.above(), rest);
        }
        companies.remove(c);
        setDirty();
    }

    /** Une voiture a été démontée : si c'était celle d'une compagnie, elle n'a plus de carrosse (il est tombé en objet). */
    static void cartBroken(ServerLevel level, CartEntity cart) {
        if (cart.company() == 0) return;
        Coaches d = get(level);
        Company c = d.byId(cart.company());
        if (c == null || !cart.getUUID().equals(c.cart)) return;
        c.coach = ItemStack.EMPTY;
        LIVE.remove(cart.getUUID());
        c.cart = null;
        d.setDirty();
    }

    // ================================================================ le voyage

    /** Le prix d'une place (en émeraudes) dans la voiture d'une compagnie. */
    static int fare(BlockPos from, Site to) {
        return Math.max(2, (int) (Math.sqrt(to.center.distSqr(from)) / 120) + 1);
    }

    /**
     * En route : le carrosse, son cheval et ses voyageurs quittent le monde ici et réapparaissent à l'arrivée, le
     * cocher sur son siège (le temps de charger le terrain).
     */
    private void travel(ServerLevel level, CartEntity cart, Site to) {
        BlockPos spot = NpcActions.safeSpot(level, to.center);
        List<UUID> riders = new ArrayList<>();
        List<ServerPlayer> players = new ArrayList<>();
        for (Entity e : new ArrayList<>(cart.getPassengers())) {
            if (e instanceof ServerPlayer sp) {
                riders.add(sp.getUUID());
                players.add(sp);
            }
        }
        cart.ejectPassengers();
        if (cart.coachman() != null) {
            ColonistEntity body = Wanderers.body(level, cart.coachman());
            if (body != null) body.vanish(); // il réapparaîtra sur son siège à l'arrivée
        }
        CompoundTag horseTag = null;
        Entity horse = cart.puller() == null ? null : level.getEntity(cart.puller());
        if (horse != null) {
            horse.ejectPassengers();
            horseTag = new CompoundTag();
            if (!horse.save(horseTag)) horseTag = null;
            horse.discard();
        }
        CompoundTag cartTag = new CompoundTag();
        cart.save(cartTag);
        cart.discard();
        for (ServerPlayer p : players) {
            fr.colonie.player.Justice.breakPilgrimage(p, "msg.colonie.pilgrim_cart");
            p.teleportTo(level, spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, p.getYRot(), p.getXRot());
            p.sendSystemMessage(Component.translatable("coach.colonie.arrived", to.name).withStyle(ChatFormatting.YELLOW));
        }
        arrivals.add(new Arrival(cartTag, horseTag, riders, spot, level.getGameTime()));
        level.playSound(null, spot, SoundEvents.HORSE_GALLOP, SoundSource.NEUTRAL, 1f, 1f);
    }

    private void arrivals(ServerLevel level) {
        if (arrivals.isEmpty()) return;
        long now = level.getGameTime();
        arrivals.removeIf(a -> {
            if (!level.isPositionEntityTicking(a.at()) && now - a.since() < 400) return false;
            Entity horse = null;
            if (a.horse() != null) {
                horse = EntityType.loadEntityRecursive(a.horse(), level, e -> {
                    e.moveTo(a.at().getX() + 0.5, a.at().getY(), a.at().getZ() + 2.5, 0f, 0f);
                    return e;
                });
                if (horse != null) level.addFreshEntity(horse);
            }
            Entity cart = EntityType.loadEntityRecursive(a.cart(), level, e -> {
                e.moveTo(a.at().getX() + 0.5, a.at().getY(), a.at().getZ() + 0.5, 0f, 0f);
                return e;
            });
            if (cart == null) return true;
            level.addFreshEntity(cart);
            for (UUID u : a.riders()) {
                ServerPlayer p = level.getServer().getPlayerList().getPlayer(u);
                if (p != null && p.level() == level && p.distanceToSqr(cart) < 32 * 32) p.startRiding(cart, true);
            }
            if (cart instanceof CartEntity w && w.company() != 0) {
                Company c = byId(w.company());
                if (c != null) {
                    c.cart = w.getUUID();
                    c.horse = horse == null ? null : horse.getUUID();
                    c.idle = 0;
                }
            }
            return true;
        });
    }

    // ================================================================ dans la fiche du PNJ

    public static List<QuestOffer> actions(ServerPlayer p, ColonistEntity npc) {
        List<QuestOffer> out = new ArrayList<>();
        ServerLevel level = p.serverLevel();
        NpcRecord r = npc.record();
        long now = level.getGameTime();
        Coaches d = get(level);
        if (r.role() == NpcRole.COACHMAN) {
            CartEntity cart = seat(npc);
            Contract k = d.contracts.get(r.id());
            boolean mine = k != null && k.employer().equals(p.getUUID());
            Company company = cart == null || cart.company() == 0 ? null : d.byId(cart.company());
            if (cart != null && (mine || company != null)) {
                WorldPlan plan = WorldPlan.get(level);
                PlayerProfile prof = PlayerData.get(p);
                Site here = plan.byHall(r.hall());
                List<Site> dest = new ArrayList<>();
                for (Site s : plan.sites()) {
                    if (!s.kind.populated || !prof.discovered().contains(s.id)) continue;
                    if (s.center.distSqr(npc.blockPosition()) < 150 * 150) continue; // on y est déjà
                    dest.add(s);
                }
                dest.sort(Comparator.comparingDouble(s -> s.center.distSqr(npc.blockPosition())));
                for (Site s : dest.subList(0, Math.min(6, dest.size()))) {
                    int dist = (int) Math.sqrt(s.center.distSqr(npc.blockPosition()));
                    out.add(company != null
                            ? action("coach_go:" + s.id, Component.translatable("action.colonie.coach_fare", s.name, fare(npc.blockPosition(), s)),
                                    Component.translatable("action.colonie.coach_go.tip", dist))
                            : action("coach_go:" + s.id, Component.translatable("action.colonie.coach_go", s.name),
                                    Component.translatable("action.colonie.coach_go.tip", dist)));
                }
                if (dest.isEmpty()) out.add(action("none", Component.translatable("action.colonie.coach_nowhere"),
                        Component.translatable("action.colonie.coach_nowhere.tip")));
                if (here == null && company == null && dest.isEmpty()) out.clear();
            }
            if (mine) {
                long day = level.getDayTime() / 24000L;
                out.add(action("coach_renew", Component.translatable("action.colonie.coach_renew", WAGE * WEEK),
                        Component.translatable("action.colonie.coach_renew.tip", Math.max(0, k.paidUntil() - day))));
                out.add(action("coach_dismiss", Component.translatable("action.colonie.coach_dismiss"),
                        Component.translatable("action.colonie.coach_dismiss.tip")));
            }
            return out;
        }
        // un habitant libre : le joueur qui a un carrosse sans cocher, tout près, peut l'engager
        if (Wanderers.free(r, now) && ownCoach(p) != null) {
            out.add(action("coach_hire", Component.translatable("action.colonie.coach_hire", WAGE * WEEK),
                    Component.translatable("action.colonie.coach_hire.tip", WAGE, WEEK)));
        }
        return out;
    }

    private static QuestOffer action(String id, Component title, Component tip) {
        return new QuestOffer(NpcActions.PREFIX + id, title, tip, QuestOffer.ACTION);
    }

    /** Une action de la fiche ; vrai si elle était pour nous. */
    public static boolean handle(ServerPlayer p, ColonistEntity npc, String a) {
        if (!a.startsWith("coach_")) return false;
        ServerLevel level = p.serverLevel();
        Coaches d = get(level);
        NpcRecord r = npc.record();
        long day = level.getDayTime() / 24000L;
        switch (a) {
            case "coach_hire" -> {
                CartEntity cart = ownCoach(p);
                if (cart == null || !Wanderers.free(r, level.getGameTime())) return true;
                if (!Commerce.pay(p, WAGE * WEEK * 10L)) return true;
                r.addCoins(WAGE * WEEK * 10L); // ses gages, d'avance
                r.setRole(NpcRole.COACHMAN);
                r.setJob(null);
                r.setCaravan(ON_DUTY);
                d.contracts.put(r.id(), new Contract(r.id(), p.getUUID(), day + WEEK));
                cart.setCoachman(r.id());
                npc.refreshName();
                npc.startRiding(cart, true);
                p.sendSystemMessage(Component.translatable("coach.colonie.hired", r.fullName(), WEEK).withStyle(ChatFormatting.GREEN));
                d.setDirty();
            }
            case "coach_renew" -> {
                Contract k = d.contracts.get(r.id());
                if (k == null || !k.employer().equals(p.getUUID()) || !Commerce.pay(p, WAGE * WEEK * 10L)) return true;
                r.addCoins(WAGE * WEEK * 10L);
                d.contracts.put(r.id(), new Contract(r.id(), p.getUUID(), Math.max(day, k.paidUntil()) + WEEK));
                p.sendSystemMessage(Component.translatable("coach.colonie.renewed", r.fullName(), WEEK).withStyle(ChatFormatting.GREEN));
                d.setDirty();
            }
            case "coach_dismiss" -> {
                Contract k = d.contracts.get(r.id());
                if (k == null || !k.employer().equals(p.getUUID())) return true;
                d.contracts.remove(r.id());
                CartEntity cart = seat(npc);
                if (cart != null) cart.setCoachman(null);
                release(level, r);
                p.sendSystemMessage(Component.translatable("coach.colonie.dismissed", r.fullName()).withStyle(ChatFormatting.GRAY));
                d.setDirty();
            }
            default -> {
                if (!a.startsWith("coach_go:") || r.role() != NpcRole.COACHMAN) return true;
                CartEntity cart = seat(npc);
                if (cart == null) return true;
                if (p.getVehicle() != cart) {
                    p.sendSystemMessage(Component.translatable("coach.colonie.board_first").withStyle(ChatFormatting.YELLOW));
                    return true;
                }
                Site s;
                try {
                    s = WorldPlan.get(level).byId(Integer.parseInt(a.substring("coach_go:".length())));
                } catch (NumberFormatException e) {
                    return true;
                }
                if (s == null || !PlayerData.get(p).discovered().contains(s.id)) return true;
                Contract k = d.contracts.get(r.id());
                boolean mine = k != null && k.employer().equals(p.getUUID());
                Company company = cart.company() == 0 ? null : d.byId(cart.company());
                if (!mine && company == null) return true;
                if (company != null) {
                    // la place est payée : l'essentiel au patron, une part au cocher
                    int fare = fare(npc.blockPosition(), s);
                    if (!Commerce.pay(p, fare * 10L)) return true;
                    long coins = fare * 10L, share = coins * 3 / 10;
                    r.addCoins(share);
                    NpcRecord owner = NpcRegistry.get(level.getServer()).find(company.owner);
                    if (owner != null) owner.addCoins(coins - share);
                    else r.addCoins(coins - share);
                }
                d.travel(level, cart, s);
                d.setDirty();
            }
        }
        return true;
    }

    // ================================================================ sauvegarde

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag k = new ListTag();
        for (Contract c : contracts.values()) {
            CompoundTag t = new CompoundTag();
            t.putUUID("coachman", c.coachman());
            t.putUUID("employer", c.employer());
            t.putLong("until", c.paidUntil());
            k.add(t);
        }
        tag.put("contracts", k);
        ListTag l = new ListTag();
        for (Company c : companies) l.add(c.save(registries));
        tag.put("companies", l);
        tag.putInt("next", nextId);
        return tag;
    }

    public static Coaches load(CompoundTag tag, HolderLookup.Provider registries) {
        Coaches d = new Coaches();
        for (Tag raw : tag.getList("contracts", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            d.contracts.put(t.getUUID("coachman"), new Contract(t.getUUID("coachman"), t.getUUID("employer"), t.getLong("until")));
        }
        for (Tag raw : tag.getList("companies", Tag.TAG_COMPOUND)) d.companies.add(Company.load((CompoundTag) raw, registries));
        d.nextId = Math.max(1, tag.getInt("next"));
        return d;
    }
}
