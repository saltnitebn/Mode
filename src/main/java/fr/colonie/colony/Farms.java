package fr.colonie.colony;

import fr.colonie.build.Blueprint;
import fr.colonie.construction.BuildingType;
import fr.colonie.construction.ConstructionService;
import fr.colonie.construction.Guild;
import fr.colonie.construction.ProjectOrder;
import fr.colonie.construction.Repairs;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.population.Households;
import fr.colonie.social.Bank;
import fr.colonie.time.ColonieCalendar;
import fr.colonie.world.Farmsteads;
import fr.colonie.world.Site;
import fr.colonie.world.SiteKind;
import fr.colonie.world.WorldPlan;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

/**
 * La terre et ceux qui la cultivent, dans les villes de PNJ. Un fermier sans terre en achète une au maire (il emprunte
 * s'il le faut, voir {@link Bank#finance}) ; dans un village, elle est donnée. Les bâtisseurs y élèvent sa
 * ferme, payés par le trésor, puis il y emménage avec les siens. À sa mort elle passe à ceux qui y vivent ; vide, le
 * maire la revend.
 */
public final class Farms {
    private Farms() {}

    /** Prix d'un terrain, là où il s'achète (les villages le donnent). */
    public static final long PRICE = 60;
    /** Au plus autant de fermes autour d'une ville. */
    private static final int MOST = 10;
    /** Ce que le trésor garde après avoir payé un chantier. */
    private static final long TOWN_KEEPS = 40;

    static long price(ServerLevel level, ColonyData.Colony c) {
        Site s = WorldPlan.get(level).byId(c.siteId);
        return s != null && (s.kind == SiteKind.VILLE || s.kind == SiteKind.BOURG) ? PRICE : 0;
    }

    /** Une fois par jour, dans une ville de PNJ chargée. */
    static void daily(ServerLevel level, ColonyData.Colony c, List<NpcRecord> people) {
        for (Farm f : c.farms) if (f.order == 0) inherit(level, c, f, people);
        for (NpcRecord r : people) if (r.job() == JobType.FARMER) lendSeeds(level, c, r, people);
        boolean busy = false, farm = false;
        for (ProjectOrder o : c.guild) {
            if (!o.status.active()) continue;
            busy = true;
            farm |= o.type == BuildingType.FARMSTEAD;
        }
        if (busy) Repairs.appointBuilder(level, c); // le bâtisseur est mort ou parti : le chantier ne reste pas en plan
        if (farm) return; // une à la fois
        for (NpcRecord r : people) if (landless(level, c, r) && settle(level, c, r)) return;
    }

    /** La ferme debout de ce fermier, dont personne d'autre n'est propriétaire. */
    private static void inherit(ServerLevel level, ColonyData.Colony c, Farm f, List<NpcRecord> people) {
        long now = ColonieCalendar.get(level.getServer()).totalTicks();
        NpcRecord owner = null, heir = null;
        for (NpcRecord r : people) {
            if (r.id().equals(f.owner)) owner = r;
            if (r.house() == null || !f.contains(r.house(), 0) || r.stage(now) == NpcRecord.LifeStage.ENFANT) continue;
            if (heir == null || heir.job() != JobType.FARMER && r.job() == JobType.FARMER) heir = r;
        }
        if (owner != null && heir != null && owner.house() != null && f.contains(owner.house(), 0)) return;
        if (owner != null && heir == null) {
            if (owner.job() == JobType.FARMER) {
                moveIn(level, c, f, owner); // sa maison est prête, il n'y habite pas encore
                return;
            }
            heir = null; // il a changé de métier et de toit : la terre revient à la ville
        }
        UUID id = heir == null ? null : heir.id();
        if (java.util.Objects.equals(id, f.owner)) return;
        f.owner = id;
        ColonyData.get(level).markDirty();
    }

    private static boolean landless(ServerLevel level, ColonyData.Colony c, NpcRecord r) {
        if (r.job() != JobType.FARMER || r.caravan() != 0 || r.clan() != 0 || r.retired() || r.companion() != null) return false;
        if (r.stage(ColonieCalendar.get(level.getServer()).totalTicks()) == NpcRecord.LifeStage.ENFANT) return false;
        for (Farm f : c.farms) if (r.id().equals(f.owner)) return false;
        return Farm.of(r) == null && level.getEntity(r.id()) instanceof ColonistEntity;
    }

    /** Il reprend une ferme vide, ou achète un terrain et y fait bâtir. Vrai si l'affaire est faite. */
    private static boolean settle(ServerLevel level, ColonyData.Colony c, NpcRecord r) {
        long price = price(level, c);
        for (Farm f : c.farms) {
            if (f.order != 0 || f.owner != null || !level.isLoaded(f.origin)) continue;
            if (!pay(level, c, r, price)) return false;
            f.owner = r.id();
            moveIn(level, c, f, r);
            tell(level, c, "farm_taken", r.fullName(), ColonyData.displayName(c), price);
            return true;
        }
        NpcRecord chief = Guild.chief(level, c);
        if (chief == null || c.farms.size() >= MOST) return false;
        long seed = Guild.seedFor(c, BuildingType.FARMSTEAD, null);
        Blueprint bp = ConstructionService.blueprint(level, c, BuildingType.FARMSTEAD, null, seed, 1);
        // le trésor prête parfois le prix de la terre, mais il le retrouve aussitôt, avec les pièces du fermier en plus
        if (bp == null || c.treasury + Math.min(price, r.coins()) < Guild.cost(bp, 1) + TOWN_KEEPS) return false;
        ConstructionService.Placed at = Farmsteads.plot(level, c);
        if (at == null || !pay(level, c, r, price)) return false;
        ProjectOrder o = Guild.order(level, c, BuildingType.FARMSTEAD, null, 1, Guild.sponsorOf(chief), chief.id(), chief.fullName(), r.id());
        if (o == null) { // la file est pleine : on lui rend son argent
            c.treasury -= price;
            r.addCoins(price);
            return false;
        }
        o.pos = at.origin();
        o.rotation = at.rotation();
        Farm f = new Farm(at.origin(), at.rotation(), Farm.mix(level.random));
        f.owner = r.id();
        f.order = o.id;
        f.paid = price;
        ColonyData.get(level).addFarm(c, f);
        Repairs.appointBuilder(level, c);
        tell(level, c, price > 0 ? "farm_bought" : "farm_given", r.fullName(), ColonyData.displayName(c), price);
        return true;
    }

    private static boolean pay(ServerLevel level, ColonyData.Colony c, NpcRecord r, long price) {
        if (price <= 0) return true;
        if (!Bank.finance(level, c, r, Bank.Purpose.LAND, price)) return false;
        r.addCoins(-price);
        c.treasury += price;
        ColonyData.get(level).markDirty();
        return true;
    }

    /** Il prend l'appentis (son poste et son rangement), et sa famille s'installe dans la chaumière. */
    private static void moveIn(ServerLevel level, ColonyData.Colony c, Farm f, NpcRecord r) {
        if (!level.isLoaded(f.origin) || !(level.getEntity(r.id()) instanceof ColonistEntity e)) return;
        BlockPos bed = null;
        ColonyData data = ColonyData.get(level);
        for (int x = 1; x < Farm.W - 1 && bed == null; x++) {
            for (int z = 1; z < 9 && bed == null; z++) {
                BlockPos p = f.world(x, 1, z);
                if (level.getBlockState(p).getBlock() instanceof net.minecraft.world.level.block.BedBlock) bed = p;
            }
        }
        if (bed == null || !Households.moveTo(level, c.hall, r, bed)) return;
        for (BlockPos h : data.hutsOf(c.hall)) {
            ColonyData.Hut hut = data.hut(h);
            if (!f.contains(h, 0) || hut == null || hut.worker != null && !hut.worker.equals(r.id())) continue;
            if (r.hut() != null && !r.hut().equals(h)) data.release(r.hut(), r.id());
            data.claim(h, r.id());
            r.setHut(h);
            r.setWorkplace(h);
        }
        e.brain().memory().clear();
        TownLife.forget(r.id());
        data.markDirty();
    }

    /** Le chantier est fini : la ferme est à lui (ou, dans la colonie d'un joueur, au premier fermier qui la prend). */
    public static void built(ServerLevel level, ColonyData.Colony c, ProjectOrder o) {
        if (o.type != BuildingType.FARMSTEAD || o.pos == null) return;
        Farm f = null;
        for (Farm q : c.farms) if (q.origin.equals(o.pos)) f = q;
        if (f == null) {
            f = new Farm(o.pos, o.rotation, Farm.mix(level.random));
            ColonyData.get(level).addFarm(c, f);
        }
        f.order = 0;
        ColonyData.get(level).markDirty();
        NpcRecord r = f.owner == null ? null : NpcRegistry.get(level.getServer()).find(f.owner);
        if (r == null || r.status() != NpcRecord.Status.VIVANT) {
            f.owner = null;
            return;
        }
        moveIn(level, c, f, r);
        lendSeeds(level, c, r, fr.colonie.ai.WorkSite.members(level, c.hall));
        tell(level, c, "farm_ready", r.fullName(), ColonyData.displayName(c), f.paid);
    }

    /** De quoi semer une parcelle, et ce qu'un paysan garde toujours pour lui. */
    private static final int SOWING = 24, SEEDS_KEPT = 32;

    /**
     * Un paysan sans semences (terre toute neuve, mauvaise passe) en reçoit de l'hôtel de ville, puis des autres
     * paysans qui en ont trop. Rien n'est créé : ce que l'un reçoit, un autre l'avait.
     */
    private static void lendSeeds(ServerLevel level, ColonyData.Colony c, NpcRecord r, List<NpcRecord> people) {
        if (!(level.getEntity(r.id()) instanceof ColonistEntity e)) return;
        Farm f = Farm.of(r);
        java.util.Map<Item, Integer> need = new java.util.LinkedHashMap<>();
        if (f == null) {
            need.put(Items.WHEAT_SEEDS, SOWING); // sur son bout de pré, en attendant
        } else {
            for (BlockPos cell : f.cells()) { // seulement les cases nues
                if (level.isLoaded(cell) && level.getBlockState(cell).isAir()) need.merge(f.seed(cell), 1, Integer::sum);
            }
        }
        net.minecraft.world.Container hall = fr.colonie.ai.WorkSite.container(level, c.hall);
        for (var n : need.entrySet()) {
            int miss = n.getValue() - e.count(s -> s.is(n.getKey()));
            if (hall != null) {
                for (ItemStack got; miss > 0 && !(got = Economy.take(hall, s -> s.is(n.getKey()), miss)).isEmpty(); miss -= got.getCount()) e.storeItem(got.copy());
            }
            for (NpcRecord o : people) {
                if (miss <= 0) break;
                if (o == r || o.job() != JobType.FARMER || !(level.getEntity(o.id()) instanceof ColonistEntity giver)) continue;
                int give = Math.min(miss, giver.count(s -> s.is(n.getKey())) - SEEDS_KEPT);
                if (give <= 0) continue;
                give = giver.remove(s -> s.is(n.getKey()), give);
                e.storeItem(new ItemStack(n.getKey(), give));
                miss -= give;
            }
        }
    }

    /** Commande annulée : le terrain redevient libre, et le prix en est rendu. */
    public static void cancelled(ServerLevel level, ColonyData.Colony c, ProjectOrder o) {
        for (Farm f : List.copyOf(c.farms)) {
            if (f.order != o.id) continue;
            NpcRecord r = f.owner == null ? null : NpcRegistry.get(level.getServer()).find(f.owner);
            if (r != null && r.status() == NpcRecord.Status.VIVANT) {
                long back = Math.min(f.paid, c.treasury);
                c.treasury -= back;
                r.addCoins(back);
            }
            c.farms.remove(f);
        }
    }

    /** Commande d'administration : l'achat d'un terrain sans attendre le lendemain. */
    @Nullable
    public static String test(ServerLevel level, ColonyData.Colony c) {
        StringBuilder out = new StringBuilder();
        List<NpcRecord> people = fr.colonie.ai.WorkSite.members(level, c.hall);
        daily(level, c, people);
        for (Farm f : c.farms) {
            NpcRecord r = f.owner == null ? null : NpcRegistry.get(level.getServer()).find(f.owner);
            int living = 0;
            for (NpcRecord p : people) if (p.house() != null && f.contains(p.house(), 0)) living++;
            out.append(f.order == 0 ? "ferme " : "chantier ").append(f.origin.toShortString()).append(" : ")
                    .append(r == null ? "à vendre" : r.fullName()).append(", ").append(living).append(" habitants, à ")
                    .append((int) Math.sqrt(f.post().distSqr(c.hall))).append(" blocs\n");
        }
        for (NpcRecord r : people) if (landless(level, c, r)) out.append("sans terre : ").append(r.fullName()).append(" (").append(r.coins()).append(" pièces)\n");
        Blueprint bp = ConstructionService.blueprint(level, c, BuildingType.FARMSTEAD, null, 0, 1);
        return out.append("trésor ").append(c.treasury).append(", chantier d'une ferme ").append(bp == null ? 0 : Guild.cost(bp, 1)).toString();
    }

    private static void tell(ServerLevel level, ColonyData.Colony c, String key, Object... args) {
        Guild.announce(level, c, Component.translatable("town.colonie." + key, args).withStyle(ChatFormatting.GOLD));
    }
}
