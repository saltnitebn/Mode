package fr.colonie.player;

import fr.colonie.skills.Skill;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Compétences actives des classes (4 par classe). Le coût est en mana, le temps de recharge en secondes.
 * L'effet est calculé côté serveur ; {@code power} vient de la compétence associée et des talents.
 */
public enum Ability {
    // Épéiste
    CHARGE("charge", 15, 8, Skill.COMBAT, AbilityEffects::charge),
    PARRY("parry", 10, 15, Skill.COMBAT, AbilityEffects::parry),
    WARCRY("warcry", 20, 30, Skill.COMBAT, AbilityEffects::warcry),
    WHIRLWIND("whirlwind", 25, 12, Skill.COMBAT, AbilityEffects::whirlwind),
    // Archer
    POWER_SHOT("power_shot", 10, 5, Skill.TIR, AbilityEffects::powerShot),
    VOLLEY("volley", 20, 15, Skill.TIR, AbilityEffects::volley),
    TRAP("trap", 15, 20, Skill.TIR, AbilityEffects::trap),
    TRACKING("tracking", 15, 30, Skill.TIR, AbilityEffects::tracking),
    // Mage
    FIREBALL("fireball", 12, 2, Skill.MAGIE, AbilityEffects::fireball),
    BARRIER("barrier", 20, 20, Skill.MAGIE, AbilityEffects::barrier),
    LIGHT("light", 5, 10, Skill.MAGIE, AbilityEffects::light),
    BLINK("blink", 15, 6, Skill.MAGIE, AbilityEffects::blink),
    // Prêtre
    HEAL("heal", 10, 3, Skill.SOIN, AbilityEffects::heal),
    BLESSING("blessing", 20, 25, Skill.SOIN, AbilityEffects::blessing),
    PURIFY("purify", 15, 15, Skill.SOIN, AbilityEffects::purify),
    GRACE("grace", 35, 60, Skill.SOIN, AbilityEffects::grace),
    // Voleur
    VANISH("vanish", 15, 20, Skill.FURTIVITE, AbilityEffects::vanish),
    BACKSTAB("backstab", 10, 10, Skill.FURTIVITE, AbilityEffects::backstab),
    PICKPOCKET("pickpocket", 5, 10, Skill.FURTIVITE, AbilityEffects::pickpocket),
    SMOKE("smoke", 20, 25, Skill.FURTIVITE, AbilityEffects::smoke),
    // Marchand
    APPRAISE("appraise", 5, 3, Skill.COMMERCE, AbilityEffects::appraise),
    BARGAIN("bargain", 25, 120, Skill.COMMERCE, AbilityEffects::bargain),
    ELOQUENCE("eloquence", 20, 60, Skill.PERSUASION, AbilityEffects::eloquence),
    CARAVAN("caravan", 40, 1200, Skill.COMMERCE, AbilityEffects::caravan),
    // Forgeron
    REPAIR("repair", 20, 20, Skill.FORGE, AbilityEffects::repair),
    SHARPEN("sharpen", 30, 600, Skill.FORGE, AbilityEffects::sharpen),
    IRON_SKIN("iron_skin", 15, 20, Skill.FORGE, AbilityEffects::ironSkin),
    HAMMER_BLOW("hammer_blow", 20, 10, Skill.FORGE, AbilityEffects::hammerBlow),
    // Paysan
    GREEN_THUMB("green_thumb", 15, 15, Skill.AGRICULTURE, AbilityEffects::greenThumb),
    HARVEST("harvest", 15, 20, Skill.AGRICULTURE, AbilityEffects::harvest),
    ENDURANCE("endurance", 10, 30, Skill.AGRICULTURE, AbilityEffects::endurance),
    COMPANION("companion", 15, 30, Skill.AGRICULTURE, AbilityEffects::companion),
    // Barde
    CHARM("charm", 15, 20, Skill.PERSUASION, AbilityEffects::charm),
    INSPIRATION("inspiration", 25, 30, Skill.PERSUASION, AbilityEffects::inspiration),
    LULLABY("lullaby", 20, 20, Skill.PERSUASION, AbilityEffects::lullaby),
    RUMORS("rumors", 10, 30, Skill.PERSUASION, AbilityEffects::rumors),
    // Brigand
    AMBUSH("ambush", 15, 25, Skill.FURTIVITE, AbilityEffects::ambush),
    HOLDUP("holdup", 20, 60, Skill.COMBAT, AbilityEffects::holdUp),
    KNOCKOUT("knockout", 15, 12, Skill.COMBAT, AbilityEffects::knockout),
    TERROR("terror", 20, 30, Skill.COMBAT, AbilityEffects::terror);

    /** Effet d'une compétence active. Retourne {@code false} si elle n'a rien pu faire (pas de mana dépensé). */
    @FunctionalInterface
    public interface Action {
        boolean cast(ServerPlayer player, PlayerProfile profile, double power);
    }

    private final String id;
    private final int manaCost;
    private final int cooldownSeconds;
    private final Skill skill;
    private final Action action;

    Ability(String id, int manaCost, int cooldownSeconds, Skill skill, Action action) {
        this.id = id;
        this.manaCost = manaCost;
        this.cooldownSeconds = cooldownSeconds;
        this.skill = skill;
        this.action = action;
    }

    public String id() {
        return id;
    }

    public int manaCost() {
        return manaCost;
    }

    public int cooldownSeconds() {
        return cooldownSeconds;
    }

    public Skill skill() {
        return skill;
    }

    public Action action() {
        return action;
    }

    public Component displayName() {
        return Component.translatable("ability.colonie." + id);
    }

    public Component description() {
        return Component.translatable("ability.colonie." + id + ".desc");
    }
}
