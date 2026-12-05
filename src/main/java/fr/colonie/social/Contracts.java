package fr.colonie.social;

import fr.colonie.ColonieMod;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.colony.Funds;
import fr.colonie.colony.JobType;
import fr.colonie.core.network.QuestOffer;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import fr.colonie.player.PlayerData;
import fr.colonie.player.PlayerProfile;
import fr.colonie.time.ColonieCalendar;
import fr.colonie.world.Caravans;
import fr.colonie.world.Wanderers;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Le tableau des contrats de la guilde des aventuriers. Ce sont de vrais habitants (de la ville de la guilde ou des
 * villages qu'elle dessert) qui y affichent leurs besoins : une livraison, un loup qui rôde autour des bêtes, un
 * enfant perdu. Les contrats ne se prennent et ne se rendent QUE dans une guilde des aventuriers.
 * <p>
 * Rien ne naît de rien : la paie est prise dans la bourse de l'habitant au moment où il affiche le contrat et la
 * guilde la garde ; elle va au joueur qui réussit, ou revient à l'habitant si personne ne l'a fait à temps (à la
 * caisse de sa ville s'il est mort entre-temps). Les objets livrés vont à l'habitant (il les range lui-même chez lui).
 * L'enfant perdu est un vrai enfant de la ville, et il rentre à pied chez ses parents une fois retrouvé.
 * <p>
 * Les escortes de caravanes ({@link Caravans}) et les primes ({@link fr.colonie.player.Bounties}) restent affichées
 * à part, dans la même guilde.
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public class Contracts extends SavedData {
    private static final String NAME = "colonie_contracts";

    /** Valeur du champ « caravane » d'un enfant perdu : il n'est plus en ville et attend qu'on le retrouve. */
    public static final int LOST = -4; // -1 retour, -2 cocher, -3 pèlerin
    /** Contrats affichés au plus dans une même guilde. */
    private static final int MAX_BOARD = 5;
    /** Contrats en cours au plus pour un même joueur. */
    private static final int MAX_TAKEN = 3;
    /** Une guilde sert les villages à moins de tant de blocs (sauf s'il y a une autre guilde plus près). */
    private static final int SERVED_RANGE = 900;
    /** Un contrat affiché attend preneur tant de jours ; une fois pris, il reste tant de jours pour le faire. */
    private static final int OPEN_DAYS = 4, TAKEN_DAYS = 2;
    /** Au-delà, une paie jamais réclamée revient à la caisse de la ville de la guilde. */
    private static final int CLAIM_DAYS = 30;
    /** Paie minimale : en dessous, l'habitant ne se donne pas la peine d'afficher. */
    private static final int MIN_PAY = 5;

    public enum Kind { DELIVERY, WOLF, CHILD }

    public enum State { OPEN, TAKEN, DONE }

    public static final class Contract {
        final int id;
        final Kind kind;
        /** Hôtel de ville de la guilde où le contrat est affiché. */
        final BlockPos guild;
        /** L'habitant qui paie. */
        final UUID poster;
        /** Pièces gardées par la guilde. */
        long escrow;
        State state = State.OPEN;
        @Nullable
        UUID taker;
        long deadline;
        long doneAt;
        /** Livraison : l'objet et la quantité. */
        @Nullable
        Item item;
        int count;
        /** Loup ou enfant : l'endroit (le sol sera cherché sur place). */
        @Nullable
        BlockPos spot;
        /** Le loup en chair et en os, une fois qu'il s'est montré. */
        @Nullable
        UUID wolf;
        /** L'enfant perdu. */
        @Nullable
        UUID child;

        Contract(int id, Kind kind, BlockPos guild, UUID poster) {
            this.id = id;
            this.kind = kind;
            this.guild = guild;
            this.poster = poster;
        }
    }

    private final Map<Integer, Contract> contracts = new LinkedHashMap<>();
    private int nextId = 1;

    public static Contracts get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(new SavedData.Factory<>(Contracts::new, Contracts::load, null), NAME);
    }

    private static long now(ServerLevel level) {
        return ColonieCalendar.get(level.getServer()).totalTicks();
    }

    private static QuestOffer action(String id, Component title, Component tip) {
        return new QuestOffer(NpcActions.PREFIX + id, title, tip, QuestOffer.ACTION);
    }

    // ================================================================ affichage

    /** Les contrats du tableau, chez le maître de la guilde des aventuriers (le joueur doit en être membre). */
    public static List<QuestOffer> actions(ServerPlayer p, ColonistEntity master) {
        List<QuestOffer> out = new ArrayList<>();
        if (master.record().role() != NpcRole.ADVENTURER_MASTER || master.getTownHall() == null) return out;
        if (!PlayerData.get(p).guildMember(Guilds.ADVENTURER)) return out;
        ServerLevel level = p.serverLevel();
        Contracts data = get(level);
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        long now = now(level);
        BlockPos hall = master.getTownHall();
        for (Contract c : data.contracts.values()) {
            if (!c.guild.equals(hall)) continue;
            NpcRecord poster = reg.find(c.poster);
            Component who = poster == null ? Component.literal("?") : Component.literal(poster.fullName());
            Component from = townOf(level, poster);
            Component what = describe(level, c);
            int days = (int) Math.max(1, (c.deadline - now + ColonieCalendar.TICKS_PER_DAY - 1) / ColonieCalendar.TICKS_PER_DAY);
            if (c.state == State.OPEN) {
                out.add(action("contract_take:" + c.id, Component.translatable("action.colonie.contract", what, c.escrow),
                        Component.translatable("action.colonie.contract.tip", who, from, c.escrow, days)));
            } else if (p.getUUID().equals(c.taker)) {
                if (c.state == State.DONE) {
                    out.add(action("contract_claim:" + c.id, Component.translatable("action.colonie.contract_claim", what, c.escrow),
                            Component.translatable("action.colonie.contract_claim.tip", who)));
                    continue;
                }
                if (c.kind == Kind.DELIVERY && c.item != null) {
                    out.add(action("contract_deliver:" + c.id, Component.translatable("action.colonie.contract_deliver",
                                    have(p, c.item), c.count, c.item.getDescription()),
                            Component.translatable("action.colonie.contract_deliver.tip", who, c.escrow)));
                } else if (c.spot != null) {
                    out.add(action("contract_where:" + c.id, Component.translatable("action.colonie.contract_where", what, days),
                            Component.translatable("action.colonie.contract_where.tip", c.spot.getX(), c.spot.getZ())));
                }
                out.add(action("contract_drop:" + c.id, Component.translatable("action.colonie.contract_drop", what),
                        Component.translatable("action.colonie.contract_drop.tip")));
            }
        }
        return out;
    }

    private static Component describe(ServerLevel level, Contract c) {
        return switch (c.kind) {
            case DELIVERY -> Component.translatable("contract.colonie.delivery", c.count,
                    c.item == null ? Component.literal("?") : c.item.getDescription());
            case WOLF -> Component.translatable("contract.colonie.wolf");
            case CHILD -> {
                NpcRecord k = c.child == null ? null : NpcRegistry.get(level.getServer()).find(c.child);
                yield Component.translatable("contract.colonie.child", k == null ? "?" : k.firstName());
            }
        };
    }

    private static Component townOf(ServerLevel level, @Nullable NpcRecord r) {
        ColonyData.Colony town = r == null || r.hall() == null ? null : ColonyData.get(level).colony(r.hall());
        return Component.literal(town == null ? "?" : ColonyData.displayName(town));
    }

    private static int have(ServerPlayer p, Item item) {
        int n = 0;
        for (ItemStack s : p.getInventory().items) if (s.is(item)) n += s.getCount();
        return n;
    }

    // ================================================================ les actions du joueur

    /** Retourne vrai si l'action était un contrat (traité ou refusé). */
    public static boolean handle(ServerPlayer p, ColonistEntity master, String a) {
        if (!a.startsWith("contract_")) return false;
        if (master.record().role() != NpcRole.ADVENTURER_MASTER) return true; // seulement à la guilde des aventuriers
        PlayerProfile prof = PlayerData.get(p);
        if (!prof.guildMember(Guilds.ADVENTURER)) return true;
        ServerLevel level = p.serverLevel();
        Contracts data = get(level);
        int colon = a.indexOf(':');
        if (colon < 0) return true;
        Contract c;
        try {
            c = data.contracts.get(Integer.parseInt(a.substring(colon + 1)));
        } catch (NumberFormatException e) {
            return true;
        }
        if (c == null || !c.guild.equals(master.getTownHall())) {
            p.sendSystemMessage(Component.translatable("msg.colonie.contract_gone").withStyle(ChatFormatting.GRAY));
            return true;
        }
        String verb = a.substring(0, colon);
        long now = now(level);
        switch (verb) {
            case "contract_take" -> {
                if (c.state != State.OPEN) return true;
                int mine = 0;
                for (Contract o : data.contracts.values()) if (p.getUUID().equals(o.taker) && o.state == State.TAKEN) mine++;
                if (mine >= MAX_TAKEN) {
                    p.sendSystemMessage(Component.translatable("msg.colonie.contract_too_many", MAX_TAKEN).withStyle(ChatFormatting.RED));
                    return true;
                }
                c.state = State.TAKEN;
                c.taker = p.getUUID();
                c.deadline = Math.max(c.deadline, now + TAKEN_DAYS * ColonieCalendar.TICKS_PER_DAY);
                data.setDirty();
                p.sendSystemMessage(Component.translatable("msg.colonie.contract_taken", describe(level, c)).withStyle(ChatFormatting.YELLOW));
                if (c.spot != null) {
                    p.sendSystemMessage(Component.translatable("msg.colonie.contract_spot", c.spot.getX(), c.spot.getZ()).withStyle(ChatFormatting.GRAY));
                }
                level.playSound(null, master.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 1f, 1f);
            }
            case "contract_deliver" -> {
                if (c.state != State.TAKEN || !p.getUUID().equals(c.taker) || c.kind != Kind.DELIVERY || c.item == null) return true;
                if (have(p, c.item) < c.count) {
                    p.sendSystemMessage(Component.translatable("msg.colonie.contract_missing", c.count - have(p, c.item), c.item.getDescription())
                            .withStyle(ChatFormatting.RED));
                    return true;
                }
                // les objets passent du sac du joueur aux mains de l'habitant (il les rangera chez lui)
                NpcRecord poster = NpcRegistry.get(level.getServer()).find(c.poster);
                int left = c.count;
                List<ItemStack> given = new ArrayList<>();
                for (ItemStack s : p.getInventory().items) {
                    if (left == 0) break;
                    if (!s.is(c.item)) continue;
                    int t = Math.min(left, s.getCount());
                    given.add(s.copyWithCount(t));
                    s.shrink(t);
                    left -= t;
                }
                deliverTo(level, poster, c, given);
                c.state = State.DONE;
                c.doneAt = now;
                data.setDirty();
                pay(p, master, c, data, 2);
            }
            case "contract_claim" -> {
                if (c.state != State.DONE || !p.getUUID().equals(c.taker)) return true;
                pay(p, master, c, data, c.kind == Kind.DELIVERY ? 2 : 3);
            }
            case "contract_where" -> {
                if (c.spot != null) p.sendSystemMessage(Component.translatable("msg.colonie.contract_spot", c.spot.getX(), c.spot.getZ())
                        .withStyle(ChatFormatting.GRAY));
            }
            case "contract_drop" -> {
                if (c.state != State.TAKEN || !p.getUUID().equals(c.taker)) return true;
                c.state = State.OPEN;
                c.taker = null;
                data.setDirty();
                p.sendSystemMessage(Component.translatable("msg.colonie.contract_dropped", describe(level, c)).withStyle(ChatFormatting.GRAY));
            }
            default -> {
            }
        }
        return true;
    }

    /** Les objets livrés vont à l'habitant ; s'il n'est plus là, au grenier de sa ville (rien ne se perd). */
    private static void deliverTo(ServerLevel level, @Nullable NpcRecord poster, Contract c, List<ItemStack> items) {
        if (poster != null && poster.status() == NpcRecord.Status.VIVANT) {
            poster.pending().addAll(items);
            NpcRegistry.get(level.getServer()).setDirty();
            return;
        }
        BlockPos hall = poster != null && poster.hall() != null ? poster.hall() : c.guild;
        net.minecraft.world.Container granary = level.isLoaded(hall) && level.getBlockEntity(hall) instanceof net.minecraft.world.Container box ? box : null;
        for (ItemStack s : items) {
            ItemStack rest = granary == null ? s : Economy.insert(granary, s);
            if (!rest.isEmpty()) net.minecraft.world.Containers.dropItemStack(level, hall.getX() + 0.5, hall.getY() + 1, hall.getZ() + 0.5, rest);
        }
    }

    /** La guilde remet au joueur la paie qu'elle gardait, et le contrat est retiré du tableau. */
    private static void pay(ServerPlayer p, ColonistEntity master, Contract c, Contracts data, int points) {
        Funds.giveCoins(p, c.escrow);
        p.sendSystemMessage(Component.translatable("msg.colonie.contract_paid", c.escrow, describe(p.serverLevel(), c)).withStyle(ChatFormatting.GOLD));
        c.escrow = 0;
        data.contracts.remove(c.id);
        data.setDirty();
        Guilds.addPoints(p, Guilds.ADVENTURER, points);
        p.serverLevel().playSound(null, master.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 1f, 1f);
    }

    // ================================================================ la vie du tableau

    /** Une fois par seconde (sur l'Overworld). */
    public static void tick(ServerLevel level) {
        Contracts data = get(level);
        long now = now(level);
        if (level.getGameTime() % 1200 == 7) {
            data.expire(level, now);
            data.post(level, now);
        }
        for (Contract c : new ArrayList<>(data.contracts.values())) {
            if (c.state != State.TAKEN) continue;
            if (c.kind == Kind.WOLF) data.tickWolf(level, c);
            else if (c.kind == Kind.CHILD) data.tickChild(level, c, now);
        }
        // les enfants perdus dont personne n'a encore pris le contrat : leur corps de la ville s'en va hors de vue
        if (level.getGameTime() % 100 == 7) {
            for (Contract c : data.contracts.values()) {
                if (c.kind != Kind.CHILD || c.state != State.OPEN || c.child == null) continue;
                ColonistEntity body = Wanderers.body(level, c.child);
                if (body != null && Wanderers.unseen(level, body)) body.vanish();
            }
        }
    }

    /** Délais passés : la paie revient à l'habitant, l'enfant perdu est ramené par les gens de la ville. */
    private void expire(ServerLevel level, long now) {
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        for (Contract c : new ArrayList<>(contracts.values())) {
            if (c.state == State.DONE) {
                if (now - c.doneAt > CLAIM_DAYS * ColonieCalendar.TICKS_PER_DAY) {
                    refund(level, c, null);
                    contracts.remove(c.id);
                    setDirty();
                }
                continue;
            }
            if (now < c.deadline) continue;
            if (c.taker != null) {
                ServerPlayer t = level.getServer().getPlayerList().getPlayer(c.taker);
                if (t != null) t.sendSystemMessage(Component.translatable("msg.colonie.contract_expired", describe(level, c)).withStyle(ChatFormatting.GRAY));
            }
            close(level, c, reg);
        }
    }

    /** Le contrat est retiré sans avoir été rempli : on rend la paie, on rentre l'enfant, le loup s'en va. */
    private void close(ServerLevel level, Contract c, NpcRegistry reg) {
        refund(level, c, reg.find(c.poster));
        if (c.kind == Kind.CHILD && c.child != null) {
            NpcRecord k = reg.find(c.child);
            if (k != null && k.status() == NpcRecord.Status.VIVANT && k.caravan() == LOST) {
                ColonistEntity body = Wanderers.body(level, k.id());
                Caravans.walkHome(level, k, body != null ? body.blockPosition() : c.spot);
            }
        }
        if (c.wolf != null && level.getEntity(c.wolf) instanceof Wolf w && w.isAlive()) w.setPersistentAngerTarget(null); // À VÉRIFIER
        contracts.remove(c.id);
        setDirty();
    }

    private static void refund(ServerLevel level, Contract c, @Nullable NpcRecord poster) {
        if (c.escrow <= 0) return;
        if (poster != null && poster.status() == NpcRecord.Status.VIVANT) {
            poster.addCoins(c.escrow);
            NpcRegistry.get(level.getServer()).setDirty();
        } else {
            BlockPos hall = poster != null && poster.hall() != null ? poster.hall() : c.guild;
            ColonyData.Colony town = ColonyData.get(level).colony(hall);
            if (town == null) town = ColonyData.get(level).colony(c.guild);
            if (town != null) {
                town.treasury += c.escrow;
                ColonyData.get(level).markDirty();
            }
        }
        c.escrow = 0;
    }

    // ---------------------------------------------------------------- un habitant affiche un besoin

    /** Les villes qui ont une guilde des aventuriers (le maître y vit). */
    private static List<BlockPos> guildHalls(ServerLevel level) {
        List<BlockPos> out = new ArrayList<>();
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (r.role() == NpcRole.ADVENTURER_MASTER && r.status() == NpcRecord.Status.VIVANT && r.hall() != null && !out.contains(r.hall())) out.add(r.hall());
        }
        return out;
    }

    @Nullable
    private static BlockPos guildFor(BlockPos hall, List<BlockPos> guilds) {
        BlockPos best = null;
        double bd = (double) SERVED_RANGE * SERVED_RANGE;
        for (BlockPos g : guilds) {
            double d = g.distSqr(hall);
            if (d <= bd) {
                bd = d;
                best = g;
            }
        }
        return best;
    }

    private void post(ServerLevel level, long now) {
        List<BlockPos> guilds = guildHalls(level);
        if (guilds.isEmpty()) return;
        Map<BlockPos, Integer> onBoard = new HashMap<>();
        for (Contract c : contracts.values()) if (c.state != State.DONE) onBoard.merge(c.guild, 1, Integer::sum);
        ColonyData colonies = ColonyData.get(level);
        // qui peut afficher, guilde par guilde
        Map<BlockPos, List<NpcRecord>> posters = new HashMap<>();
        java.util.Set<UUID> busy = new java.util.HashSet<>();
        for (Contract c : contracts.values()) {
            busy.add(c.poster);
            if (c.child != null) busy.add(c.child);
        }
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (r.status() != NpcRecord.Status.VIVANT || r.hall() == null || r.stage(now) == NpcRecord.LifeStage.ENFANT) continue;
            if (r.caravan() != 0 || r.clan() != 0 || r.hunting() != null || r.companion() != null || busy.contains(r.id())) continue;
            if (r.coins() < MIN_PAY * 2) continue;
            ColonyData.Colony town = colonies.colony(r.hall());
            if (town == null || !town.npcOwned) continue; // les colonies des joueurs ont leur seigneur
            BlockPos g = guildFor(r.hall(), guilds);
            if (g != null) posters.computeIfAbsent(g, k -> new ArrayList<>()).add(r);
        }
        for (BlockPos g : guilds) {
            if (onBoard.getOrDefault(g, 0) >= MAX_BOARD || level.random.nextInt(4) != 0) continue;
            List<NpcRecord> list = posters.get(g);
            if (list == null || list.isEmpty()) continue;
            NpcRecord r = list.get(level.random.nextInt(list.size()));
            Contract c = null;
            int roll = level.random.nextInt(10);
            if (roll < 2) c = lostChild(level, g, r, now, busy);
            if (c == null && roll < 5 && (r.job() == JobType.FARMER || r.job() == JobType.BREEDER || r.job() == null)) c = wolf(level, g, r);
            if (c == null) c = delivery(level, g, r);
            if (c == null) continue;
            c.deadline = now + OPEN_DAYS * ColonieCalendar.TICKS_PER_DAY;
            // la paie quitte la bourse de l'habitant : la guilde la garde
            r.addCoins(-c.escrow);
            NpcRegistry.get(level.getServer()).setDirty();
            contracts.put(c.id, c);
            setDirty();
            ColonyData.Colony town = colonies.colony(r.hall());
            Wanderers.tellNear(level, g, 48, Component.translatable("msg.colonie.contract_posted", r.fullName(),
                    town == null ? "?" : ColonyData.displayName(town), describe(level, c)).withStyle(ChatFormatting.GRAY));
        }
    }

    /** Ce que chaque métier vient chercher (ce dont son travail a besoin), et pour une famille, de quoi manger. */
    private static ItemStack need(@Nullable JobType job, net.minecraft.util.RandomSource rnd) {
        if (job == null) return new ItemStack(rnd.nextBoolean() ? Items.BREAD : Items.BAKED_POTATO, 8 + rnd.nextInt(9));
        return switch (job) {
            case FARMER -> new ItemStack(Items.BONE_MEAL, 16 + rnd.nextInt(17));
            case SMITH -> rnd.nextBoolean() ? new ItemStack(Items.COAL, 16 + rnd.nextInt(17)) : new ItemStack(Items.IRON_INGOT, 4 + rnd.nextInt(5));
            case COOK -> new ItemStack(Items.WHEAT, 16 + rnd.nextInt(17));
            case BUILDER, ENGINEER -> new ItemStack(Items.COBBLESTONE, 64);
            case MINER -> new ItemStack(Items.TORCH, 16 + rnd.nextInt(17));
            case LUMBERJACK -> new ItemStack(Items.IRON_AXE, 1);
            case GUARD -> new ItemStack(Items.ARROW, 16 + rnd.nextInt(17));
            case BREEDER -> new ItemStack(Items.HAY_BLOCK, 4 + rnd.nextInt(5));
            // le guérisseur : les herbes qu'il ne trouve pas autour de la ville (l'ail de la thériaque, les baies)
            case HEALER -> rnd.nextBoolean() ? new ItemStack(Items.ALLIUM, 3 + rnd.nextInt(4)) : new ItemStack(Items.SWEET_BERRIES, 9 + rnd.nextInt(10));
            case ARTISAN -> new ItemStack(Items.IRON_INGOT, 4 + rnd.nextInt(5));
            case MERCHANT -> new ItemStack(Items.LEATHER, 8 + rnd.nextInt(9));
            default -> new ItemStack(Items.BREAD, 8 + rnd.nextInt(9));
        };
    }

    @Nullable
    private Contract delivery(ServerLevel level, BlockPos guild, NpcRecord r) {
        ItemStack want = need(r.job(), level.random);
        // la valeur des objets, plus la peine de les apporter ; jamais plus de la moitié de sa bourse
        double factor = fr.colonie.colony.Seasons.factor(level, r.hall(), want);
        long pay = Math.min(r.coins() / 2, Math.round(Economy.price(want) * want.getCount() * 1.5 * factor) + 3);
        if (pay < MIN_PAY) return null;
        Contract c = new Contract(nextId++, Kind.DELIVERY, guild, r.id());
        c.item = want.getItem();
        c.count = want.getCount();
        c.escrow = pay;
        return c;
    }

    @Nullable
    private Contract wolf(ServerLevel level, BlockPos guild, NpcRecord r) {
        long pay = Math.min(r.coins() / 2, 15 + level.random.nextInt(16));
        if (pay < MIN_PAY) return null;
        Contract c = new Contract(nextId++, Kind.WOLF, guild, r.id());
        c.spot = outside(level, r.hall());
        c.escrow = pay;
        return c;
    }

    /** Un enfant de l'habitant s'est perdu dans la campagne : son corps de la ville s'en va hors de vue. */
    @Nullable
    private Contract lostChild(ServerLevel level, BlockPos guild, NpcRecord parent, long now, java.util.Set<UUID> busy) {
        NpcRecord kid = null;
        for (NpcRecord k : NpcRegistry.get(level.getServer()).all()) {
            if (k.status() != NpcRecord.Status.VIVANT || k.stage(now) != NpcRecord.LifeStage.ENFANT || k.caravan() != 0 || busy.contains(k.id())) continue;
            if (!parent.id().equals(k.mother()) && !parent.id().equals(k.father())) continue;
            if (k.hall() == null || !k.hall().equals(parent.hall())) continue;
            Entity e = level.getEntity(k.id());
            if (e != null && !Wanderers.unseen(level, e.blockPosition())) continue; // pas sous les yeux d'un joueur
            kid = k;
            break;
        }
        if (kid == null) return null;
        long pay = Math.min(parent.coins() / 2, 20 + level.random.nextInt(21));
        if (pay < MIN_PAY) return null;
        Contract c = new Contract(nextId++, Kind.CHILD, guild, parent.id());
        c.child = kid.id();
        c.spot = outside(level, kid.hall());
        c.escrow = pay;
        kid.setCaravan(LOST);
        if (level.getEntity(kid.id()) instanceof ColonistEntity body) body.vanish();
        NpcRegistry.get(level.getServer()).setDirty();
        return c;
    }

    /** Un endroit dans la campagne, hors de la ville (à 60-140 blocs au-delà de son rayon). */
    private static BlockPos outside(ServerLevel level, BlockPos hall) {
        double a = level.random.nextDouble() * Math.PI * 2;
        double d = ColonyData.radius(hall) + 60 + level.random.nextDouble() * 80;
        return new BlockPos(hall.getX() + (int) (Math.cos(a) * d), hall.getY(), hall.getZ() + (int) (Math.sin(a) * d));
    }

    // ---------------------------------------------------------------- sur le terrain

    private void tickWolf(ServerLevel level, Contract c) {
        if (c.spot == null || c.taker == null) return;
        ServerPlayer p = level.getServer().getPlayerList().getPlayer(c.taker);
        if (p == null || p.level() != level) return;
        Wolf w = c.wolf != null && level.getEntity(c.wolf) instanceof Wolf found && found.isAlive() ? found : null;
        if (w == null) {
            if (!Wanderers.playerNear(level, c.spot, 40) || !level.isLoaded(c.spot)) return;
            // un loup sauvage du coin, s'il y en a un ; sinon il sort du bois
            for (Wolf o : level.getEntitiesOfClass(Wolf.class, new net.minecraft.world.phys.AABB(c.spot).inflate(32))) {
                if (!o.isTame() && o.isAlive()) {
                    w = o;
                    break;
                }
            }
            if (w == null) {
                BlockPos s = Wanderers.surface(level, c.spot.getX(), c.spot.getZ());
                if (!Wanderers.dry(level, s) || !Wanderers.unseen(level, s)) {
                    s = Wanderers.surface(level, c.spot.getX() + 12, c.spot.getZ() + 12);
                    if (!Wanderers.dry(level, s)) return;
                }
                w = EntityType.WOLF.create(level);
                if (w == null) return;
                w.moveTo(s.getX() + 0.5, s.getY(), s.getZ() + 0.5, level.random.nextFloat() * 360f, 0f);
                if (!level.addFreshEntity(w)) return;
            }
            w.setPersistenceRequired();
            w.setCustomName(Component.translatable("contract.colonie.wolf_name"));
            c.wolf = w.getUUID();
            setDirty();
            p.sendSystemMessage(Component.translatable("msg.colonie.contract_wolf_seen").withStyle(ChatFormatting.DARK_RED));
        }
        if (w.getTarget() == null && w.distanceToSqr(p) < 24 * 24 && !p.isCreative()) {
            w.setPersistentAngerTarget(p.getUUID()); // À VÉRIFIER (NeutralMob)
            w.startPersistentAngerTimer();
            w.setTarget(p);
        }
    }

    private void tickChild(ServerLevel level, Contract c, long now) {
        if (c.child == null || c.spot == null) return;
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        NpcRecord k = reg.find(c.child);
        if (k == null || k.status() != NpcRecord.Status.VIVANT) {
            // l'enfant n'a pas survécu : les parents reprennent leur argent
            ServerPlayer t = c.taker == null ? null : level.getServer().getPlayerList().getPlayer(c.taker);
            if (t != null) t.sendSystemMessage(Component.translatable("msg.colonie.contract_child_dead", k == null ? "?" : k.firstName())
                    .withStyle(ChatFormatting.DARK_GRAY));
            close(level, c, reg);
            return;
        }
        if (k.caravan() != LOST) return;
        ColonistEntity body = Wanderers.body(level, k.id());
        if (body != null && body.distanceToSqr(c.spot.getX() + 0.5, body.getY(), c.spot.getZ() + 0.5) > 64 * 64) {
            // l'ancien corps, resté en ville : il s'en va hors de vue
            if (Wanderers.unseen(level, body)) body.vanish();
            return;
        }
        ServerPlayer p = c.taker == null ? null : level.getServer().getPlayerList().getPlayer(c.taker);
        if (p == null || p.level() != level) return;
        if (body == null) {
            if (!Wanderers.playerNear(level, c.spot, 48) || !level.isLoaded(c.spot)) return;
            BlockPos s = Wanderers.surface(level, c.spot.getX(), c.spot.getZ());
            if (!Wanderers.dry(level, s)) return;
            body = Wanderers.spawn(level, k, s);
            if (body != null) {
                body.refreshName();
                p.sendSystemMessage(Component.translatable("msg.colonie.contract_child_heard").withStyle(ChatFormatting.YELLOW));
            }
            return;
        }
        if (body.distanceToSqr(p) < 4 * 4) {
            // retrouvé : il rentre chez ses parents, et la guilde paiera
            c.state = State.DONE;
            c.doneAt = now;
            setDirty();
            Caravans.walkHome(level, k, body.blockPosition());
            p.sendSystemMessage(Component.translatable("msg.colonie.contract_child_found", k.firstName()).withStyle(ChatFormatting.GREEN));
            Wanderers.news(level, body.blockPosition(), Component.translatable("msg.colonie.contract_child_news", k.fullName(), p.getDisplayName())
                    .withStyle(ChatFormatting.GRAY));
        }
    }

    /** Le loup d'un contrat est abattu par celui qui l'a pris : le contrat est rempli. */
    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Wolf w) || !(w.level() instanceof ServerLevel level)) return;
        Contracts data = get(level);
        for (Contract c : data.contracts.values()) {
            if (c.kind != Kind.WOLF || c.state != State.TAKEN || !w.getUUID().equals(c.wolf)) continue;
            c.wolf = null; // un autre viendra s'il n'est pas tombé sous la bonne main
            if (event.getSource().getEntity() instanceof ServerPlayer p && p.getUUID().equals(c.taker)) {
                c.state = State.DONE;
                c.doneAt = now(level);
                p.sendSystemMessage(Component.translatable("msg.colonie.contract_wolf_dead").withStyle(ChatFormatting.GREEN));
            }
            data.setDirty();
            return;
        }
    }

    // ================================================================ sauvegarde

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("nextId", nextId);
        ListTag list = new ListTag();
        for (Contract c : contracts.values()) {
            CompoundTag t = new CompoundTag();
            t.putInt("id", c.id);
            t.putString("kind", c.kind.name());
            t.putLong("guild", c.guild.asLong());
            t.putUUID("poster", c.poster);
            t.putLong("escrow", c.escrow);
            t.putString("state", c.state.name());
            if (c.taker != null) t.putUUID("taker", c.taker);
            t.putLong("deadline", c.deadline);
            t.putLong("doneAt", c.doneAt);
            if (c.item != null) t.putString("item", BuiltInRegistries.ITEM.getKey(c.item).toString());
            t.putInt("count", c.count);
            if (c.spot != null) t.putLong("spot", c.spot.asLong());
            if (c.wolf != null) t.putUUID("wolf", c.wolf);
            if (c.child != null) t.putUUID("child", c.child);
            list.add(t);
        }
        tag.put("contracts", list);
        return tag;
    }

    public static Contracts load(CompoundTag tag, HolderLookup.Provider registries) {
        Contracts d = new Contracts();
        d.nextId = Math.max(1, tag.getInt("nextId"));
        for (Tag raw : tag.getList("contracts", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            try {
                Contract c = new Contract(t.getInt("id"), Kind.valueOf(t.getString("kind")), BlockPos.of(t.getLong("guild")), t.getUUID("poster"));
                c.escrow = t.getLong("escrow");
                c.state = State.valueOf(t.getString("state"));
                if (t.hasUUID("taker")) c.taker = t.getUUID("taker");
                c.deadline = t.getLong("deadline");
                c.doneAt = t.getLong("doneAt");
                if (t.contains("item")) c.item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(t.getString("item")));
                c.count = t.getInt("count");
                if (t.contains("spot")) c.spot = BlockPos.of(t.getLong("spot"));
                if (t.hasUUID("wolf")) c.wolf = t.getUUID("wolf");
                if (t.hasUUID("child")) c.child = t.getUUID("child");
                d.contracts.put(c.id, c);
                d.nextId = Math.max(d.nextId, c.id + 1);
            } catch (IllegalArgumentException e) {
                ColonieMod.LOGGER.warn("Contrat illisible ignoré : {}", t);
            }
        }
        return d;
    }
}
