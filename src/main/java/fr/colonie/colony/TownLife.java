package fr.colonie.colony;

import fr.colonie.ai.WorkSite;
import fr.colonie.colony.block.TownHallBlockEntity;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRole;
import fr.colonie.skills.Skill;
import fr.colonie.time.ColonieCalendar;
import fr.colonie.world.Site;
import fr.colonie.world.SiteKind;
import fr.colonie.world.WorldPlan;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * La vie des villes de PNJ : chacun travaille là où son métier a du sens (le bûcheron en forêt,
 * le fermier aux champs, le mineur hors des rues), les fermes des alentours remplissent le grenier
 * de l'hôtel de ville, et un maire (le plus avisé des habitants) veille à ce qu'aucun métier
 * vital ne manque. S'il meurt, le plus avisé des autres le remplace.
 */
public final class TownLife {
    private TownLife() {}

    /** Habitants dont le lieu de travail a été choisi depuis le démarrage du serveur. */
    private static final Set<UUID> PLACED = new HashSet<>();
    /** Pas encore de bon endroit (les environs n'étaient pas chargés) : quand réessayer (temps du jeu). */
    private static final Map<UUID, Long> RETRY = new java.util.HashMap<>();
    /** Métiers sans lesquels une ville ne tourne pas, du plus urgent au moins urgent. */
    private static final JobType[] VITAL = {JobType.FARMER, JobType.LUMBERJACK, JobType.MERCHANT, JobType.SMITH,
            JobType.COOK, JobType.MINER, JobType.ARTISAN, JobType.BREEDER, JobType.HEALER};

    // ---------- lieux de travail ----------

    /** Appelé régulièrement pour chaque habitant d'une ville de PNJ (voir ColonistEntity.maintain). */
    public static void place(ColonistEntity npc, ServerLevel sl, ColonyData.Colony home) {
        NpcRecord r = npc.record();
        JobType job = r.job();
        if (job == null || PLACED.contains(npc.getUUID())) return;
        if (job == JobType.FARMER && Farm.of(r) != null) {
            if (r.hut() == null) r.setWorkplace(Farm.of(r).post()); // il cultive la ferme où il vit
            PLACED.add(npc.getUUID());
            return;
        }
        // un fermier dont l'atelier est en ville garde l'atelier, mais son champ est dehors
        if (r.hut() != null && (job != JobType.FARMER || gardens(sl, home))) return;
        if (job != JobType.LUMBERJACK && job != JobType.FARMER && job != JobType.MINER) {
            PLACED.add(npc.getUUID());
            return;
        }
        if (!sl.isLoaded(home.hall)) return;
        Long retry = RETRY.get(npc.getUUID());
        if (retry != null && sl.getGameTime() < retry) return;
        BlockPos wp = workplace(sl, home, job, npc.getUUID());
        if (wp == null) {
            // la forêt, la roche ou le pré ne sont peut-être pas encore chargés : on réessaiera dans une minute
            // (avant, il restait toute la partie avec un coin de travail en pleine ville, sans arbre ni champ)
            RETRY.put(npc.getUUID(), sl.getGameTime() + 1200);
            return;
        }
        RETRY.remove(npc.getUUID());
        r.setWorkplace(wp);
        npc.brain().memory().clear(); // oublie le champ, l'arbre ou la mine d'avant
        npc.setMineStep(0);
        npc.setMineDone(false);
        PLACED.add(npc.getUUID());
    }

    /** Un étal : le coffre du marchand, ou la table de métier de l'artisan. */
    public static boolean isStall(ServerLevel sl, BlockPos pos) {
        return sl.getBlockState(pos).is(Blocks.CHEST)
                || sl.getBlockEntity(pos) instanceof fr.colonie.colony.block.WorkTableBlockEntity;
    }

    /**
     * Le panneau du métier (« Forgeron », « Épicier »…, voir {@link fr.colonie.social.Trades}) au-dessus du coffre de
     * celui qui tient une échoppe ouverte (un vrai comptoir, voir {@link fr.colonie.social.Shops}).
     */
    public static void stallSign(ColonistEntity npc, ServerLevel sl) {
        NpcRecord r = npc.record();
        BlockPos chest = r.chest();
        if (chest == null || !sl.isLoaded(chest) || !isStall(sl, chest)) return;
        BlockPos at = chest.above();
        if (!fr.colonie.social.Trades.shopkeeper(r)) {
            if (isStallSign(sl, at)) sl.removeBlock(at, false); // l'échoppe est fermée
            return;
        }
        String trade = fr.colonie.social.Trades.signId(r);
        // le panneau regarde le côté libre du coffre (là où l'on se tient pour acheter) ; sur le comptoir d'une
        // échoppe, deux côtés sont libres : celui de la rue (où s'ouvre le coffre) passe avant celui du marchand
        int rot = 0;
        int best = -1;
        net.minecraft.core.Direction opens = sl.getBlockState(chest).getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING);
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos front = chest.relative(d);
            if (!sl.getBlockState(front.above()).isAir()) continue; // on ne lirait pas le panneau
            int score = (sl.getBlockState(front).isAir() ? 2 : 0) + (d == opens ? 1 : 0);
            if (score > best) {
                best = score;
                rot = net.minecraft.world.level.block.state.properties.RotationSegment.convertToSegment(d);
            }
        }
        var rotation = net.minecraft.world.level.block.StandingSignBlock.ROTATION;
        if (sl.getBlockState(at).is(BlockTags.STANDING_SIGNS)) {
            if (!isStallSign(sl, at)) return; // le panneau d'un joueur : on n'y touche pas
            // un panneau déjà posé (avant cette version, il pouvait regarder un mur) : on le tourne vers l'allée
            if (sl.getBlockState(at).getValue(rotation) != rot) sl.setBlock(at, sl.getBlockState(at).setValue(rotation, rot), 3);
            writeStallSign(sl, at, trade); // l'échoppe a pu changer de spécialité
            return;
        }
        if (!sl.getBlockState(at).isAir()) return;
        sl.setBlock(at, Blocks.SPRUCE_SIGN.defaultBlockState().setValue(rotation, rot), 3);
        writeStallSign(sl, at, trade);
    }

    private static final String TRADE_SIGN = "sign.colonie.trade.";

    /** Le métier sur les deux premières lignes, ce qu'on y vend sur les deux autres. */
    private static void writeStallSign(ServerLevel sl, BlockPos at, String trade) {
        if (!(sl.getBlockEntity(at) instanceof net.minecraft.world.level.block.entity.SignBlockEntity be)) return;
        if (be.getFrontText().getMessage(1, false).equals(Component.translatable(TRADE_SIGN + trade + ".1"))) return;
        var text = new net.minecraft.world.level.block.entity.SignText();
        for (int i = 0; i < 4; i++) text = text.setMessage(i, Component.translatable(TRADE_SIGN + trade + "." + i));
        be.setText(text, true);
        be.setText(text, false);
        be.setWaxed(true);
        be.setChanged();
        sl.sendBlockUpdated(at, be.getBlockState(), be.getBlockState(), 3);
    }

    /** Est-ce un panneau d'échoppe posé par un habitant (et non le panneau d'un joueur) ? */
    public static boolean isStallSign(ServerLevel sl, BlockPos pos) {
        return sl.getBlockState(pos).is(BlockTags.STANDING_SIGNS)
                && sl.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.SignBlockEntity be
                && be.getFrontText().getMessage(1, false).getContents()
                        instanceof net.minecraft.network.chat.contents.TranslatableContents t
                && (t.getKey().startsWith(TRADE_SIGN) || t.getKey().equals("sign.colonie.stall.1")); // l'ancien « Échoppe de … »
    }

    /** L'artisan emporte son étal à sa table de métier : l'ancien coffre perd son panneau (celui d'un marchand reste). */
    public static void closeCraftStall(ServerLevel sl, BlockPos chest) {
        BlockPos at = chest.above();
        if (!isStallSign(sl, at) || !(sl.getBlockEntity(at) instanceof net.minecraft.world.level.block.entity.SignBlockEntity be)) return;
        if (!(be.getFrontText().getMessage(1, false).getContents()
                instanceof net.minecraft.network.chat.contents.TranslatableContents t)) return;
        for (JobType j : new JobType[]{JobType.SMITH, JobType.COOK, JobType.ARTISAN}) {
            if (t.getKey().startsWith(TRADE_SIGN + j.id() + ".")) {
                sl.removeBlock(at, false);
                return;
            }
        }
    }

    /** Un métier vient de changer : il faudra rechoisir le lieu de travail. */
    public static void forget(UUID id) {
        PLACED.remove(id);
        RETRY.remove(id);
    }

    @Nullable
    static BlockPos workplace(ServerLevel sl, ColonyData.Colony home, JobType job, UUID self) {
        int extent = extent(sl, home);
        return switch (job) {
            case LUMBERJACK -> ring(sl, home.hall, extent + 2, extent + 90, p -> tree(sl, p));
            case FARMER -> {
                // chaque fermier son champ : pas sur celui d'un autre
                List<BlockPos> taken = new ArrayList<>();
                for (NpcRecord o : WorkSite.members(sl, home.hall)) {
                    if (o.job() == JobType.FARMER && !o.id().equals(self) && PLACED.contains(o.id()) && o.workplace() != null) {
                        taken.add(o.workplace());
                    }
                }
                BlockPos garden = gardens(sl, home) ? farmland(sl, home.hall, extent + 12, taken) : null;
                // pas de terre à lui : un pré à la sortie de la ville, jamais une place ni une rue
                yield garden != null ? garden : ring(sl, home.hall, extent + OUTSIDE, extent + OUTSIDE + 45,
                        p -> meadow(sl, p) && free(p, taken) && ColonyData.farmAt(home.hall, p, 12) == null);
            }
            case MINER -> {
                BlockPos rock = ring(sl, home.hall, extent + 8, extent + 60, p -> rock(sl, p, true));
                yield rock != null ? rock : ring(sl, home.hall, extent + 8, extent + 50, p -> rock(sl, p, false));
            }
            default -> null;
        };
    }

    /** Un champ s'ouvre à cette distance des dernières maisons. */
    private static final int OUTSIDE = 34;

    /** L'abbaye et le château ont leurs jardins entre leurs murs ; ailleurs, on ne cultive pas en ville. */
    private static boolean gardens(ServerLevel sl, ColonyData.Colony home) {
        SiteKind kind = site(sl, home);
        return kind == SiteKind.ABBAYE || kind == SiteKind.CHATEAU;
    }

    /** Fermier d'une ville de PNJ qui n'a pas encore son coin de campagne : il ne laboure surtout pas là où il est. */
    public static boolean waitsForLand(ColonistEntity npc) {
        ColonyData.Colony home = npc.colony();
        return home != null && home.npcOwned && !PLACED.contains(npc.getUUID()) && !(npc.level() instanceof ServerLevel sl && gardens(sl, home));
    }

    /** Distance des dernières maisons à l'hôtel de ville : au-delà, c'est la campagne. */
    public static int extent(ServerLevel sl, ColonyData.Colony home) {
        double max = 12;
        for (NpcRecord r : WorkSite.members(sl, home.hall)) {
            if (r.home() != null && ColonyData.farmAt(home.hall, r.home(), 0) == null) max = Math.max(max, Math.sqrt(r.home().distSqr(home.hall)));
        }
        Site site = WorldPlan.get(sl).byId(home.siteId);
        if (site != null) max = Math.max(max, site.kind.radius * 0.6);
        return (int) Math.min(max, 90);
    }

    /** Un pré dégagé à la sortie de la ville, pour l'enclos de l'éleveur (null : environs pas encore chargés). */
    @Nullable
    public static BlockPos pasture(ServerLevel sl, ColonyData.Colony home) {
        int extent = extent(sl, home);
        return ring(sl, home.hall, extent + 6, extent + 50, p -> meadow(sl, p));
    }

    /** Le premier endroit (en s'éloignant) qui convient, parmi les terrains chargés. */
    @Nullable
    private static BlockPos ring(ServerLevel sl, BlockPos center, int from, int to, java.util.function.Predicate<BlockPos> ok) {
        for (int d = from; d <= to; d += 4) {
            int steps = Math.max(8, (int) (2 * Math.PI * d / 4));
            int offset = sl.random.nextInt(steps);
            for (int i = 0; i < steps; i++) {
                double a = 2 * Math.PI * (i + offset) / steps;
                int x = center.getX() + (int) Math.round(Math.cos(a) * d);
                int z = center.getZ() + (int) Math.round(Math.sin(a) * d);
                if (!sl.hasChunkAt(new BlockPos(x, 0, z))) continue;
                int y = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                if (Math.abs(y - center.getY()) > 24) continue;
                BlockPos p = new BlockPos(x, y, z);
                if (ok.test(p)) return p;
            }
        }
        return null;
    }

    /** Un arbre de la forêt (tronc sur la terre, feuillage au-dessus), loin des constructions. */
    private static boolean tree(ServerLevel sl, BlockPos top) {
        BlockPos log = top.below();
        if (!sl.getBlockState(log).is(BlockTags.LOGS)) return false;
        BlockPos foot = log;
        while (sl.getBlockState(foot.below()).is(BlockTags.LOGS) && log.getY() - foot.getY() < 20) foot = foot.below();
        if (!sl.getBlockState(foot.below()).is(BlockTags.DIRT)) return false;
        boolean leaves = false;
        for (int k = 0; k < 4 && !leaves; k++) {
            leaves = sl.getBlockState(top.above(k)).is(BlockTags.LEAVES) || sl.getBlockState(log.above(k).east()).is(BlockTags.LEAVES);
        }
        return leaves && !built(sl, foot, 4);
    }

    /** Assez loin des champs déjà pris (un champ fait 5×5, et chacun choisit le sien à côté de son poste). */
    private static boolean free(BlockPos p, List<BlockPos> taken) {
        for (BlockPos t : taken) {
            if (Math.max(Math.abs(t.getX() - p.getX()), Math.abs(t.getZ() - p.getZ())) < 8) return false;
        }
        return true;
    }

    /** Champ déjà labouré dans la ville (les jardins et les fermes des plans), pas encore pris par un autre fermier. */
    @Nullable
    private static BlockPos farmland(ServerLevel sl, BlockPos hall, int radius, List<BlockPos> taken) {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (int dx = -radius; dx <= radius; dx += 2) {
            for (int dz = -radius; dz <= radius; dz += 2) {
                int x = hall.getX() + dx, z = hall.getZ() + dz;
                if (!sl.hasChunkAt(new BlockPos(x, 0, z))) continue;
                int y = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                BlockPos p = new BlockPos(x, y, z);
                BlockPos ground = sl.getBlockState(p.below()).is(Blocks.FARMLAND) ? p.below()
                        : sl.getBlockState(p.below(2)).is(Blocks.FARMLAND) ? p.below(2) : null;
                if (ground == null || !free(ground, taken)) continue;
                double d = dx * dx + dz * dz;
                if (d < bestD) {
                    bestD = d;
                    best = ground.above();
                }
            }
        }
        return best;
    }

    /** Un pré plat et dégagé, pour ouvrir un champ. */
    private static boolean meadow(ServerLevel sl, BlockPos p) {
        if (!sl.getBlockState(p.below()).is(Blocks.GRASS_BLOCK)) return false;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int y = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX() + dx, p.getZ() + dz);
                if (Math.abs(y - p.getY()) > 1) return false;
                if (!sl.getFluidState(new BlockPos(p.getX() + dx, y - 1, p.getZ() + dz)).isEmpty()) return false;
            }
        }
        return !built(sl, p, 5);
    }

    /** La roche à nu (une colline), ou à défaut un terrain naturel, pour ouvrir une mine. */
    private static boolean rock(ServerLevel sl, BlockPos p, boolean stone) {
        BlockState ground = sl.getBlockState(p.below());
        boolean ok = stone ? ground.is(BlockTags.BASE_STONE_OVERWORLD)
                : ground.is(Blocks.GRASS_BLOCK) || ground.is(Blocks.DIRT) || ground.is(BlockTags.BASE_STONE_OVERWORLD);
        return ok && sl.getFluidState(p.below()).isEmpty() && !built(sl, p, 6);
    }

    /** Y a-t-il une construction tout près (planches, pavés, chemins, murets…) ? */
    private static boolean built(ServerLevel sl, BlockPos c, int r) {
        for (int dx = -r; dx <= r; dx += 2) {
            for (int dz = -r; dz <= r; dz += 2) {
                for (int dy = -1; dy <= 3; dy++) {
                    BlockState s = sl.getBlockState(c.offset(dx, dy, dz));
                    if (s.is(BlockTags.PLANKS) || s.is(BlockTags.STAIRS) || s.is(BlockTags.SLABS) || s.is(BlockTags.WALLS)
                            || s.is(BlockTags.FENCES) || s.is(BlockTags.DOORS) || s.is(BlockTags.BEDS)
                            || s.is(Blocks.DIRT_PATH) || s.is(Blocks.COBBLESTONE) || s.is(Blocks.STONE_BRICKS)
                            || s.is(Blocks.MOSSY_COBBLESTONE) || s.is(Blocks.BRICKS) || s.is(Blocks.TORCH)
                            || s.is(Blocks.LANTERN) || s.is(Blocks.GLASS_PANE) || s.is(Blocks.HAY_BLOCK)) return true;
                }
            }
        }
        return false;
    }

    // ---------- grenier et maire (toutes les minutes) ----------

    public static void run(MinecraftServer server) {
        ServerLevel sl = server.overworld();
        ColonyData data = ColonyData.get(sl);
        long day = ColonieCalendar.get(server).totalTicks() / ColonieCalendar.TICKS_PER_DAY;
        WorldPlan plan = WorldPlan.get(sl);
        for (BlockPos hallPos : new ArrayList<>(data.townHalls())) {
            ColonyData.Colony c = data.colony(hallPos);
            if (c == null || !c.npcOwned || !sl.isLoaded(c.hall)) continue;
            Site site = plan.byId(c.siteId);
            if (site != null && !site.built) continue; // encore en chantier : ses habitants ne sont pas arrivés
            // Guilde des bâtisseurs : chaque mois, le chef (maire, seigneur ou roi) commande ce qui manque le plus
            if (site != null && site.kind != SiteKind.RUINE && site.kind != SiteKind.DONJON) {
                fr.colonie.construction.Guild.chiefReview(sl, c);
            }
            if (site == null || site.kind == SiteKind.CHATEAU || site.kind == SiteKind.ABBAYE
                    || site.kind == SiteKind.RUINE || site.kind == SiteKind.DONJON) continue;
            if (!c.laidOut) {
                // hôtel de ville dans le plus grand bâtiment, prêtres à l'église, guildes signalées
                fr.colonie.world.TownLayout.ensure(sl, c);
                c = data.colony(c.hall);
                if (c == null) continue;
            }
            List<NpcRecord> people = WorkSite.members(sl, c.hall);
            if (people.isEmpty()) continue;
            for (NpcRecord r : people) {
                if (r.caravan() == 0 && r.clan() == 0 && r.hunting() == null && r.givePurse()) data.markDirty();
            }
            if (c.lastSupplyDay != day) {
                // une ville assiégée ne reçoit plus rien des fermes des alentours : elle vit sur son grenier
                if (!fr.colonie.politics.Politics.besieged(sl, c.hall)) supply(sl, c, people);
                c.lastSupplyDay = day;
                Farms.daily(sl, c, people);
                data.markDirty();
            }
            if ((site.kind == SiteKind.VILLE || c.bankDesk != null) && guildMasters(sl, c, people, site.kind == SiteKind.VILLE)) data.markDirty();
            NpcRecord mayor = null;
            for (NpcRecord r : people) if (r.role() == NpcRole.CHEF) mayor = r;
            if (mayor == null) {
                elect(sl, c, people);
            } else {
                boolean daily = c.lastOrderDay != day;
                orders(sl, c, people, mayor, daily);
                if (daily) {
                    c.lastOrderDay = day;
                    data.markDirty();
                }
            }
        }
    }

    /** Pain que le cuisinier garde dans son coffre pour sa propre table et ses clients de passage. */
    private static final int COOK_KEEPS = 8;
    /** Graines que le fermier garde pour ressemer ses champs. */
    private static final int FARMER_KEEPS_SEEDS = 16;

    /**
     * Approvisionnement des échoppes, une fois par jour (chacune selon sa spécialité : là où un cuisinier tient la
     * sienne, il vend lui-même son pain) : rien n'arrive plus « des fermes des alentours ».
     * Le pain vient du coffre des cuisiniers de la ville (cuit avec le blé des fermiers), les graines du coffre des
     * fermiers, et tout est payé : l'échoppier paie de sa bourse, le grenier de l'hôtel de ville paie avec le trésor.
     * Une ville sans fermiers ni cuisiniers n'a donc plus de pain que ce qu'elle a déjà : elle finit par avoir faim.
     */
    private static void supply(ServerLevel sl, ColonyData.Colony c, List<NpcRecord> people) {
        restock(sl, c, people, Items.BREAD, JobType.COOK, COOK_KEEPS, people.size() * 5);
        restock(sl, c, people, Items.WHEAT_SEEDS, JobType.FARMER, FARMER_KEEPS_SEEDS, 16);
    }

    /** Les producteurs vendent cet objet de leur coffre (au-delà de {@code keeps}) jusqu'à ce que le marché en ait {@code goal}. */
    private static void restock(ServerLevel sl, ColonyData.Colony c, List<NpcRecord> people, net.minecraft.world.item.Item item,
                                JobType producer, int keeps, int goal) {
        // les acheteurs : les marchands dont c'est le commerce, sinon le grenier de l'hôtel de ville (payé par le trésor)
        List<net.minecraft.world.Container> shops = new ArrayList<>();
        List<NpcRecord> owners = new ArrayList<>();
        boolean market = false;
        for (NpcRecord r : people) {
            if (r.job() != JobType.MERCHANT || r.chest() == null) continue;
            net.minecraft.world.Container ct = fr.colonie.ai.WorkSite.container(sl, r.chest());
            if (ct != null && r.shopOpen()) market = true;
            if (ct != null && fr.colonie.social.Trades.deals(sl, r, new ItemStack(item))) {
                shops.add(ct);
                owners.add(r);
            }
        }
        if (shops.isEmpty()) {
            if (market) return; // le producteur tient lui-même échoppe de cette marchandise
            if (!(sl.getBlockEntity(c.hall) instanceof TownHallBlockEntity be)) return;
            shops.add(be);
            owners.add(null);
        }
        // les vendeurs : les coffres des producteurs
        int want = goal;
        for (net.minecraft.world.Container ct : shops) want -= Economy.count(ct, s -> s.is(item));
        for (NpcRecord maker : people) {
            if (want <= 0) break;
            if (maker.job() != producer) continue;
            net.minecraft.world.Container from = fr.colonie.ai.WorkSite.container(sl, maker.chest());
            if (from == null) continue;
            int spare = Economy.count(from, s -> s.is(item)) - keeps;
            if (spare <= 0) continue;
            want -= sellTo(sl, c, from, maker, shops, owners, item, Math.min(spare, want));
        }
    }

    /**
     * Le producteur vend jusqu'à {@code max} objets de son coffre aux échoppes les moins garnies, au prix entre colons.
     * L'acheteur paie de sa bourse (ou le trésor, pour le grenier) ; ce qui ne peut être payé reste chez le producteur.
     * Retourne le nombre d'objets vendus.
     */
    private static int sellTo(ServerLevel sl, ColonyData.Colony c, net.minecraft.world.Container from, NpcRecord seller,
                              List<net.minecraft.world.Container> shops, List<NpcRecord> owners,
                              net.minecraft.world.item.Item item, int max) {
        int unit = Math.max(1, Economy.price(new ItemStack(item)));
        int sold = 0;
        while (sold < max) {
            // l'échoppe la moins garnie
            int best = 0, least = Integer.MAX_VALUE;
            for (int i = 0; i < shops.size(); i++) {
                int n = Economy.count(shops.get(i), s -> s.is(item));
                if (n < least) {
                    least = n;
                    best = i;
                }
            }
            net.minecraft.world.Container to = shops.get(best);
            NpcRecord buyer = owners.get(best);
            long purse = buyer != null ? buyer.coins() : c.treasury;
            int n = (int) Math.min(Math.min(16, max - sold), purse / unit);
            if (n <= 0) break; // plus de quoi payer
            ItemStack taken = Economy.take(from, s -> s.is(item), n);
            if (taken.isEmpty()) break;
            ItemStack rest = Economy.insert(to, taken);
            if (!rest.isEmpty()) Economy.insert(from, rest); // échoppe pleine : le reste retourne au coffre
            int moved = taken.getCount() - rest.getCount();
            if (moved <= 0) break;
            long cost = (long) moved * unit;
            if (buyer != null) buyer.addCoins(-cost);
            else Funds.withdraw(sl, c, null, cost);
            seller.addCoins(cost);
            sold += moved;
        }
        if (sold > 0) ColonyData.get(sl).markDirty();
        return sold;
    }

    /**
     * Une grande ville a ses deux guildes : si le maître de la guilde des marchands (ou des aventuriers) est mort,
     * le plus doué des habitants prend sa suite (le commerce pour les marchands, le combat pour les aventuriers),
     * et la guilde est de nouveau signalée. De même pour le banquier, là où il y a une banque. Vrai si quelqu'un a été nommé.
     */
    private static boolean guildMasters(ServerLevel sl, ColonyData.Colony c, List<NpcRecord> people, boolean guilds) {
        boolean named = false;
        long now = ColonieCalendar.get(sl.getServer()).totalTicks();
        for (NpcRole role : new NpcRole[]{NpcRole.MERCHANT_MASTER, NpcRole.ADVENTURER_MASTER, NpcRole.BANKER}) {
            if (role == NpcRole.BANKER ? c.bankDesk == null : !guilds) continue;
            boolean has = false;
            for (NpcRecord r : people) if (r.role() == role) has = true;
            if (has) continue;
            Skill skill = role == NpcRole.ADVENTURER_MASTER ? Skill.COMBAT : Skill.COMMERCE;
            NpcRecord best = null;
            for (NpcRecord r : people) {
                boolean own = role == NpcRole.ADVENTURER_MASTER && r.role() == NpcRole.ADVENTURER; // un aventurier de la maison
                if ((r.role() != NpcRole.NONE && !own) || r.job() == JobType.GUARD || r.caravan() != 0 || r.clan() != 0 || r.fence() || r.companion() != null
                        || r.stage(now) == NpcRecord.LifeStage.ENFANT || !(sl.getEntity(r.id()) instanceof ColonistEntity)) continue;
                // un marchand est tout désigné pour la guilde des marchands
                int score = r.skills().level(skill) + (role == NpcRole.MERCHANT_MASTER && r.job() == JobType.MERCHANT ? 20 : 0);
                int bestScore = best == null ? -1 : best.skills().level(skill)
                        + (role == NpcRole.MERCHANT_MASTER && best.job() == JobType.MERCHANT ? 20 : 0);
                if (score > bestScore) best = r;
            }
            if (best == null || !(sl.getEntity(best.id()) instanceof ColonistEntity e)) continue;
            e.assignJob(null);
            best.setRole(role);
            e.refreshName();
            if (role == NpcRole.BANKER) best.setWorkplace(c.bankDesk);
            else c.laidOut = false; // la guilde sera de nouveau signalée, et son maître y travaillera
            named = true;
            tell(sl, c, Component.translatable("town.colonie.guild_master", best.fullName(), role.displayName(best.female()),
                    ColonyData.displayName(c)).withStyle(ChatFormatting.GOLD));
        }
        return named;
    }

    /** Sagesse d'un habitant : éloquence, sens des affaires, savoir, et l'expérience de l'âge. */
    private static int wisdom(ServerLevel sl, NpcRecord r) {
        long now = ColonieCalendar.get(sl.getServer()).totalTicks();
        return r.skills().level(Skill.PERSUASION) * 2 + r.skills().level(Skill.COMMERCE) + r.skills().level(Skill.SOIN)
                + (r.stage(now) == NpcRecord.LifeStage.ANCIEN ? 15 : 0);
    }

    /** Le maire est mort ou parti : le plus avisé des habitants prend sa place. */
    private static void elect(ServerLevel sl, ColonyData.Colony c, List<NpcRecord> people) {
        long now = ColonieCalendar.get(sl.getServer()).totalTicks();
        NpcRecord best = null;
        ColonistEntity bestE = null;
        for (NpcRecord r : people) {
            if (r.role() != NpcRole.NONE || r.job() == JobType.GUARD || r.stage(now) == NpcRecord.LifeStage.ENFANT) continue;
            if (r.caravan() != 0 || r.clan() != 0 || r.hunting() != null || r.fence() || r.companion() != null) continue;
            if (!(sl.getEntity(r.id()) instanceof ColonistEntity e)) continue;
            if (best == null || wisdom(sl, r) > wisdom(sl, best)) {
                best = r;
                bestE = e;
            }
        }
        if (bestE == null) return;
        bestE.assignJob(null);
        best.setRole(NpcRole.CHEF);
        best.setWorkplace(c.hall);
        bestE.addTag("colonie." + NpcRole.CHEF.id);
        bestE.refreshName();
        tell(sl, c, Component.translatable("town.colonie.mayor_elected", best.fullName(), ColonyData.displayName(c))
                .withStyle(ChatFormatting.GOLD));
    }

    /** Combien de personnes de ce métier il faut à la ville (marchands et ingénieurs selon sa taille). */
    private static int want(ServerLevel sl, ColonyData.Colony c, JobType job, @Nullable SiteKind kind) {
        boolean city = kind == SiteKind.VILLE, bourg = kind == SiteKind.BOURG;
        return switch (job) {
            // jamais plus de marchands que de vraies échoppes
            case MERCHANT -> Math.min(city ? 3 : bourg ? 2 : 1, fr.colonie.social.Shops.places(sl, c.hall));
            case ENGINEER -> 0; // métier retiré
            case ARTISAN -> city ? 1 : 0; // un artisan dans les villes (charrettes des marchands, objets du mod)
            case BREEDER -> 1; // un éleveur partout : les ânes des marchands, les chevaux des carrosses
            // un guérisseur dans les villes, le bourg, les ports (la peste arrive par la mer) et à l'infirmerie des abbayes
            case HEALER -> city || bourg || kind == SiteKind.PORT || kind == SiteKind.ABBAYE ? 1 : 0;
            default -> 1;
        };
    }

    /**
     * Les ordres du maire. D'abord, chaque habitant sans travail reçoit un métier qui manque (ou, sinon, le
     * métier où il est le plus doué) ; ensuite, une fois par jour, si un métier vital manque encore, il y affecte
     * quelqu'un du métier le plus nombreux, de préférence le plus doué pour ce travail.
     */
    private static void orders(ServerLevel sl, ColonyData.Colony c, List<NpcRecord> people, NpcRecord mayor, boolean daily) {
        Map<JobType, List<NpcRecord>> byJob = new EnumMap<>(JobType.class);
        List<NpcRecord> idle = new ArrayList<>();
        long now = ColonieCalendar.get(sl.getServer()).totalTicks();
        for (NpcRecord r : people) {
            if (r.role() != NpcRole.NONE || r.caravan() != 0 || r.clan() != 0 || r.hunting() != null || r.fence() || r.retired()) continue;
            // un marchand sans échoppe, et aucune à prendre : le maire lui trouve un autre métier
            if (r.job() == JobType.MERCHANT && r.hut() == null && sl.getEntity(r.id()) instanceof ColonistEntity
                    && ColonyData.get(sl).findFreeHut(sl, c.hall, c.hall, JobType.MERCHANT) == null) idle.add(r);
            else if (r.job() != null && r.job() != JobType.ENGINEER) byJob.computeIfAbsent(r.job(), k -> new ArrayList<>()).add(r);
            else if (r.job() == JobType.ENGINEER && sl.getEntity(r.id()) instanceof ColonistEntity) idle.add(r); // l'ancien ingénieur change de métier
            else if (r.stage(now) != NpcRecord.LifeStage.ENFANT && sl.getEntity(r.id()) instanceof ColonistEntity) idle.add(r);
        }
        SiteKind kind = site(sl, c);
        // 1) les sans-emploi
        for (NpcRecord r : idle) {
            JobType need = null;
            for (JobType j : VITAL) {
                if (byJob.getOrDefault(j, List.of()).size() < want(sl, c, j, kind)) {
                    need = j;
                    break;
                }
            }
            if (need == null) {
                // rien ne manque : le métier où il est le plus doué (hors garde et bâtisseur)
                for (JobType j : VITAL) if (j != JobType.MERCHANT && (need == null || r.skills().level(j.skill()) > r.skills().level(need.skill()))) need = j;
            }
            if (!(sl.getEntity(r.id()) instanceof ColonistEntity e)) continue;
            e.assignJob(need);
            forget(r.id());
            byJob.computeIfAbsent(need, k -> new ArrayList<>()).add(r);
            tell(sl, c, Component.translatable("town.colonie.mayor_hire", mayor.fullName(), r.fullName(), need.displayName())
                    .withStyle(ChatFormatting.YELLOW));
        }
        if (!daily) return;
        // 2) un métier vital manque encore : on prend quelqu'un du métier le plus nombreux (3 ordres par jour au plus)
        int orders = 0;
        for (JobType need : VITAL) {
            while (orders < 3 && byJob.getOrDefault(need, List.of()).size() < want(sl, c, need, kind)) {
                JobType crowded = null;
                int most = 2; // on ne prend pas le dernier d'un métier
                for (Map.Entry<JobType, List<NpcRecord>> e : byJob.entrySet()) {
                    if (e.getKey() == JobType.GUARD || e.getKey() == JobType.BUILDER || e.getKey() == need) continue;
                    if (e.getValue().stream().allMatch(r -> Farm.of(r) != null)) continue; // on n'arrache pas un paysan à sa terre
                    if (e.getValue().size() - want(sl, c, e.getKey(), kind) + 1 >= most) {
                        most = e.getValue().size() - want(sl, c, e.getKey(), kind) + 1;
                        crowded = e.getKey();
                    }
                }
                if (crowded == null) return;
                NpcRecord pick = null;
                for (NpcRecord r : byJob.get(crowded)) {
                    if (Farm.of(r) != null || !(sl.getEntity(r.id()) instanceof ColonistEntity)) continue;
                    if (pick == null || r.skills().level(need.skill()) > pick.skills().level(need.skill())) pick = r;
                }
                if (pick == null || !(sl.getEntity(pick.id()) instanceof ColonistEntity e)) return;
                e.assignJob(need);
                forget(pick.id());
                byJob.get(crowded).remove(pick);
                byJob.computeIfAbsent(need, k -> new ArrayList<>()).add(pick);
                tell(sl, c, Component.translatable("town.colonie.mayor_order", mayor.fullName(), pick.fullName(), need.displayName())
                        .withStyle(ChatFormatting.YELLOW));
                orders++;
            }
        }
    }

    @Nullable
    private static SiteKind site(ServerLevel sl, ColonyData.Colony c) {
        Site s = WorldPlan.get(sl).byId(c.siteId);
        return s == null ? null : s.kind;
    }

    /** Les nouvelles de la ville, pour les joueurs qui s'y trouvent. */
    private static void tell(ServerLevel sl, ColonyData.Colony c, Component msg) {
        for (ServerPlayer p : sl.players()) {
            if (p.blockPosition().distSqr(c.hall) < 120 * 120) p.sendSystemMessage(msg);
        }
    }
}
