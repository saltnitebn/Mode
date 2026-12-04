package fr.colonie.player;

import fr.colonie.ColonieMod;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.skills.Skill;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.common.Tags;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.TradeWithVillagerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.TickEvent.PlayerTickEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Le profil RPG en jeu : connexion, mana, recharge, et surtout les compétences du joueur
 * qui montent à l'usage et ont un effet visible.
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class PlayerEvents {
    private PlayerEvents() {}

    // ---------- cycle de vie ----------

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) ProfileService.onLogin(sp);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            ProfileService.refreshAttributes(sp);
            ProfileService.sync(sp);
        }
    }

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.player instanceof ServerPlayer sp)) return;
        PlayerProfile p = PlayerData.get(sp);
        p.tickCooldowns();
        long t = sp.level().getGameTime();
        if (t % 20 == 0) {
            Tutorial.update(sp, p);
            if (p.mana() < p.maxMana()) p.setMana(p.mana() + p.manaRegen());
            stealthPractice(sp);
            Justice.tickJail(sp, p);
        }
        if (t % 200 == 0) Outlaw.tick(sp, p);
        if (t % 10 == 0 && p.consumeDirty()) ProfileService.sync(sp);
    }

    /** Un brigand terrassé par les gardes ou un chasseur de primes n'est pas tué : il va au cachot. */
    @SubscribeEvent
    public static void onPlayerDeath(net.minecraftforge.event.entity.living.LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        ColonistEntity captor = Justice.captor(event.getSource().getEntity());
        if (captor != null && Justice.capture(sp, captor)) {
            event.setCanceled(true);
            return;
        }
        Bounties.onDeath(sp, event.getSource().getEntity());
    }

    // ---------- combat et tir ----------

    @SubscribeEvent
    public static void onDamage(LivingHurtEvent event) {
        Entity src = event.getSource().getEntity();
        if (!(src instanceof ServerPlayer sp) || event.getEntity() instanceof ColonistEntity) return;
        PlayerProfile p = PlayerData.get(sp);
        Entity direct = event.getSource().getDirectEntity();
        if (direct == sp) {
            float amount = (float) (event.getAmount() * (1 + 0.01 * (p.level(Skill.COMBAT) - 1)));
            if (sp.level().getGameTime() < p.backstabUntil()) {
                amount *= 3;
                p.setBackstabUntil(0);
            }
            event.setAmount(amount);
            ProfileService.grantXp(sp, Skill.COMBAT, Math.max(1, Math.round(amount)));
        } else if (direct instanceof AbstractArrow) {
            double mult = 1 + 0.01 * (p.level(Skill.TIR) - 1) + p.talentValue(TalentEffect.RANGED_DAMAGE);
            event.setAmount((float) (event.getAmount() * mult));
            ProfileService.grantXp(sp, Skill.TIR, Math.max(1, Math.round(event.getAmount())));
        }
    }

    // ---------- furtivité ----------

    /** S'approcher accroupi d'un monstre sans être repéré entraîne la furtivité. */
    private static void stealthPractice(ServerPlayer sp) {
        if (!sp.isShiftKeyDown()) return;
        List<Mob> near = sp.serverLevel().getEntitiesOfClass(Mob.class, sp.getBoundingBox().inflate(10),
                m -> m instanceof Enemy && m.isAlive());
        if (!near.isEmpty() && near.stream().noneMatch(m -> m.getTarget() == sp)) {
            ProfileService.grantXp(sp, Skill.FURTIVITE, 2);
        }
    }

    /** Plus la furtivité est haute, plus les monstres repèrent le joueur tard. */
    @SubscribeEvent
    public static void onVisibility(LivingEvent.LivingVisibilityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        int lvl = PlayerData.get(sp).level(Skill.FURTIVITE);
        double reduction = (sp.isShiftKeyDown() ? 0.006 : 0.002) * (lvl - 1);
        event.modifyVisibility(Math.max(0.3, 1 - reduction));
    }

    // ---------- commerce ----------

    @SubscribeEvent
    public static void onTrade(TradeWithVillagerEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        int lvl = PlayerData.get(sp).level(Skill.COMMERCE);
        ProfileService.grantXp(sp, Skill.COMMERCE, 5);
        // Un bon commerçant se fait parfois offrir une émeraude (0,5 % par niveau)
        if (sp.getRandom().nextDouble() < 0.005 * lvl) {
            ItemStack tip = new ItemStack(Items.EMERALD);
            if (!sp.getInventory().add(tip)) sp.drop(tip, false);
            sp.displayClientMessage(net.minecraft.network.chat.Component.translatable("msg.colonie.trade_tip"), true);
        }
    }

    // ---------- artisanat et cuisine ----------

    @SubscribeEvent
    public static void onCraft(PlayerEvent.ItemCraftedEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        ItemStack out = event.getCrafting();
        PlayerProfile p = PlayerData.get(sp);
        if (out.isDamageableItem()) {
            ProfileService.grantXp(sp, Skill.FORGE, 10);
            // Qualité : les outils, armes et armures fabriqués sont plus solides
            double bonus = 0.005 * (p.level(Skill.FORGE) - 1) + p.talentValue(TalentEffect.CRAFT_QUALITY);
            if (bonus > 0) {
                int base = out.getMaxDamage();
                out.set(DataComponents.MAX_DAMAGE, (int) Math.round(base * (1 + bonus)));
            }
        } else if (out.has(DataComponents.FOOD)) {
            ProfileService.grantXp(sp, Skill.CUISINE, 2L * out.getCount());
        }
    }

    @SubscribeEvent
    public static void onSmelt(PlayerEvent.ItemSmeltedEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        ItemStack out = event.getSmelting();
        if (out.has(DataComponents.FOOD)) ProfileService.grantXp(sp, Skill.CUISINE, 2L * out.getCount());
        else if (out.is(Tags.Items.INGOTS)) ProfileService.grantXp(sp, Skill.FORGE, out.getCount());
    }

    /** Un bon cuisinier tire plus de chaque repas. */
    @SubscribeEvent
    public static void onEat(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        FoodProperties food = event.getItem().get(DataComponents.FOOD);
        if (food == null) return;
        double f = 0.01 * (PlayerData.get(sp).level(Skill.CUISINE) - 1);
        double extra = food.nutrition() * f;
        int whole = (int) extra + (sp.getRandom().nextDouble() < extra - (int) extra ? 1 : 0);
        if (whole > 0) sp.getFoodData().eat(whole, food.saturation() / Math.max(1, food.nutrition()) / 2f);
    }

    // ---------- récolte : agriculture, bûcheronnage, minage ----------

    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer sp)) return;
        BlockState st = event.getState();
        if (st.getBlock() instanceof CropBlock cb && cb.isMaxAge(st)) ProfileService.grantXp(sp, Skill.AGRICULTURE, 2);
        else if (st.is(BlockTags.LOGS)) ProfileService.grantXp(sp, Skill.BUCHERONNAGE, 2);
        else if (st.is(Tags.Blocks.ORES)) ProfileService.grantXp(sp, Skill.MINAGE, 4);
        else if (st.is(BlockTags.MINEABLE_WITH_PICKAXE)) ProfileService.grantXp(sp, Skill.MINAGE, 1);
    }

    @SubscribeEvent
    public static void onBreakSpeed(PlayerEvent.BreakSpeed event) {
        PlayerProfile p = PlayerData.get(event.getEntity());
        BlockState st = event.getState();
        Skill skill = st.is(BlockTags.LOGS) ? Skill.BUCHERONNAGE
                : st.is(BlockTags.MINEABLE_WITH_PICKAXE) ? Skill.MINAGE : null;
        if (skill != null) event.setNewSpeed(event.getNewSpeed() * (float) (1 + 0.01 * (p.level(skill) - 1)));
    }

    /** Récoltes et minerais : chance de doubler le butin selon la compétence. */
    @SubscribeEvent
    public static void onBreakBonus(BlockEvent.BreakEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer sp) || !(event.getLevel() instanceof net.minecraft.server.level.ServerLevel level)) return;
        if (sp.isCreative()) return;
        BlockState st = event.getState();
        PlayerProfile p = PlayerData.get(sp);
        double chance;
        if (st.getBlock() instanceof CropBlock cb && cb.isMaxAge(st)) {
            chance = 0.01 * (p.level(Skill.AGRICULTURE) - 1);
        } else if (st.is(Tags.Blocks.ORES)) {
            chance = 0.005 * (p.level(Skill.MINAGE) - 1);
        } else {
            return;
        }
        chance += p.talentValue(TalentEffect.GATHER_YIELD);
        if (p.hasGift(Gift.FORTUNE)) chance += 0.25;
        if (sp.getRandom().nextDouble() >= chance) return;
        // un deuxième butin, comme si le bloc était cassé deux fois
        var pos = event.getPos();
        for (ItemStack drop : net.minecraft.world.level.block.Block.getDrops(st, level, pos, level.getBlockEntity(pos), sp, sp.getMainHandItem())) {
            net.minecraft.world.level.block.Block.popResource(level, pos, drop);
        }
    }

    // ---------- construction ----------

    @SubscribeEvent
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) ProfileService.grantXp(sp, Skill.CONSTRUCTION, 1);
    }
}
