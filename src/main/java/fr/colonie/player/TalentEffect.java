package fr.colonie.player;

import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import javax.annotation.Nullable;

/**
 * Effet d'une branche de talents, par rang (5 rangs max). Certains modifient un attribut vanilla,
 * les autres sont lus par le code (puissance des sorts, mana, temps de recharge…).
 */
public enum TalentEffect {
    MELEE_DAMAGE("melee_damage", 0.04, Attributes.ATTACK_DAMAGE, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
    ARMOR("armor", 1.0, Attributes.ARMOR, AttributeModifier.Operation.ADD_VALUE),
    MAX_HEALTH("max_health", 2.0, Attributes.MAX_HEALTH, AttributeModifier.Operation.ADD_VALUE),
    MOVE_SPEED("move_speed", 0.03, Attributes.MOVEMENT_SPEED, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
    LUCK("luck", 0.5, Attributes.LUCK, AttributeModifier.Operation.ADD_VALUE),
    RANGED_DAMAGE("ranged_damage", 0.06),
    SPELL_POWER("spell_power", 0.06),
    HEAL_POWER("heal_power", 0.08),
    MANA("mana", 10.0),
    MANA_REGEN("mana_regen", 0.25),
    COOLDOWN("cooldown", 0.06),
    TRUST_GAIN("trust_gain", 0.06),
    CRAFT_QUALITY("craft_quality", 0.05),
    GATHER_YIELD("gather_yield", 0.04);

    public static final int MAX_RANK = 5;

    private final String id;
    private final double perRank;
    @Nullable
    private final Holder<Attribute> attribute;
    @Nullable
    private final AttributeModifier.Operation operation;

    TalentEffect(String id, double perRank) {
        this(id, perRank, null, null);
    }

    TalentEffect(String id, double perRank, @Nullable Holder<Attribute> attribute, @Nullable AttributeModifier.Operation operation) {
        this.id = id;
        this.perRank = perRank;
        this.attribute = attribute;
        this.operation = operation;
    }

    public String id() {
        return id;
    }

    public double perRank() {
        return perRank;
    }

    @Nullable
    public Holder<Attribute> attribute() {
        return attribute;
    }

    @Nullable
    public AttributeModifier.Operation operation() {
        return operation;
    }

    public Component displayName() {
        return Component.translatable("talent.colonie." + id);
    }

    /** Description d'un rang : « +4 % de dégâts au corps à corps par rang ». */
    public Component describe() {
        return Component.translatable("talent.colonie." + id + ".desc");
    }
}
