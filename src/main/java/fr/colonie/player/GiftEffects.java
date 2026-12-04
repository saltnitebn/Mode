package fr.colonie.player;

import fr.colonie.ColonieMod;
import fr.colonie.npc.ColonistEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.NonNullList;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

import java.util.ArrayList;
import java.util.List;

/** Les effets des dons (sac sans fond, seconde vie, chance divine) et le compte des monstres tués. */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class GiftEffects {
    private GiftEffects() {}

    private static final String BAG_KEY = "colonie_bag";
    public static final int BAG_SIZE = 54;

    // ---------- sac sans fond ----------

    /** Le sac : son contenu vit dans les données du joueur, rangé à chaque fermeture. */
    private static final class Bag extends SimpleContainer {
        private final ServerPlayer owner;

        Bag(ServerPlayer owner) {
            super(BAG_SIZE);
            this.owner = owner;
            NonNullList<ItemStack> items = NonNullList.withSize(BAG_SIZE, ItemStack.EMPTY);
            ContainerHelper.loadAllItems(owner.getPersistentData().getCompound(BAG_KEY), items, owner.registryAccess());
            for (int i = 0; i < BAG_SIZE; i++) setItem(i, items.get(i));
        }

        void store() {
            NonNullList<ItemStack> items = NonNullList.withSize(BAG_SIZE, ItemStack.EMPTY);
            for (int i = 0; i < BAG_SIZE; i++) items.set(i, getItem(i));
            owner.getPersistentData().put(BAG_KEY, ContainerHelper.saveAllItems(new CompoundTag(), items, owner.registryAccess()));
        }

        @Override
        public void setChanged() {
            super.setChanged();
            store();
        }

        @Override
        public void stopOpen(Player player) {
            super.stopOpen(player);
            store();
            player.level().playSound(null, player.blockPosition(), SoundEvents.ENDER_CHEST_CLOSE, SoundSource.PLAYERS, 0.6f, 1.4f);
        }
    }

    static void openBag(ServerPlayer p) {
        Bag bag = new Bag(p);
        p.openMenu(new SimpleMenuProvider((id, inv, pl) -> ChestMenu.sixRows(id, inv, bag), Component.translatable("gift.colonie.void_bag")));
        p.level().playSound(null, p.blockPosition(), SoundEvents.ENDER_CHEST_OPEN, SoundSource.PLAYERS, 0.6f, 1.4f);
    }

    /** Le sac ne tombe pas à la mort : il suit le joueur dans sa nouvelle vie. */
    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        CompoundTag bag = event.getOriginal().getPersistentData().getCompound(BAG_KEY);
        if (!bag.isEmpty()) event.getEntity().getPersistentData().put(BAG_KEY, bag.copy());
    }

    // ---------- seconde vie ----------

    /** Après la capture par les gardes (priorité normale) : un coup mortel par jour laisse en vie. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        PlayerProfile p = PlayerData.get(sp);
        if (!p.hasGift(Gift.SECOND_LIFE)) return;
        long day = sp.level().getDayTime() / 24000L;
        if (p.secondLifeDay() == day) return;
        p.setSecondLifeDay(day);
        event.setCanceled(true);
        sp.setHealth(sp.getMaxHealth() / 2);
        sp.removeAllEffects();
        sp.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 900, 1));
        sp.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 100, 1));
        sp.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 800, 0));
        sp.serverLevel().playSound(null, sp.blockPosition(), SoundEvents.TOTEM_USE, SoundSource.PLAYERS, 1f, 1f);
        sp.serverLevel().sendParticles(ParticleTypes.TOTEM_OF_UNDYING, sp.getX(), sp.getY() + 1, sp.getZ(), 60, 0.5, 1, 0.5, 0.4);
        Status.notice(sp, Component.translatable("gift.colonie.second_life.used"), true);
        sp.sendSystemMessage(Component.translatable("gift.colonie.second_life.used.chat").withStyle(ChatFormatting.GOLD));
    }

    // ---------- monstres tués, chance divine ----------

    @SubscribeEvent
    public static void onKill(LivingDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (dead.level().isClientSide || !(event.getSource().getEntity() instanceof ServerPlayer sp)) return;
        if (!(dead instanceof Enemy) || dead instanceof ColonistEntity) return;
        PlayerProfile p = PlayerData.get(sp);
        p.addKill();
        if (p.kills() % 10 == 0) p.markDirty();
        Status.checkTitles(sp);
    }

    /** Chance divine : une fois sur quatre, le butin d'une créature tuée tombe en double. */
    @SubscribeEvent
    public static void onDrops(LivingDropsEvent event) {
        LivingEntity dead = event.getEntity();
        if (dead instanceof Player || dead instanceof ColonistEntity) return;
        if (!(event.getSource().getEntity() instanceof ServerPlayer sp) || !PlayerData.get(sp).hasGift(Gift.FORTUNE)) return;
        if (sp.getRandom().nextFloat() >= 0.25f) return;
        List<ItemEntity> extra = new ArrayList<>();
        for (ItemEntity ie : event.getDrops()) {
            extra.add(new ItemEntity(dead.level(), ie.getX(), ie.getY(), ie.getZ(), ie.getItem().copy()));
        }
        event.getDrops().addAll(extra);
        if (!extra.isEmpty()) {
            sp.serverLevel().sendParticles(ParticleTypes.HAPPY_VILLAGER, dead.getX(), dead.getY() + 0.5, dead.getZ(), 8, 0.3, 0.3, 0.3, 0);
        }
    }
}
