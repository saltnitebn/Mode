package fr.colonie.player;

import fr.colonie.ColonieMod;
import fr.colonie.core.network.OpenClassChoicePayload;
import fr.colonie.core.network.ProfileSyncPayload;
import fr.colonie.skills.Skill;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;

import java.util.EnumMap;
import java.util.Map;

/** Logique serveur du profil RPG : choix de classe, compétences actives, talents, XP, synchronisation. */
public final class ProfileService {
    private ProfileService() {}

    private static final ResourceLocation GIFT_HP = ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "gift_health");
    private static final ResourceLocation GIFT_DMG = ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "gift_damage");
    private static final ResourceLocation GIFT_ARMOR = ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "gift_armor");
    private static final ResourceLocation REACH_ID = ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "skill_building_reach");

    // ---------- classe ----------

    /** Choix de la classe : seulement si le joueur n'en a pas encore (choix définitif). */
    public static boolean chooseClass(ServerPlayer player, PlayerClass chosen, boolean force) {
        PlayerProfile p = PlayerData.get(player);
        if (p.playerClass() != null && !force) return false;
        if (p.playerClass() != null) p.resetClassState();
        p.setPlayerClass(chosen);
        for (Map.Entry<Skill, Integer> e : chosen.startSkills().entrySet()) {
            if (p.level(e.getKey()) < e.getValue()) p.skills().setLevel(e.getKey(), e.getValue());
        }
        for (ItemStack stack : chosen.kit()) {
            if (!player.getInventory().add(stack)) player.drop(stack, false);
        }
        if (chosen == PlayerClass.FARMER) spawnDog(player);
        p.setMana(p.maxMana());
        refreshAttributes(player);
        player.sendSystemMessage(Component.translatable("msg.colonie.class_chosen", chosen.displayName()).withStyle(ChatFormatting.GOLD));
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 1f, 1f);
        sync(player);
        Status.offerGift(player); // puis le don unique, s'il n'en a pas encore
        return true;
    }

    private static void spawnDog(ServerPlayer player) {
        Wolf wolf = EntityType.WOLF.create(player.serverLevel());
        if (wolf == null) return;
        wolf.moveTo(player.getX(), player.getY(), player.getZ(), player.getYRot(), 0);
        wolf.tame(player);
        wolf.setCustomName(Component.translatable("item.colonie.kit.dog"));
        player.serverLevel().addFreshEntity(wolf);
    }

    // ---------- compétences actives ----------

    /** Puissance d'une compétence active : compétence associée + talents de puissance. */
    public static double power(PlayerProfile p, Ability a) {
        double power = Skill.efficiency(p.level(a.skill())) * 0.5 + 0.5; // 1,0 au niveau 1, 2,0 au niveau 100
        if (a.skill() == Skill.SOIN) power += p.talentValue(TalentEffect.HEAL_POWER);
        else power += p.talentValue(TalentEffect.SPELL_POWER);
        return power;
    }

    public static void cast(ServerPlayer player, int slot) {
        PlayerProfile p = PlayerData.get(player);
        PlayerClass c = p.playerClass();
        if (c == null || slot < 0 || slot >= 4 || !player.isAlive() || player.isSpectator()) return;
        Ability a = c.abilities().get(slot);
        if (p.cooldown(slot) > 0) {
            player.displayClientMessage(Component.translatable("msg.colonie.cooldown", a.displayName(), (p.cooldown(slot) + 19) / 20), true);
            return;
        }
        if (p.mana() < a.manaCost() && !player.getAbilities().instabuild) {
            player.displayClientMessage(Component.translatable("msg.colonie.no_mana", a.displayName()), true);
            return;
        }
        if (!a.action().cast(player, p, power(p, a))) return;
        if (!player.getAbilities().instabuild) p.setMana(p.mana() - a.manaCost());
        double cdr = Math.min(0.5, p.talentValue(TalentEffect.COOLDOWN));
        p.setCooldown(slot, (int) Math.round(a.cooldownSeconds() * 20 * (1 - cdr)));
        grantXp(player, a.skill(), a.manaCost());
    }

    // ---------- talents ----------

    public static void spendTalent(ServerPlayer player, int branch) {
        PlayerProfile p = PlayerData.get(player);
        if (p.spendTalent(branch)) {
            refreshAttributes(player);
            sync(player);
        }
    }

    /** Applique les modificateurs d'attributs des talents et des compétences (à refaire à chaque connexion / réapparition). */
    public static void refreshAttributes(ServerPlayer player) {
        PlayerProfile p = PlayerData.get(player);
        Map<TalentEffect, Double> values = new EnumMap<>(TalentEffect.class);
        for (TalentEffect e : TalentEffect.values()) {
            if (e.attribute() != null) values.put(e, p.talentValue(e));
        }
        for (Map.Entry<TalentEffect, Double> e : values.entrySet()) {
            TalentEffect t = e.getKey();
            setModifier(player, t.attribute(), ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "talent_" + t.id()),
                    e.getValue(), t.operation());
        }
        // Don « corps de héros » : +6 PV, +15 % de dégâts, +2 armure
        boolean hero = p.hasGift(Gift.HERO_BODY);
        setModifier(player, Attributes.MAX_HEALTH, GIFT_HP, hero ? 6 : 0, AttributeModifier.Operation.ADD_VALUE);
        setModifier(player, Attributes.ATTACK_DAMAGE, GIFT_DMG, hero ? 0.15 : 0, AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
        setModifier(player, Attributes.ARMOR, GIFT_ARMOR, hero ? 2 : 0, AttributeModifier.Operation.ADD_VALUE);
        // Titres : chacun son petit bonus
        for (Title t : Title.values()) {
            if (t.attribute() == null) continue;
            setModifier(player, t.attribute(), ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "title_" + t.id()),
                    p.hasTitle(t) ? t.amount() : 0, t.operation());
        }
        // Construction : portée pour poser/casser les blocs
        setModifier(player, Attributes.BLOCK_INTERACTION_RANGE, REACH_ID, 0.03 * (p.level(Skill.CONSTRUCTION) - 1),
                AttributeModifier.Operation.ADD_VALUE);
        if (player.getHealth() > player.getMaxHealth()) player.setHealth(player.getMaxHealth());
    }

    private static void setModifier(ServerPlayer player, Holder<Attribute> attr, ResourceLocation id, double amount,
                                    AttributeModifier.Operation op) {
        AttributeInstance inst = player.getAttribute(attr);
        if (inst == null) return;
        if (amount == 0) inst.removeModifier(id);
        else inst.addOrUpdateTransientModifier(new AttributeModifier(id, amount, op));
    }

    // ---------- XP ----------

    /** Donne de l'XP de compétence et annonce les montées de niveau. */
    public static void grantXp(ServerPlayer player, Skill skill, long xp) {
        if (xp <= 0) return;
        PlayerProfile p = PlayerData.get(player);
        int before = p.talentPoints();
        int heroBefore = p.heroLevel();
        int up = p.addXp(skill, xp);
        if (up > 0) {
            player.sendSystemMessage(Component.translatable("msg.colonie.skill_up", skill.displayName(), up).withStyle(ChatFormatting.AQUA));
            Status.notice(player, Component.translatable("status.colonie.skill_up", skill.displayName(), up), false);
            if (p.heroLevel() > heroBefore) Status.heroLevelUp(player, p.heroLevel());
            Status.checkTitles(player);
            if (p.talentPoints() > before) {
                player.sendSystemMessage(Component.translatable("msg.colonie.talent_point").withStyle(ChatFormatting.LIGHT_PURPLE));
            }
            if (skill == Skill.CONSTRUCTION || skill == Skill.MAGIE) refreshAttributes(player);
        }
    }

    /** Multiplicateur des gains de confiance : persuasion, talents, éloquence. */
    public static double trustMultiplier(ServerPlayer player) {
        PlayerProfile p = PlayerData.get(player);
        double m = 1.0 + 0.01 * (p.level(Skill.PERSUASION) - 1) + p.talentValue(TalentEffect.TRUST_GAIN);
        if (p.hasTitle(Title.PEOPLE_HERO)) m += 0.10;
        if (player.level().getGameTime() < p.eloquenceUntil()) m *= 2;
        return m;
    }

    // ---------- synchronisation ----------

    public static void sync(ServerPlayer player) {
        PlayerProfile p = PlayerData.get(player);
        p.consumeDirty();
        PlayerData.store(player);
        fr.colonie.core.network.ColonieNetwork.toPlayer(player, new ProfileSyncPayload(p.save()));
    }

    /** À la connexion : synchronise, et propose le choix de classe si le joueur n'en a pas. */
    public static void onLogin(ServerPlayer player) {
        refreshAttributes(player);
        Guide.onLogin(player);
        sync(player);
        if (PlayerData.get(player).playerClass() == null) {
            fr.colonie.core.network.ColonieNetwork.toPlayer(player, new OpenClassChoicePayload());
        } else {
            Status.checkTitles(player);
            Status.offerGift(player); // joueurs arrivés avant les dons : ils en choisissent un
        }
    }
}
