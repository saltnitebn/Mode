package fr.colonie.population;

import fr.colonie.ColonieMod;
import fr.colonie.ai.WorkSite;
import fr.colonie.ai.WorkTable;
import fr.colonie.build.Placer;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.colony.JobType;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRole;
import fr.colonie.time.ColonieCalendar;
import fr.colonie.social.Trades;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Une vie avant : quand une ville de PNJ est peuplée à la génération du monde, ses habitants n'arrivent pas
 * les mains vides. Ils vivent là depuis des années : le bûcheron a sa hache (usée), du bois coupé et des
 * pousses ; le boulanger (cuisinier) a son four, son coffre, de la farine et du pain ; le marchand a son
 * échoppe déjà garnie de ce que les artisans du coin lui ont vendu ; chacun a une bourse selon son rang et ses
 * années de métier, du savoir-faire selon son âge, un garde-manger chez lui, des voisins, des collègues,
 * des cousins.
 *
 * <p>C'est la <b>dot de départ du monde</b> : le seul moment où des objets et de l'argent apparaissent sans
 * trace, parce qu'ils sont le fruit de la vie passée (avant que le joueur n'arrive). Tout est réglé ici, en une
 * fois, et compté dans le journal ; ensuite, plus rien ne naît de rien : tout s'use, se mange, s'achète et se
 * revend. Les quantités suivent la taille réelle de la ville (nombre d'habitants, de fermiers…), pas un forfait.
 */
public final class Backstory {
    private Backstory() {
    }

    /** Ce qui a été donné à une ville (pour le journal). */
    private static final class Ledger {
        int people, items;
        long coins, debts;
    }

    /**
     * Donne leur passé aux habitants d'une ville tout juste peuplée : métier exercé depuis des années,
     * atelier pris, outils, stocks, bourse, foyer approvisionné, liens. À appeler une seule fois, à la fin du
     * peuplement (les habitants sont dans le monde, les blocs posés). L'histoire de la ville (mariages, enfants,
     * morts, tombes, brouilles, bâtiments datés) est rejouée en même temps, voir {@link Chronicle}. Renvoie le
     * nombre d'enfants nés avant le jour 1 (des bouches de plus pour le grenier).
     */
    public static int settle(ServerLevel level, BlockPos hall, fr.colonie.world.SiteKind kind, RandomSource random,
                             List<Placer.Placed> placed, List<ColonistEntity> born) {
        long now = ColonieCalendar.get(level.getServer()).totalTicks();
        ColonyData data = ColonyData.get(level);
        List<ColonistEntity> people = new ArrayList<>();
        AABB box = new AABB(hall).inflate(192, 96, 192);
        Set<java.util.UUID> seen = new HashSet<>();
        // ceux que le peuplement vient de créer (même dans un chunk dont les entités ne sont pas encore visibles),
        // puis ceux qui étaient déjà là
        for (ColonistEntity e : born) {
            if (e.isAlive() && hall.equals(e.getTownHall()) && e.record().caravan() == 0 && seen.add(e.getUUID())) people.add(e);
        }
        for (ColonistEntity e : level.getEntitiesOfClass(ColonistEntity.class, box)) {
            if (hall.equals(e.getTownHall()) && e.record().caravan() == 0 && seen.add(e.getUUID())) people.add(e);
        }
        if (people.isEmpty()) return 0;
        // 0. les années d'avant : les couples mariés ont eu leurs enfants
        Chronicle chronicle = new Chronicle(level, hall, now, random);
        people.addAll(chronicle.births(people));
        Ledger ledger = new Ledger();
        ledger.people = people.size();

        // 1. un foyer pour chacun (la maison de famille, le refuge, le dortoir), comme le ferait la minute suivante
        for (ColonistEntity e : people) {
            try {
                Households.settle(level, hall, e);
            } catch (RuntimeException ex) {
                ColonieMod.LOGGER.debug("Foyer de {} pas encore trouvé : {}", e.record().fullName(), ex.toString());
            }
        }
        Set<BlockPos> pantries = new HashSet<>();
        for (ColonistEntity e : people) if (e.record().house() != null) pantries.add(e.record().house());

        // 2. le métier : savoir-faire, atelier, outils, stock, bourse
        Set<BlockPos> taken = new HashSet<>(pantries);
        for (ColonistEntity e : people) {
            NpcRecord r = e.record();
            int years = r.years(now);
            int seniority = Math.max(0, years - 16); // apprenti vers 14-16 ans
            JobType job = r.job();
            if (job != null && r.stage(now) != NpcRecord.LifeStage.ENFANT) {
                skill(r, job, seniority, random);
                workshop(level, data, hall, e, taken);
                ledger.items += kit(e, job, r, random);
            }
            ledger.coins += purse(r, seniority, random);
        }
        // une fois toutes les échoppes ouvertes : chacune sa spécialité, et son stock
        List<NpcRecord> shops = new ArrayList<>();
        for (ColonistEntity e : people) if (Trades.shopkeeper(e.record())) shops.add(e.record());
        Map<java.util.UUID, Set<Trades.Goods>> share = Trades.share(level, shops);
        for (ColonistEntity e : people) {
            if (e.record().job() != null && e.record().stage(now) != NpcRecord.LifeStage.ENFANT) {
                ledger.items += stock(level, e, e.record().job(), random, shops, share);
            }
        }

        // 3. le garde-manger de chaque foyer : ce qui reste de la dernière récolte et du dernier marché
        for (BlockPos chest : pantries) ledger.items += pantry(level, hall, chest, random);

        // 4. une vie ensemble : les rivaux d'abord (ils ne seront pas amis), puis voisins, collègues, cousins,
        // le marchand que tout le monde connaît, et un ou deux vrais amis chacun
        rivals(people, now, random);
        links(people, random);
        friends(people, now, random);

        // 5. les ardoises : des outils pris à crédit, une note à la taverne, des semences avancées
        ledger.debts = debts(people, now, random);

        // 5 bis. les apprentis déjà à l'atelier (après les liens : le maître choisit qui il aime bien)
        List<NpcRecord> records = new ArrayList<>();
        for (ColonistEntity e : people) records.add(e.record());
        int pupils = Apprenticeship.seed(level, records, random);

        // 6. ce que la ville pense des inconnus, selon son passé
        ColonyData.Colony c = data.colony(hall);
        if (c != null) c.welcome = welcome(kind, random);

        // 7. le reste de l'histoire : familles, deuils et tombes, héritages, rancunes, chronique de la ville
        chronicle.past(people, placed);

        data.markDirty();
        ColonieMod.LOGGER.info("Vie passée de la ville en {} : {} habitants (dont {} enfants), {} objets et {} pièces hérités du passé, {} pièces de dettes, {} rivaux, {} apprentis, {} tombes d'anciens",
                hall.toShortString(), ledger.people, chronicle.kids, ledger.items, ledger.coins, ledger.debts,
                people.stream().filter(p -> p.record().rival() != null).count(), pupils, chronicle.graves);
        return chronicle.kids;
    }

    // ================= savoir-faire =================

    /** Des années de métier se voient : un bûcheron de 50 ans abat mieux qu'un apprenti. */
    private static void skill(NpcRecord r, JobType job, int seniority, RandomSource random) {
        int level = Math.min(55, 4 + seniority + random.nextInt(6));
        if (r.skills().level(job.skill()) < level) r.skills().setLevel(job.skill(), level);
        // ce qu'on fait toute la journée reste ce qu'on sait le mieux faire : un fermier ne forge pas mieux qu'il ne
        // cultive. Les autres savoirs (tirés au hasard à la naissance) restent sous celui du métier.
        int mine = r.skills().level(job.skill());
        int ceiling = Math.max(1, mine - 3);
        for (fr.colonie.skills.Skill other : fr.colonie.skills.Skill.values()) {
            if (other == job.skill() || r.skills().level(other) <= ceiling) continue;
            r.skills().setLevel(other, Math.max(1, ceiling - random.nextInt(Math.max(1, ceiling / 3))));
        }
    }

    // ================= atelier =================

    /**
     * Il travaille là depuis longtemps : il prend son atelier, et le coffre, l'établi et le four qui s'y trouvent
     * sont les siens. Un métier à échoppe (marchand, forgeron, cuisinier, artisan, guérisseur) a toujours un coffre
     * à son poste : s'il n'y en a pas, il en a un depuis longtemps (posé près de son poste).
     */
    private static void workshop(ServerLevel level, ColonyData data, BlockPos hall, ColonistEntity e, Set<BlockPos> taken) {
        NpcRecord r = e.record();
        JobType job = r.job();
        if (r.hut() == null) {
            BlockPos free = data.findFreeHut(level, hall, e.blockPosition(), job);
            if (free != null && free.distSqr(e.blockPosition()) < 16 * 16 && data.claim(free, e.getUUID())) {
                r.setHut(free);
                r.setWorkplace(free);
            }
        }
        boolean shop = job == JobType.MERCHANT || job == JobType.SMITH || job == JobType.COOK
                || job == JobType.ARTISAN || job == JobType.HEALER || job == JobType.BUILDER || job == JobType.BREEDER;
        if (r.workplace() == null) {
            // bûcheron, fermier, mineur : la forêt, le champ ou la roche lui seront donnés par la ville ; les autres
            // ont leur coin près de l'hôtel de ville
            if (!shop) return;
            r.setWorkplace(WorkSite.pickWorkplace(e, level));
        }
        BlockPos base = r.hut() != null ? r.hut() : r.workplace();
        if (r.hut() != null) {
            // le coffre le plus proche de son bloc de métier : celui de son atelier (le comptoir de l'échoppe), pas
            // celui de la maison d'à côté que le parcours du carré aurait trouvé en premier
            BlockPos nearest = null;
            for (BlockPos q : BlockPos.betweenClosed(base.offset(-5, -1, -5), base.offset(5, 2, 5))) {
                if (r.chest() == null && level.getBlockState(q).is(Blocks.CHEST) && !taken.contains(q)
                        && (nearest == null || q.distSqr(base) < nearest.distSqr(base))) nearest = q.immutable();
            }
            // une table de métier n'a pas besoin du coffre d'à côté (le marchand, lui, tient le comptoir)
            if (WorkTable.of(e) != null) WorkTable.settle(e);
            else if (nearest != null) {
                r.setChest(nearest);
                taken.add(nearest);
            }
            for (BlockPos q : BlockPos.betweenClosed(base.offset(-5, -1, -5), base.offset(5, 2, 5))) {
                var st = level.getBlockState(q);
                if (r.table() == null && st.is(Blocks.CRAFTING_TABLE)) {
                    r.setTable(q.immutable());
                } else if (r.furnace() == null && st.is(Blocks.FURNACE)) {
                    r.setFurnace(q.immutable());
                }
            }
        }
        // une vraie échoppe (comptoir, balance, auvent) : ouverte tout de suite ; sans elle, son coffre n'est qu'un rangement
        fr.colonie.social.Shops.refresh(level, r, true);
        if (r.chest() == null && shop && job != JobType.MERCHANT) {
            e.storeItem(new ItemStack(Items.CHEST));
            BlockPos placed = WorkSite.place(e, WorkSite.Utility.CHEST, null);
            if (placed != null) taken.add(placed);
        }
    }

    // ================= outils et sac =================

    /** L'outil de son métier, usé par les années, et ce qu'il porte sur lui. Renvoie le nombre d'objets donnés. */
    private static int kit(ColonistEntity e, JobType job, NpcRecord r, RandomSource random) {
        boolean skilled = r.skills().level(job.skill()) >= 20;
        List<ItemStack> bag = new ArrayList<>();
        switch (job) {
            case LUMBERJACK -> {
                bag.add(worn(skilled ? Items.IRON_AXE : Items.STONE_AXE, random));
                bag.add(new ItemStack(Items.OAK_LOG, 8 + random.nextInt(9)));
                bag.add(new ItemStack(Items.OAK_SAPLING, 3 + random.nextInt(4)));
            }
            case MINER -> {
                bag.add(worn(skilled ? Items.IRON_PICKAXE : Items.STONE_PICKAXE, random));
                bag.add(new ItemStack(Items.TORCH, 8 + random.nextInt(9)));
                bag.add(new ItemStack(Items.COBBLESTONE, 8 + random.nextInt(17)));
            }
            case FARMER -> {
                bag.add(worn(skilled ? Items.IRON_HOE : Items.STONE_HOE, random));
                bag.add(new ItemStack(Items.WHEAT_SEEDS, 12 + random.nextInt(9)));
            }
            case GUARD -> bag.add(worn(skilled ? Items.IRON_SWORD : Items.STONE_SWORD, random));
            case BUILDER -> {
                bag.add(new ItemStack(Items.OAK_PLANKS, 16 + random.nextInt(17)));
                bag.add(new ItemStack(Items.COBBLESTONE, 16 + random.nextInt(17)));
            }
            default -> {
            }
        }
        // un casse-croûte pour la journée
        bag.add(new ItemStack(Items.BREAD, 1 + random.nextInt(3)));
        int n = 0;
        for (ItemStack s : bag) {
            n += s.getCount();
            e.storeItem(s);
        }
        if (job == JobType.GUARD) {
            e.equip(st -> st.is(net.minecraft.tags.ItemTags.SWORDS));
            // une vieille brigandine de cuir : il est de garde depuis des années
            if (e.getItemBySlot(EquipmentSlot.CHEST).isEmpty()) {
                e.setItemSlot(EquipmentSlot.CHEST, worn(Items.LEATHER_CHESTPLATE, random));
                n++;
            }
        }
        return n;
    }

    /** Un outil qui a servi : entre un cinquième et trois cinquièmes de son usure. */
    private static ItemStack worn(Item item, RandomSource random) {
        ItemStack s = new ItemStack(item);
        if (s.isDamageableItem()) s.setDamageValue((int) (s.getMaxDamage() * (0.2 + random.nextDouble() * 0.4)));
        return s;
    }

    // ================= stock de l'atelier ou de l'échoppe =================

    /**
     * Le coffre de travail n'est pas vide : le boulanger a sa farine (blé) et son pain, le forgeron son fer et son
     * charbon, le marchand ce qu'il a acheté aux gens du coin, le guérisseur ses simples séchés. Ce qu'un marchand avait
     * et qui n'est pas de sa spécialité est déjà passé à l'échoppe dont c'est le commerce (les outils chez le forgeron,
     * le pain chez le cuisinier).
     */
    private static int stock(ServerLevel level, ColonistEntity e, JobType job, RandomSource random, List<NpcRecord> shops,
                             Map<java.util.UUID, Set<Trades.Goods>> share) {
        Container c = WorkSite.container(level, e.record().chest());
        if (c == null) return 0;
        List<ItemStack> goods = new ArrayList<>();
        switch (job) {
            case MERCHANT -> {
                // l'échoppe : ce que produit la ville dans sa spécialité, et une pièce de chaque outil
                Set<Trades.Goods> mine = share.getOrDefault(e.getUUID(), Set.of());
                goods.add(new ItemStack(Items.BREAD, 8 + random.nextInt(9)));
                goods.add(new ItemStack(Items.TORCH, 8 + random.nextInt(9)));
                if (mine.contains(Trades.Goods.FARM)) {
                    goods.add(new ItemStack(Items.WHEAT_SEEDS, 8 + random.nextInt(9)));
                    goods.add(new ItemStack(Items.WHITE_WOOL, 2 + random.nextInt(5)));
                    goods.add(new ItemStack(Items.LEATHER, 2 + random.nextInt(4)));
                }
                if (mine.contains(Trades.Goods.WOOD)) goods.add(new ItemStack(Items.OAK_LOG, 8 + random.nextInt(9)));
                if (mine.contains(Trades.Goods.STONE)) goods.add(new ItemStack(Items.COAL, 4 + random.nextInt(5)));
                goods.add(worn(Items.STONE_AXE, random).copyWithCount(1));
                goods.add(new ItemStack(Items.STONE_PICKAXE));
                goods.add(new ItemStack(Items.STONE_HOE));
            }
            case COOK -> {
                // le fournil et la taverne : farine (blé), pains du jour, viande à cuire, un plat chaud
                goods.add(new ItemStack(Items.WHEAT, 12 + random.nextInt(13)));
                goods.add(new ItemStack(Items.BREAD, 8 + random.nextInt(9)));
                goods.add(new ItemStack(random.nextBoolean() ? Items.BEEF : Items.PORKCHOP, 4 + random.nextInt(5)));
                goods.add(new ItemStack(Items.BAKED_POTATO, 4 + random.nextInt(5)));
                goods.add(new ItemStack(Items.COAL, 4 + random.nextInt(5)));
            }
            case SMITH -> {
                goods.add(new ItemStack(Items.IRON_INGOT, 4 + random.nextInt(7)));
                goods.add(new ItemStack(Items.COAL, 8 + random.nextInt(9)));
                goods.add(new ItemStack(Items.RAW_IRON, 2 + random.nextInt(5)));
            }
            case ARTISAN -> {
                goods.add(new ItemStack(Items.OAK_PLANKS, 16 + random.nextInt(17)));
                goods.add(new ItemStack(Items.STICK, 8 + random.nextInt(9)));
                goods.add(new ItemStack(Items.IRON_INGOT, 1 + random.nextInt(3)));
                goods.add(new ItemStack(Items.STRING, 2 + random.nextInt(5)));
            }
            case HEALER -> {
                // les simples, cueillis et séchés : de quoi soigner les premières fièvres
                goods.add(new ItemStack(Items.DANDELION, 2 + random.nextInt(3)));
                goods.add(new ItemStack(Items.OXEYE_DAISY, 2 + random.nextInt(3)));
                goods.add(new ItemStack(Items.SWEET_BERRIES, 3 + random.nextInt(4)));
                goods.add(new ItemStack(Items.ALLIUM, 1 + random.nextInt(2)));
                goods.add(new ItemStack(Items.POPPY, 1 + random.nextInt(3)));
            }
            case BREEDER -> {
                goods.add(new ItemStack(Items.WHEAT, 12 + random.nextInt(9)));
                goods.add(new ItemStack(Items.HAY_BLOCK, 1 + random.nextInt(2)));
                goods.add(new ItemStack(Items.LEAD, 1 + random.nextInt(2)));
            }
            case BUILDER -> {
                goods.add(new ItemStack(Items.OAK_LOG, 8 + random.nextInt(9)));
                goods.add(new ItemStack(Items.STONE_BRICKS, 8 + random.nextInt(9)));
            }
            case LUMBERJACK -> goods.add(new ItemStack(Items.OAK_LOG, 8 + random.nextInt(17))); // le bois fendu qui sèche
            case MINER -> goods.add(new ItemStack(Items.COAL, 4 + random.nextInt(9)));
            case FARMER -> goods.add(new ItemStack(Items.WHEAT, 8 + random.nextInt(9)));
            default -> {
            }
        }
        int n = 0;
        for (ItemStack s : goods) {
            int before = s.getCount();
            Container to = c;
            if (job == JobType.MERCHANT && !share.getOrDefault(e.getUUID(), Set.of()).contains(Trades.of(s))) {
                for (NpcRecord o : shops) {
                    Container oc = share.getOrDefault(o.id(), Set.of()).contains(Trades.of(s)) ? WorkSite.container(level, o.chest()) : null;
                    if (oc != null) {
                        to = oc;
                        break;
                    }
                }
            }
            ItemStack rest = Economy.insert(to, s);
            n += before - rest.getCount();
        }
        return n;
    }

    // ================= argent =================

    /**
     * La bourse de départ (selon le rang, voir {@link NpcRecord#startingPurse}), plus l'épargne d'une vie de
     * travail : jusqu'à moitié en plus pour un vieil artisan. Les sans-métier n'ont pas d'épargne. Renvoie
     * l'argent ajouté.
     */
    private static long purse(NpcRecord r, int seniority, RandomSource random) {
        long before = r.coins();
        r.givePurse();
        if (r.job() != null || r.role() != NpcRole.NONE) {
            double share = Math.min(0.5, seniority / 80.0) * (0.6 + random.nextDouble() * 0.8);
            r.addCoins((long) (r.startingPurse() * share));
        }
        return r.coins() - before;
    }

    // ================= garde-manger =================

    /** Ce qui reste à la maison : du pain, des légumes, quelques pommes, à raison de quelques jours par bouche. */
    private static int pantry(ServerLevel level, BlockPos hall, BlockPos chest, RandomSource random) {
        Container c = WorkSite.container(level, chest);
        if (c == null) return 0;
        int mouths = Math.max(1, Households.occupants(level, hall, chest).size());
        List<ItemStack> food = List.of(
                new ItemStack(Items.BREAD, mouths * (2 + random.nextInt(3))),
                new ItemStack(random.nextBoolean() ? Items.CARROT : Items.POTATO, mouths * (1 + random.nextInt(3))),
                new ItemStack(Items.APPLE, random.nextInt(1 + mouths * 2)));
        int n = 0;
        for (ItemStack s : food) {
            if (s.isEmpty()) continue;
            int before = s.getCount();
            n += before - Economy.insert(c, s).getCount();
        }
        return n;
    }

    // ================= liens =================

    /** Des années côte à côte : on connaît ses voisins, ses collègues, ses cousins, et le marchand. */
    private static void links(List<ColonistEntity> people, RandomSource random) {
        for (int i = 0; i < people.size(); i++) {
            ColonistEntity a = people.get(i);
            NpcRecord ra = a.record();
            for (int j = i + 1; j < people.size(); j++) {
                ColonistEntity b = people.get(j);
                NpcRecord rb = b.record();
                if (ra.isRivalOf(rb)) continue;
                int bond = 0;
                if (a.distanceToSqr(b) < 20 * 20) bond += 10 + random.nextInt(15); // voisins
                if (ra.job() != null && ra.job() == rb.job()) bond += 15 + random.nextInt(15); // collègues
                boolean sameHouse = ra.house() != null && ra.house().equals(rb.house());
                if (!sameHouse && ra.familyName() != null && ra.familyName().equals(rb.familyName())) {
                    bond += 30 + random.nextInt(20); // cousins, frères et sœurs établis ailleurs
                }
                if (ra.job() == JobType.MERCHANT || rb.job() == JobType.MERCHANT
                        || ra.job() == JobType.COOK || rb.job() == JobType.COOK) bond += 5; // l'échoppe, la taverne
                if (bond == 0) continue;
                ra.addAffinity(b.getUUID(), bond);
                rb.addAffinity(a.getUUID(), bond);
            }
        }
    }

    /**
     * Des rivalités anciennes : deux qui font le même métier et ne s'entendent pas (deux marchands, deux
     * forgerons), ou deux voisins brouillés. Ils ne deviennent jamais amis et ne s'achètent rien s'ils ont le choix.
     */
    private static void rivals(List<ColonistEntity> people, long now, RandomSource random) {
        for (int i = 0; i < people.size(); i++) {
            NpcRecord ra = people.get(i).record();
            if (ra.rival() != null || ra.stage(now) == NpcRecord.LifeStage.ENFANT) continue;
            for (int j = i + 1; j < people.size(); j++) {
                ColonistEntity b = people.get(j);
                NpcRecord rb = b.record();
                if (rb.rival() != null || rb.stage(now) == NpcRecord.LifeStage.ENFANT) continue;
                if (ra.isFamilyOf(rb) || b.getUUID().equals(ra.partner())) continue;
                double compat = ra.personality().compatibility(rb.personality());
                boolean trade = ra.job() != null && ra.job() == rb.job()
                        && (ra.job() == JobType.MERCHANT || ra.job() == JobType.SMITH || ra.job() == JobType.COOK
                        || ra.job() == JobType.ARTISAN || ra.job() == JobType.HEALER);
                boolean neighbours = people.get(i).distanceToSqr(b) < 12 * 12;
                // la compatibilité va en pratique de 0,3 à 1 (médiane vers 0,6) : deux concurrents qui s'entendent moins
                // bien que la moyenne sont rivaux ; deux voisins parmi les plus mal assortis le sont parfois
                if ((trade && compat < 0.62) || (neighbours && compat < 0.45 && random.nextInt(3) == 0)) {
                    ra.setRival(rb.id());
                    rb.setRival(ra.id());
                    break;
                }
            }
        }
    }

    /** Un ou deux vrais amis chacun, parmi ceux avec qui il s'entend le mieux (pas son conjoint, pas son rival). */
    private static void friends(List<ColonistEntity> people, long now, RandomSource random) {
        for (ColonistEntity a : people) {
            NpcRecord ra = a.record();
            if (ra.stage(now) == NpcRecord.LifeStage.ENFANT) continue;
            int want = 1 + random.nextInt(2);
            for (int k = 0; k < want; k++) {
                NpcRecord best = null;
                double bestScore = 0.55; // il faut bien s'entendre pour être amis
                for (ColonistEntity b : people) {
                    NpcRecord rb = b.record();
                    if (b == a || b.getUUID().equals(ra.partner()) || ra.isRivalOf(rb) || ra.affinity(rb.id()) >= 60
                            || rb.stage(now) == NpcRecord.LifeStage.ENFANT) continue;
                    double score = ra.personality().compatibility(rb.personality()) + random.nextDouble() * 0.1;
                    if (score > bestScore) {
                        bestScore = score;
                        best = rb;
                    }
                }
                if (best == null) break;
                int bond = 45 + random.nextInt(20);
                ra.addAffinity(best.id(), bond);
                best.addAffinity(ra.id(), bond);
            }
        }
    }

    /**
     * Les dettes d'une vie : un habitant modeste sur quatre doit quelques pièces au marchand (semences, sel), au
     * forgeron (l'outil pris à crédit) ou à l'aubergiste (l'ardoise). Pas à son rival. Renvoie le total.
     */
    private static long debts(List<ColonistEntity> people, long now, RandomSource random) {
        List<NpcRecord> lenders = new ArrayList<>();
        for (ColonistEntity e : people) {
            JobType j = e.record().job();
            if (j == JobType.MERCHANT || j == JobType.SMITH || j == JobType.COOK) lenders.add(e.record());
        }
        if (lenders.isEmpty()) return 0;
        long total = 0;
        for (ColonistEntity e : people) {
            NpcRecord r = e.record();
            JobType j = r.job();
            boolean modest = r.role() == NpcRole.NONE && (j == null || j == JobType.FARMER || j == JobType.LUMBERJACK
                    || j == JobType.MINER || j == JobType.GUARD || j == JobType.BUILDER);
            if (!modest || r.stage(now) == NpcRecord.LifeStage.ENFANT || random.nextInt(4) != 0) continue;
            NpcRecord lender = lenders.get(random.nextInt(lenders.size()));
            if (lender.id().equals(r.id()) || lender.isRivalOf(r)) continue;
            long amount = 6 + random.nextInt(j == null ? 10 : 25);
            r.setDebt(lender.id(), amount);
            total += amount;
        }
        return total;
    }

    /** L'accueil des inconnus selon ce que la ville a vécu : on commerce dans les villes et les ports, on se méfie aux châteaux. */
    private static int welcome(fr.colonie.world.SiteKind kind, RandomSource random) {
        return switch (kind) {
            case VILLE, PORT -> 8 + random.nextInt(13);      // carrefours marchands
            case ABBAYE -> 5 + random.nextInt(11);           // l'hospitalité des moines
            case BOURG -> random.nextInt(11);                // pauvre, mais habitué aux voyageurs
            case VILLAGE, MINE -> -8 + random.nextInt(17);   // ça dépend des villages
            case CHATEAU -> -15 + random.nextInt(16);        // on se méfie de qui approche des murs
            default -> 0;
        };
    }
}
