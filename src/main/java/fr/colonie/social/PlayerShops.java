package fr.colonie.social;

import fr.colonie.ColonieMod;
import fr.colonie.ai.WorkSite;
import fr.colonie.ai.JobRules;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcInteractions;
import fr.colonie.npc.NpcRecord;
import fr.colonie.player.PlayerData;
import fr.colonie.player.PlayerProfile;
import fr.colonie.player.Status;
import fr.colonie.player.Title;
import fr.colonie.time.ColonieCalendar;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent.ServerTickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * La boutique du joueur. Accroupi, une émeraude en main, clic droit sur un coffre ou un tonneau : c'est désormais
 * votre échoppe. Les habitants des villes proches viennent y acheter ce que vous y rangez (pain, outils, minerais…)
 * et paient de leur propre bourse : les pièces tombent dans le coffre. Plus votre réputation est bonne dans ces
 * villes, plus les clients sont nombreux. Des lits tout près en font une auberge : des voyageurs y passent la nuit.
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class PlayerShops extends SavedData {
    private static final String NAME = "colonie_shops";
    /** Distance maximale entre la boutique et la ville d'où viennent les clients. */
    public static final int REACH = 128;
    public static final int MAX_SHOPS = 3;
    /** Un client passe peut-être toutes les 30 secondes. */
    private static final int PERIOD = 600;
    /** Le prix demandé : un quart de plus que la valeur de l'objet, comme les marchands. */
    private static final double MARKUP = 1.25;

    public static final class Shop {
        public BlockPos pos;
        public UUID owner;
        public long earned;
        public int sales;
        public long lastNight = -1;

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("pos", pos.asLong());
            t.putUUID("owner", owner);
            t.putLong("earned", earned);
            t.putInt("sales", sales);
            t.putLong("night", lastNight);
            return t;
        }

        static Shop load(CompoundTag t) {
            Shop s = new Shop();
            s.pos = BlockPos.of(t.getLong("pos"));
            s.owner = t.getUUID("owner");
            s.earned = t.getLong("earned");
            s.sales = t.getInt("sales");
            s.lastNight = t.getLong("night");
            return s;
        }
    }

    private final List<Shop> shops = new ArrayList<>();

    public static PlayerShops get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(new SavedData.Factory<>(PlayerShops::new, PlayerShops::load, null), NAME);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag l = new ListTag();
        for (Shop s : shops) l.add(s.save());
        tag.put("shops", l);
        return tag;
    }

    public static PlayerShops load(CompoundTag tag, HolderLookup.Provider registries) {
        PlayerShops d = new PlayerShops();
        for (Tag t : tag.getList("shops", Tag.TAG_COMPOUND)) d.shops.add(Shop.load((CompoundTag) t));
        return d;
    }

    @Nullable
    public Shop at(BlockPos pos) {
        for (Shop s : shops) if (s.pos.equals(pos)) return s;
        return null;
    }

    // ================================================================ ouvrir, fermer

    @SubscribeEvent
    public static void onClick(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!p.isShiftKeyDown() || !event.getItemStack().is(Items.EMERALD)) return;
        ServerLevel level = p.serverLevel();
        if (level != level.getServer().overworld()) return;
        BlockEntity be = level.getBlockEntity(event.getPos());
        if (!(be instanceof ChestBlockEntity) && !(be instanceof BarrelBlockEntity)) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        toggle(p, level, event.getPos().immutable());
    }

    private static void toggle(ServerPlayer p, ServerLevel level, BlockPos pos) {
        PlayerShops data = get(level);
        Shop s = data.at(pos);
        if (s != null) {
            if (!s.owner.equals(p.getUUID())) {
                p.displayClientMessage(Component.translatable("msg.colonie.shop_not_yours"), true);
                return;
            }
            data.shops.remove(s);
            data.setDirty();
            p.sendSystemMessage(Component.translatable("msg.colonie.shop_closed", s.sales, s.earned).withStyle(ChatFormatting.YELLOW));
            return;
        }
        long mine = data.shops.stream().filter(x -> x.owner.equals(p.getUUID())).count();
        if (mine >= MAX_SHOPS) {
            p.sendSystemMessage(Component.translatable("msg.colonie.shop_max", MAX_SHOPS).withStyle(ChatFormatting.YELLOW));
            return;
        }
        List<ColonyData.Colony> towns = towns(level, pos);
        if (towns.isEmpty()) {
            p.sendSystemMessage(Component.translatable("msg.colonie.shop_no_town", REACH).withStyle(ChatFormatting.RED));
            return;
        }
        s = new Shop();
        s.pos = pos;
        s.owner = p.getUUID();
        data.shops.add(s);
        data.setDirty();
        level.playSound(null, pos, SoundEvents.VILLAGER_CELEBRATE, SoundSource.BLOCKS, 1f, 1f);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, pos.getX() + 0.5, pos.getY() + 1.2, pos.getZ() + 0.5, 15, 0.4, 0.3, 0.4, 0);
        int pct = (int) Math.round(chance(level, s, p) * 100);
        Status.notice(p, Component.translatable("status.colonie.shop_open"), true);
        p.sendSystemMessage(Component.translatable("msg.colonie.shop_open", ColonyData.displayName(towns.get(0)), pct, beds(level, pos))
                .withStyle(ChatFormatting.GREEN));
    }

    /** Les villes assez proches pour que leurs habitants viennent à la boutique (la plus proche d'abord). */
    private static List<ColonyData.Colony> towns(ServerLevel level, BlockPos pos) {
        ColonyData data = ColonyData.get(level);
        List<ColonyData.Colony> out = new ArrayList<>();
        for (BlockPos h : data.townHalls()) {
            ColonyData.Colony c = data.colony(h);
            if (c != null && h.distSqr(pos) < (double) REACH * REACH) out.add(c);
        }
        out.sort(java.util.Comparator.comparingDouble(c -> c.hall.distSqr(pos)));
        return out;
    }

    /** Réputation du marchand dans la ville (dans sa propre colonie, on le connaît bien). */
    private static int reputation(ColonyData.Colony c, UUID owner) {
        return owner.equals(c.owner) ? 50 : c.reputationOf(owner);
    }

    /** Chance qu'un client passe à chaque visite possible : la réputation fait tout, la guilde des marchands aide. */
    private static double chance(ServerLevel level, Shop s, @Nullable ServerPlayer owner) {
        int rep = -100;
        for (ColonyData.Colony c : towns(level, s.pos)) rep = Math.max(rep, reputation(c, s.owner));
        double ch = 0.2 + rep / 250.0;
        if (owner != null) {
            PlayerProfile prof = PlayerData.get(owner);
            if (prof.guildMember(Guilds.MERCHANT)) ch += 0.1 + 0.05 * Guilds.rank(prof, Guilds.MERCHANT);
            if (prof.hasTitle(Title.MERCHANT_FRIEND)) ch += 0.1;
        }
        return Math.max(0.05, Math.min(0.95, ch));
    }

    private static int beds(ServerLevel level, BlockPos pos) {
        int n = 0;
        for (BlockPos b : BlockPos.betweenClosed(pos.offset(-6, -2, -6), pos.offset(6, 3, 6))) {
            var st = level.getBlockState(b);
            if (st.getBlock() instanceof BedBlock && st.getValue(BedBlock.PART) == net.minecraft.world.level.block.state.properties.BedPart.HEAD) n++;
        }
        return Math.min(4, n);
    }

    // ================================================================ les clients

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        ServerLevel level = event.getServer().overworld();
        long t = level.getGameTime();
        if (t % 100 != 37) return;
        PlayerShops data = get(level);
        if (data.shops.isEmpty()) return;
        long day = ColonieCalendar.get(level.getServer()).totalTicks() / ColonieCalendar.TICKS_PER_DAY;
        boolean night = (level.getDayTime() % 24000L) >= 13000 && (level.getDayTime() % 24000L) < 23000;
        for (Shop s : new ArrayList<>(data.shops)) {
            if (!level.isLoaded(s.pos)) continue;
            Container c = WorkSite.container(level, s.pos);
            if (c == null) { // le coffre a disparu : la boutique ferme
                data.shops.remove(s);
                data.setDirty();
                continue;
            }
            // chaque boutique a son propre rythme
            if ((t + (s.pos.asLong() & 0xFFFF) * 100) % PERIOD >= 100) continue;
            ServerPlayer owner = level.getServer().getPlayerList().getPlayer(s.owner);
            double ch = chance(level, s, owner) * (night ? 0.3 : 1);
            if (level.random.nextDouble() < ch) customer(level, data, s, c, owner);
            if (night && s.lastNight != day) {
                s.lastNight = day;
                data.setDirty();
                inn(level, data, s, c, owner);
            }
        }
    }

    /** Un habitant d'une ville proche vient acheter (s'il en a les moyens). */
    private static void customer(ServerLevel level, PlayerShops data, Shop s, Container c, @Nullable ServerPlayer owner) {
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack st = c.getItem(i);
            if (st.isEmpty() || NpcInteractions.moneyValue(st) > 0 || st.has(DataComponents.CUSTOM_DATA)) continue;
            slots.add(i);
            if (JobRules.isFood(st)) slots.add(i); // on vient surtout pour manger
        }
        if (slots.isEmpty()) return;
        ItemStack sample = c.getItem(slots.get(level.random.nextInt(slots.size()))).copy();
        int unit = Math.max(1, (int) Math.ceil(Economy.price(sample) * MARKUP));
        int want = JobRules.isFood(sample) ? 1 + level.random.nextInt(4) : sample.getMaxStackSize() > 1 ? 1 + level.random.nextInt(2) : 1;
        want = Math.min(want, Economy.count(c, x -> ItemStack.isSameItemSameComponents(x, sample)));
        NpcRecord buyer = null;
        ColonyData.Colony from = null;
        long now = ColonieCalendar.get(level.getServer()).totalTicks();
        for (int tries = 0; tries < 6 && buyer == null; tries++) {
            List<ColonyData.Colony> towns = towns(level, s.pos);
            if (towns.isEmpty()) return;
            ColonyData.Colony town = towns.get(level.random.nextInt(towns.size()));
            List<NpcRecord> people = WorkSite.members(level, town.hall);
            if (people.isEmpty()) continue;
            NpcRecord r = people.get(level.random.nextInt(people.size()));
            if (r.status() != NpcRecord.Status.VIVANT || r.stage(now) != NpcRecord.LifeStage.ADULTE || r.companion() != null
                    || r.caravan() != 0 || r.coins() < unit || s.owner.equals(r.id())) continue;
            buyer = r;
            from = town;
        }
        if (buyer == null) return;
        int n = (int) Math.min(want, buyer.coins() / unit);
        if (n <= 0) return;
        ItemStack got = Economy.take(c, x -> ItemStack.isSameItemSameComponents(x, sample), n);
        if (got.isEmpty()) return;
        int paid = unit * got.getCount();
        buyer.addCoins(-paid);
        // la marchandise part avec lui (dans son sac s'il est là, sinon il la rapporte chez lui)
        if (level.getEntity(buyer.id()) instanceof ColonistEntity body) {
            ItemStack rest = body.getInventory().addItem(got);
            if (!rest.isEmpty()) buyer.pending().add(rest);
        } else {
            buyer.pending().add(got);
        }
        cash(level, s, c, paid);
        s.sales++;
        s.earned += paid;
        data.setDirty();
        if (s.sales % 5 == 0) from.addReputation(s.owner, 1); // un bon commerce se fait connaître
        ColonyData.get(level).markDirty();
        level.playSound(null, s.pos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.BLOCKS, 0.6f, 1.4f);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, s.pos.getX() + 0.5, s.pos.getY() + 1.1, s.pos.getZ() + 0.5, 6, 0.3, 0.2, 0.3, 0);
        if (owner != null) {
            reward(owner, paid);
            Component msg = Component.translatable("msg.colonie.shop_sale", buyer.fullName(), got.getCount(), got.getHoverName(), paid);
            if (owner.distanceToSqr(s.pos.getX(), s.pos.getY(), s.pos.getZ()) < 48 * 48) owner.displayClientMessage(msg.copy().withStyle(ChatFormatting.GOLD), true);
            else if (s.sales % 10 == 0) owner.sendSystemMessage(Component.translatable("msg.colonie.shop_news", s.sales, s.earned).withStyle(ChatFormatting.GOLD));
        }
    }

    /** Une nuit à l'auberge : chaque lit près de la boutique peut accueillir un voyageur qui paie sa chambre. */
    private static void inn(ServerLevel level, PlayerShops data, Shop s, Container c, @Nullable ServerPlayer owner) {
        int beds = beds(level, s.pos);
        if (beds == 0) return;
        int guests = 0, earned = 0;
        double ch = chance(level, s, owner);
        long now = ColonieCalendar.get(level.getServer()).totalTicks();
        List<ColonyData.Colony> towns = towns(level, s.pos);
        for (int b = 0; b < beds && !towns.isEmpty(); b++) {
            if (level.random.nextDouble() > ch) continue;
            ColonyData.Colony town = towns.get(level.random.nextInt(towns.size()));
            List<NpcRecord> people = WorkSite.members(level, town.hall);
            if (people.isEmpty()) continue;
            NpcRecord r = people.get(level.random.nextInt(people.size()));
            int price = 4;
            if (r.status() != NpcRecord.Status.VIVANT || r.stage(now) != NpcRecord.LifeStage.ADULTE || r.coins() < price) continue;
            r.addCoins(-price);
            earned += price;
            guests++;
        }
        if (guests == 0) return;
        cash(level, s, c, earned);
        s.earned += earned;
        data.setDirty();
        if (owner != null) {
            reward(owner, earned);
            owner.sendSystemMessage(Component.translatable("msg.colonie.inn_night", guests, earned).withStyle(ChatFormatting.GOLD));
        }
    }

    /** Les pièces vont dans le coffre (émeraudes et pépites) ; ce qui ne rentre pas tombe à côté. */
    private static void cash(ServerLevel level, Shop s, Container c, int coins) {
        List<ItemStack> money = new ArrayList<>();
        if (coins / 10 > 0) money.add(new ItemStack(Items.EMERALD, coins / 10));
        if (coins % 10 > 0) money.add(new ItemStack(Items.GOLD_NUGGET, coins % 10));
        for (ItemStack m : money) {
            ItemStack rest = Economy.insert(c, m);
            if (!rest.isEmpty()) {
                level.addFreshEntity(new ItemEntity(level, s.pos.getX() + 0.5, s.pos.getY() + 1.2, s.pos.getZ() + 0.5, rest));
            }
        }
    }

    /** Le marchand progresse : points de la guilde des marchands, commerce compté pour ses titres. */
    private static void reward(ServerPlayer owner, int coins) {
        PlayerProfile prof = PlayerData.get(owner);
        prof.addTrade();
        if (prof.guildMember(Guilds.MERCHANT) && owner.getRandom().nextInt(20) < coins) Guilds.addPoints(owner, Guilds.MERCHANT, 1);
        Status.checkTitles(owner);
    }

    /** Pour la fiche d'aide : les boutiques d'un joueur. */
    public static List<Shop> of(ServerLevel level, UUID owner) {
        List<Shop> out = new ArrayList<>();
        for (Shop s : get(level).shops) if (s.owner.equals(owner)) out.add(s);
        return out;
    }
}
