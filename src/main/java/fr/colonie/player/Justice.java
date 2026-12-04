package fr.colonie.player;

import fr.colonie.ColonieMod;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.core.network.QuestOffer;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import fr.colonie.time.ColonieCalendar;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Ce qui arrive aux brigands après leurs méfaits :
 * <ul>
 *   <li><b>objets volés</b> : la marchandise prise de force porte la marque « Volé » ; les marchands honnêtes la
 *   refusent, seul un <b>receleur</b> la rachète. Le receleur est un habitant ordinaire d'une ville, que rien ne
 *   distingue aux yeux des honnêtes gens ;</li>
 *   <li><b>pardon</b> : l'amende payée au prévôt, ou le pèlerinage à pied jusqu'au pape, efface la réputation ;</li>
 *   <li><b>prison</b> : un brigand terrassé par les gardes (ou par un chasseur de primes) n'est pas tué, il est jeté
 *   au cachot de la ville, sous l'hôtel de ville. Il en sort sa peine purgée ou son amende payée.</li>
 * </ul>
 */
public final class Justice {
    private Justice() {}

    private static final String STOLEN = "colonie_stolen";
    /** Ce que paient le maître de la guilde marchande et le receleur (part de la valeur). */
    private static final double HONEST_RATE = 0.6, FENCE_RATE = 0.4;
    /** Un pèlerinage se fait de loin, à pied, et en moins de tant de jours. */
    public static final int PILGRIM_DISTANCE = 250, PILGRIM_DAYS = 10;

    // ================================================================ objets volés

    public static ItemStack markStolen(ItemStack s) {
        if (s.isEmpty() || s.is(Items.EMERALD) || s.is(Items.GOLD_NUGGET)) return s; // l'argent n'a pas d'odeur
        CustomData.update(DataComponents.CUSTOM_DATA, s, t -> t.putBoolean(STOLEN, true));
        s.set(DataComponents.LORE, new ItemLore(List.of(Component.translatable("item.colonie.stolen")
                .withStyle(Style.EMPTY.withColor(ChatFormatting.RED).withItalic(false)))));
        return s;
    }

    public static boolean isStolen(ItemStack s) {
        CustomData d = s.get(DataComponents.CUSTOM_DATA);
        return d != null && d.copyTag().getBoolean(STOLEN);
    }

    // ================================================================ vendre

    private static QuestOffer action(String id, Component title, Component tip) {
        return new QuestOffer(fr.colonie.social.NpcActions.PREFIX + id, title, tip, QuestOffer.ACTION);
    }

    /** Valeur en émeraudes de ce qu'on tient en main, à ce taux. */
    private static int offer(ItemStack held, double rate) {
        if (held.isEmpty() || held.is(Items.EMERALD) || held.is(Items.GOLD_NUGGET)) return 0;
        double coins = Economy.price(held) * held.getCount() * rate;
        return coins < 3 ? 0 : (int) Math.ceil(coins / 10.0);
    }

    // ================================================================ actions dans la fiche d'un PNJ

    /** Les actions de justice et de commerce proposées par ce PNJ. */
    public static List<QuestOffer> actions(ServerPlayer p, ColonistEntity npc) {
        List<QuestOffer> out = new ArrayList<>();
        NpcRecord r = npc.record();
        PlayerProfile prof = PlayerData.get(p);
        int status = Outlaw.status(prof);
        ItemStack held = p.getMainHandItem();
        if (r.role() == NpcRole.MERCHANT_MASTER) {
            out.add(action("sell", Component.translatable("action.colonie.sell"),
                    Component.translatable("action.colonie.sell.tip", (int) Math.round(HONEST_RATE * market(p, npc) * 100))
                            .append("\n").append(fr.colonie.world.Caravans.marketLine(p.serverLevel(), npc.getTownHall()))));
        }
        if (r.fence() && status != Outlaw.HONEST) {
            out.add(action("fence", Component.translatable("action.colonie.fence"),
                    Component.translatable("action.colonie.fence.tip", (int) (FENCE_RATE * 100))));
        }
        if (status != Outlaw.HONEST && !prof.jailed()) {
            if (r.role() == NpcRole.CHEF) {
                out.add(action("fine", Component.translatable("action.colonie.fine", fine(prof)),
                        Component.translatable("action.colonie.fine.tip")));
            }
            if ((r.role() == NpcRole.CHEF || r.role() == NpcRole.PRIEST) && !prof.pilgrim()) {
                NpcRecord pope = pope(p.serverLevel());
                out.add(action("pilgrim", Component.translatable("action.colonie.pilgrim"),
                        Component.translatable("action.colonie.pilgrim.tip", popeTown(p.serverLevel(), pope), PILGRIM_DAYS)));
            }
            if (r.role() == NpcRole.POPE && prof.pilgrim()) {
                out.add(action("absolve", Component.translatable("action.colonie.absolve"),
                        Component.translatable("action.colonie.absolve.tip")));
            }
        }
        return out;
    }

    /** Les prix du marché de la ville de ce PNJ (1 : normaux). */
    private static double market(ServerPlayer p, ColonistEntity npc) {
        return fr.colonie.world.Caravans.priceFactor(p.serverLevel(), npc.getTownHall());
    }

    /** Lignes ajoutées à la fiche : le cours du marché chez la guilde marchande ; seul un brigand reconnaît le receleur. */
    public static void infoLines(ServerPlayer p, ColonistEntity npc, List<Component> lines) {
        if (npc.record().role() == NpcRole.MERCHANT_MASTER) {
            lines.add(fr.colonie.world.Caravans.marketLine(p.serverLevel(), npc.getTownHall()));
            lines.add(fr.colonie.colony.Seasons.stockLine(p.serverLevel(), npc.getTownHall()));
        }
        if (npc.record().fence() && PlayerData.isBrigand(p)) {
            lines.add(Component.translatable("npc.colonie.fence_line").withStyle(ChatFormatting.DARK_PURPLE));
        }
    }

    /** Une action de justice ou de commerce ; false si ce n'en est pas une. */
    public static boolean handle(ServerPlayer p, ColonistEntity npc, String a) {
        NpcRecord r = npc.record();
        PlayerProfile prof = PlayerData.get(p);
        int status = Outlaw.status(prof);
        switch (a) {
            case "sell" -> {
                if (r.role() == NpcRole.MERCHANT_MASTER) sell(p, npc, false);
            }
            case "fence" -> {
                if (r.fence() && status != Outlaw.HONEST) sell(p, npc, true);
            }
            case "fine" -> {
                if (r.role() != NpcRole.CHEF || status == Outlaw.HONEST) return true;
                int cost = fine(prof);
                if (!fr.colonie.social.Guilds.pay(p, cost)) return true;
                r.addCoins(cost * 10L);
                p.sendSystemMessage(Component.translatable("msg.colonie.fine_paid", cost, r.fullName()).withStyle(ChatFormatting.GREEN));
                Outlaw.pardon(p);
                p.serverLevel().playSound(null, npc.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 1f, 1f);
            }
            case "pilgrim" -> {
                if ((r.role() != NpcRole.CHEF && r.role() != NpcRole.PRIEST) || status == Outlaw.HONEST || prof.pilgrim()) return true;
                ServerLevel level = p.serverLevel();
                NpcRecord pope = pope(level);
                if (pope == null) {
                    p.sendSystemMessage(Component.translatable("msg.colonie.pilgrim_no_pope").withStyle(ChatFormatting.GRAY));
                    return true;
                }
                if (Math.sqrt(pope.hall().distSqr(p.blockPosition())) < PILGRIM_DISTANCE) {
                    p.sendSystemMessage(Component.translatable("msg.colonie.pilgrim_too_close", popeTown(level, pope), PILGRIM_DISTANCE)
                            .withStyle(ChatFormatting.GRAY));
                    return true;
                }
                prof.setPilgrimage(p.blockPosition().asLong(), day(level) + PILGRIM_DAYS);
                p.sendSystemMessage(Component.translatable("msg.colonie.pilgrim_start", r.firstName(), popeTown(level, pope), PILGRIM_DAYS)
                        .withStyle(ChatFormatting.YELLOW));
                level.playSound(null, npc.blockPosition(), SoundEvents.BELL_BLOCK, SoundSource.NEUTRAL, 0.8f, 1.2f);
            }
            case "absolve" -> {
                if (r.role() != NpcRole.POPE || !prof.pilgrim()) return true;
                double walked = Math.sqrt(BlockPos.of(prof.pilgrimFrom()).distSqr(p.blockPosition()));
                if (walked < PILGRIM_DISTANCE) {
                    p.sendSystemMessage(Component.translatable("msg.colonie.pilgrim_too_close", popeTown(p.serverLevel(), r), PILGRIM_DISTANCE)
                            .withStyle(ChatFormatting.GRAY));
                    return true;
                }
                prof.setPilgrimage(0, 0);
                p.sendSystemMessage(Component.translatable("msg.colonie.absolved", r.fullName()).withStyle(ChatFormatting.GOLD));
                Outlaw.pardon(p);
                p.serverLevel().playSound(null, npc.blockPosition(), SoundEvents.BELL_RESONATE, SoundSource.NEUTRAL, 1f, 1f);
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    private static void sell(ServerPlayer p, ColonistEntity npc, boolean fence) {
        ItemStack held = p.getMainHandItem();
        NpcRecord r = npc.record();
        if (held.isEmpty() || held.is(Items.EMERALD) || held.is(Items.GOLD_NUGGET)) {
            p.sendSystemMessage(Component.translatable("msg.colonie.sell_nothing").withStyle(ChatFormatting.GRAY));
            return;
        }
        if (!fence && isStolen(held)) {
            p.sendSystemMessage(Component.translatable("msg.colonie.sell_stolen", r.firstName()).withStyle(ChatFormatting.RED));
            p.serverLevel().playSound(null, npc.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.NEUTRAL, 1f, 1f);
            return;
        }
        int em = offer(held, (fence ? FENCE_RATE : HONEST_RATE) * market(p, npc));
        if (em < 1) {
            p.sendSystemMessage(Component.translatable("msg.colonie.sell_worthless", r.firstName()).withStyle(ChatFormatting.GRAY));
            return;
        }
        Component what = held.getHoverName();
        int count = held.getCount();
        p.getInventory().removeItem(held);
        ItemStack pay = new ItemStack(Items.EMERALD, Math.min(64, em));
        if (!p.getInventory().add(pay)) p.drop(pay, false);
        p.sendSystemMessage(Component.translatable(fence ? "msg.colonie.fence_ok" : "msg.colonie.sell_ok", r.firstName(), count, what, em)
                .withStyle(fence ? ChatFormatting.DARK_PURPLE : ChatFormatting.GREEN));
        p.serverLevel().playSound(null, npc.blockPosition(), SoundEvents.VILLAGER_TRADE, SoundSource.NEUTRAL, 1f, 1f);
    }

    /** L'amende du prévôt : plus lourde pour un meurtrier. */
    public static int fine(PlayerProfile p) {
        return p.blood() > 0 ? 20 + p.blood() / 2 + p.larceny() / 10 : 1 + p.larceny() / 10;
    }

    @Nullable
    public static NpcRecord pope(ServerLevel level) {
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (r.role() == NpcRole.POPE && r.status() == NpcRecord.Status.VIVANT && r.hall() != null) return r;
        }
        return null;
    }

    private static String popeTown(ServerLevel level, @Nullable NpcRecord pope) {
        if (pope == null) return "?";
        ColonyData.Colony c = ColonyData.get(level).colony(pope.hall());
        return c == null ? "?" : ColonyData.displayName(c);
    }

    static long day(ServerLevel level) {
        return ColonieCalendar.get(level.getServer()).totalTicks() / ColonieCalendar.TICKS_PER_DAY;
    }

    /** Un nouveau crime, ou un voyage en caravane : le pèlerinage ne compte plus. */
    public static void breakPilgrimage(ServerPlayer p, String why) {
        PlayerProfile prof = PlayerData.get(p);
        if (!prof.pilgrim()) return;
        prof.setPilgrimage(0, 0);
        p.sendSystemMessage(Component.translatable(why).withStyle(ChatFormatting.GRAY));
    }

    // ================================================================ le receleur

    /** Une fois par minute : chaque ville d'au moins dix habitants a son receleur, un habitant parmi d'autres. */
    public static void tickFences(ServerLevel level) {
        ColonyData data = ColonyData.get(level);
        long now = ColonieCalendar.get(level.getServer()).totalTicks();
        Map<BlockPos, Integer> size = new HashMap<>();
        Map<BlockPos, Boolean> has = new HashMap<>();
        Map<BlockPos, List<NpcRecord>> free = new HashMap<>();
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (r.status() != NpcRecord.Status.VIVANT || r.hall() == null) continue;
            size.merge(r.hall(), 1, Integer::sum);
            if (r.fence()) has.put(r.hall(), true);
            else if (fr.colonie.world.Wanderers.free(r, now)) free.computeIfAbsent(r.hall(), h -> new ArrayList<>()).add(r);
        }
        for (Map.Entry<BlockPos, Integer> e : size.entrySet()) {
            BlockPos hall = e.getKey();
            ColonyData.Colony c = data.colony(hall);
            if (c == null || !c.npcOwned || e.getValue() < fr.colonie.world.Wanderers.MIN_TOWN || has.containsKey(hall)) continue;
            List<NpcRecord> pool = free.get(hall);
            if (pool == null || pool.isEmpty()) continue;
            NpcRecord f = pool.get(level.random.nextInt(pool.size()));
            f.setFence(true);
            NpcRegistry.get(level.getServer()).setDirty();
            ColonieMod.LOGGER.info("Receleur de {} : {}", ColonyData.displayName(c), f.fullName());
        }
    }

    /** La rumeur qui court chez les brigands : le receleur le plus proche. */
    public static void rumor(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        NpcRecord best = null;
        double bd = Double.MAX_VALUE;
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (!r.fence() || r.status() != NpcRecord.Status.VIVANT || r.hall() == null) continue;
            double d = r.hall().distSqr(p.blockPosition());
            if (d < bd) {
                bd = d;
                best = r;
            }
        }
        if (best == null) return;
        ColonyData.Colony c = ColonyData.get(level).colony(best.hall());
        p.sendSystemMessage(Component.translatable(best.female() ? "msg.colonie.fence_rumor_f" : "msg.colonie.fence_rumor", c == null ? "?" : ColonyData.displayName(c), best.fullName())
                .withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.ITALIC));
    }

    // ================================================================ la prison

    /**
     * Un brigand terrassé par un garde (ou un chasseur de primes) : il ne meurt pas, il est jeté au cachot.
     *
     * @return true si le joueur est capturé (sa mort est alors annulée)
     */
    public static boolean capture(ServerPlayer p, ColonistEntity captor) {
        PlayerProfile prof = PlayerData.get(p);
        if (Outlaw.status(prof) == Outlaw.HONEST || prof.jailed()) return false;
        BlockPos hall = captor.record().hunting() != null ? captor.record().hall() : captor.getTownHall();
        ServerLevel level = p.serverLevel();
        ColonyData.Colony c = ColonyData.get(level).colony(hall);
        if (c == null || !c.npcOwned) return false;
        BlockPos cell = cell(level, hall);
        p.setHealth(Math.max(4f, p.getMaxHealth() / 3));
        p.clearFire();
        p.removeAllEffects();
        // les gardes cessent de frapper
        for (Mob m : level.getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(32), m -> m.getTarget() == p)) m.setTarget(null);
        // la marchandise volée est saisie
        int seized = 0;
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && isStolen(s)) {
                seized += s.getCount();
                inv.setItem(i, ItemStack.EMPTY);
            }
        }
        long ticks = prof.blood() > 0 ? 2400 + prof.blood() * 40L : 1200 + prof.larceny() * 20L;
        int fineCost = Math.max(2, fine(prof) / 2);
        prof.setPilgrimage(0, 0);
        prof.setJail(level.getGameTime() + ticks, cell.asLong(), hall.asLong(), fineCost);
        p.teleportTo(level, cell.getX() + 0.5, cell.getY(), cell.getZ() + 0.5, p.getYRot(), p.getXRot());
        p.sendSystemMessage(Component.translatable(captor.record().hunting() != null ? "msg.colonie.jailed_hunter" : "msg.colonie.jailed",
                        ColonyData.displayName(c), ticks / 1200 + 1)
                .withStyle(ChatFormatting.RED));
        if (seized > 0) p.sendSystemMessage(Component.translatable("msg.colonie.jail_seized", seized).withStyle(ChatFormatting.GRAY));
        p.sendSystemMessage(Component.translatable("msg.colonie.jail_fine", fineCost).withStyle(Style.EMPTY.withColor(ChatFormatting.GOLD)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/colonie prison payer"))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.translatable("msg.colonie.jail_fine.hover")))));
        level.playSound(null, cell, SoundEvents.IRON_DOOR_CLOSE, SoundSource.PLAYERS, 1f, 0.8f);
        fr.colonie.world.Wanderers.tellNear(level, hall, 160,
                Component.translatable("msg.colonie.jail_news", p.getDisplayName(), ColonyData.displayName(c)).withStyle(ChatFormatting.GRAY));
        ColonieMod.LOGGER.info("{} jeté au cachot de {}", p.getName().getString(), ColonyData.displayName(c));
        return true;
    }

    /** Le cachot d'une ville : une petite salle voûtée creusée sous l'hôtel de ville (bâtie une fois, hors de vue). */
    public static BlockPos cell(ServerLevel level, BlockPos hall) {
        BlockPos c = new BlockPos(hall.getX(), Math.max(hall.getY() - 12, level.getMinBuildHeight() + 2), hall.getZ());
        BlockState wall = Blocks.STONE_BRICKS.defaultBlockState();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -1; dy <= 3; dy++) {
                    BlockPos q = c.offset(dx, dy, dz);
                    boolean shell = Math.abs(dx) == 2 || Math.abs(dz) == 2 || dy == -1 || dy == 3;
                    BlockState want = !shell ? Blocks.AIR.defaultBlockState() : dy == -1 ? Blocks.COBBLESTONE.defaultBlockState() : wall;
                    if (!level.getBlockState(q).equals(want)) level.setBlock(q, want, 2);
                }
            }
        }
        // une paillasse, une lanterne
        level.setBlock(c.offset(-1, 0, -1), Blocks.HAY_BLOCK.defaultBlockState(), 2);
        level.setBlock(c.offset(1, 0, 1), Blocks.LANTERN.defaultBlockState(), 2);
        return c;
    }

    /** Une fois par seconde pour un joueur emprisonné : peine purgée, ou évasion. */
    public static void tickJail(ServerPlayer p, PlayerProfile prof) {
        if (!prof.jailed()) return;
        ServerLevel level = p.serverLevel();
        BlockPos cell = BlockPos.of(prof.jailCell());
        if (p.blockPosition().distSqr(cell) > 6 * 6) {
            // évadé (ou mort) : la justice le cherche toujours
            prof.setJail(0, 0, 0, 0);
            if (p.isAlive()) {
                p.sendSystemMessage(Component.translatable("msg.colonie.jail_escaped").withStyle(ChatFormatting.DARK_RED));
                prof.setLarceny(Math.min(200, prof.larceny() + Outlaw.THEFT));
            }
            return;
        }
        if (level.getGameTime() >= prof.jailUntil()) release(p, prof, "msg.colonie.jail_served");
    }

    /** Payer l'amende depuis le cachot (commande cliquable). */
    public static int payJail(ServerPlayer p) {
        PlayerProfile prof = PlayerData.get(p);
        if (!prof.jailed()) {
            p.sendSystemMessage(Component.translatable("msg.colonie.jail_not").withStyle(ChatFormatting.GRAY));
            return 0;
        }
        if (!fr.colonie.social.Guilds.pay(p, prof.jailFine())) return 0;
        release(p, prof, "msg.colonie.jail_paid");
        return 1;
    }

    private static void release(ServerPlayer p, PlayerProfile prof, String msg) {
        ServerLevel level = p.serverLevel();
        BlockPos hall = BlockPos.of(prof.jailHall());
        prof.setJail(0, 0, 0, 0);
        BlockPos out = fr.colonie.social.NpcActions.safeSpot(level, hall);
        p.teleportTo(level, out.getX() + 0.5, out.getY(), out.getZ() + 0.5, p.getYRot(), p.getXRot());
        p.sendSystemMessage(Component.translatable(msg).withStyle(ChatFormatting.GREEN));
        Outlaw.pardon(p);
        level.playSound(null, out, SoundEvents.IRON_DOOR_OPEN, SoundSource.PLAYERS, 1f, 1f);
    }

    /** L'auteur d'un coup : un garde d'une ville de PNJ, ou un chasseur de primes. */
    @Nullable
    public static ColonistEntity captor(@Nullable Entity e) {
        if (!(e instanceof ColonistEntity c) || c.isDowned()) return null;
        if (c.record().hunting() != null) return c;
        if (!c.isGuard()) return null;
        ColonyData.Colony col = c.colony();
        return col != null && col.npcOwned ? c : null;
    }
}
