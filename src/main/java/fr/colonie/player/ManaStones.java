package fr.colonie.player;

import fr.colonie.ColonieMod;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.skills.Skill;
import fr.colonie.social.GuildCard;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;

/**
 * Les pierres magiques : la magie qui animait un monstre, cristallisée à sa mort (rien ne se crée). Plus le
 * monstre était fort, plus la pierre est grosse. On s'en sert pour retrouver du mana (clic droit), pour
 * enchanter un objet (accroupi, l'objet dans l'autre main), ou on les vend à la guilde des aventuriers.
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class ManaStones {
    private ManaStones() {}

    private static final String KEY = "colonie_mana_stone";

    public enum Tier {
        SMALL("small", Items.AMETHYST_SHARD, 10, 5, 2),
        MEDIUM("medium", Items.PRISMARINE_CRYSTALS, 30, 15, 8),
        LARGE("large", Items.ECHO_SHARD, 100, 30, 30);

        public final String id;
        final Item item;
        public final int mana, enchantLevel, price;

        Tier(String id, Item item, int mana, int enchantLevel, int price) {
            this.id = id;
            this.item = item;
            this.mana = mana;
            this.enchantLevel = enchantLevel;
            this.price = price;
        }
    }

    public static ItemStack stone(Tier t, int count) {
        ItemStack s = new ItemStack(t.item, count);
        s.set(DataComponents.CUSTOM_NAME, Component.translatable("stone.colonie." + t.id)
                .withStyle(t == Tier.LARGE ? ChatFormatting.LIGHT_PURPLE : t == Tier.MEDIUM ? ChatFormatting.AQUA : ChatFormatting.GREEN));
        s.set(DataComponents.LORE, new ItemLore(List.of(
                Component.translatable("stone.colonie.lore").withStyle(ChatFormatting.GRAY),
                Component.translatable("stone.colonie.use", t.mana).withStyle(ChatFormatting.DARK_AQUA),
                Component.translatable("stone.colonie.enchant", t.enchantLevel).withStyle(ChatFormatting.DARK_AQUA),
                Component.translatable("stone.colonie.sell", t.price).withStyle(ChatFormatting.GOLD))));
        CompoundTag tag = new CompoundTag();
        tag.putString(KEY, t.id);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        s.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return s;
    }

    @Nullable
    public static Tier tier(ItemStack s) {
        CustomData d = s.get(DataComponents.CUSTOM_DATA);
        if (d == null || !d.contains(KEY)) return null;
        String id = d.copyTag().getString(KEY);
        for (Tier t : Tier.values()) if (t.id.equals(id)) return t;
        return null;
    }

    // ---------- butin ----------

    @SubscribeEvent
    public static void onDrops(LivingDropsEvent event) {
        LivingEntity dead = event.getEntity();
        if (!(dead instanceof Enemy) || dead instanceof ColonistEntity) return;
        if (!(event.getSource().getEntity() instanceof ServerPlayer sp)) return;
        if (dead.getPersistentData().contains(fr.colonie.social.GuildExam.TAG)) return; // l'épreuve ne rapporte rien
        int lvl = Status.creatureLevel(dead);
        var rnd = sp.getRandom();
        Tier t = null;
        int count = 1;
        if (dead.getPersistentData().contains(fr.colonie.dungeon.DungeonService.BOSS_TAG)) {
            t = Tier.LARGE;
            count = 2 + rnd.nextInt(2);
        } else if (lvl >= 15) {
            t = Tier.LARGE;
        } else if (lvl >= 5) {
            float r = rnd.nextFloat();
            t = r < 0.25f ? Tier.MEDIUM : r < 0.75f ? Tier.SMALL : null;
        } else if (rnd.nextFloat() < 0.3f) {
            t = Tier.SMALL;
        }
        if (t == null) return;
        event.getDrops().add(new ItemEntity(dead.level(), dead.getX(), dead.getY() + 0.5, dead.getZ(), stone(t, count)));
    }

    // ---------- usage ----------

    @SubscribeEvent
    public static void onUse(PlayerInteractEvent.RightClickItem event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        ItemStack held = event.getItemStack();
        if (GuildCard.isCard(held)) {
            GuildCard.show(sp, held);
            event.setCanceled(true);
            return;
        }
        Tier t = tier(held);
        if (t == null || event.getHand() != InteractionHand.MAIN_HAND) return;
        event.setCanceled(true);
        if (sp.isShiftKeyDown()) {
            enchant(sp, held, t);
            return;
        }
        PlayerProfile p = PlayerData.get(sp);
        if (p.mana() >= p.maxMana()) {
            sp.displayClientMessage(Component.translatable("stone.colonie.full"), true);
            return;
        }
        p.setMana(p.mana() + t.mana);
        if (!sp.isCreative()) held.shrink(1);
        ProfileService.grantXp(sp, Skill.MAGIE, t.mana / 2);
        sp.serverLevel().playSound(null, sp.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1f, 1.2f);
        sp.serverLevel().sendParticles(ParticleTypes.ENCHANT, sp.getX(), sp.getY() + 1, sp.getZ(), 30, 0.4, 0.6, 0.4, 0.5);
        sp.displayClientMessage(Component.translatable("stone.colonie.absorbed", t.mana), true);
    }

    /** Accroupi, la pierre en main et un objet sans enchantement dans l'autre main : la magie passe dans l'objet. */
    private static void enchant(ServerPlayer sp, ItemStack stone, Tier t) {
        ItemStack target = sp.getOffhandItem();
        if (target.isEmpty() || !target.isEnchantable() || target.isEnchanted()) {
            sp.displayClientMessage(Component.translatable("stone.colonie.enchant_how"), true);
            return;
        }
        int level = t.enchantLevel + PlayerData.get(sp).level(Skill.MAGIE) / 10;
        ItemStack result = EnchantmentHelper.enchantItem(sp.getRandom(), target.copy(), level, sp.registryAccess(), Optional.empty());
        if (!result.isEnchanted() && !result.is(Items.ENCHANTED_BOOK)) {
            sp.displayClientMessage(Component.translatable("stone.colonie.enchant_failed"), true);
            return;
        }
        sp.setItemInHand(InteractionHand.OFF_HAND, result);
        if (!sp.isCreative()) stone.shrink(1);
        ProfileService.grantXp(sp, Skill.MAGIE, t.enchantLevel * 3L);
        sp.serverLevel().playSound(null, sp.blockPosition(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 1f, 1f);
        sp.serverLevel().sendParticles(ParticleTypes.ENCHANT, sp.getX(), sp.getY() + 1.2, sp.getZ(), 60, 0.5, 0.8, 0.5, 1);
        sp.sendSystemMessage(Component.translatable("stone.colonie.enchanted", result.getHoverName()).withStyle(ChatFormatting.LIGHT_PURPLE));
    }
}
