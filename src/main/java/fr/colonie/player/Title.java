package fr.colonie.player;

import fr.colonie.skills.Skill;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import javax.annotation.Nullable;
import java.util.function.Predicate;

/**
 * Les titres : gagnés par ce qu'on fait (monstres tués, donjons, quêtes, commerce…), ils restent pour toujours
 * et chacun donne un petit bonus, actif dès qu'il est obtenu. On en affiche un seul, au choix (fiche, touche K).
 * Ceux sans condition ({@code when == null}) sont donnés par le jeu (rang S, noblesse).
 */
public enum Title {
    MONSTER_HUNTER("monster_hunter", p -> p.kills() >= 100, Attributes.MAX_HEALTH, 2, AttributeModifier.Operation.ADD_VALUE),
    SLAYER("slayer", p -> p.kills() >= 1000, Attributes.ATTACK_DAMAGE, 0.05, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
    BOSS_SLAYER("boss_slayer", p -> p.bossKills() >= 1, Attributes.ATTACK_DAMAGE, 0.05, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
    DUNGEON_DIVER("dungeon_diver", p -> p.dungeons() >= 5, Attributes.ARMOR, 1, AttributeModifier.Operation.ADD_VALUE),
    TRAVELER("traveler", p -> p.discovered().size() >= 15, Attributes.MOVEMENT_SPEED, 0.04, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
    /** −3 % aux échoppes (lu par le commerce). */
    MERCHANT_FRIEND("merchant_friend", p -> p.trades() >= 50, null, 0, null),
    /** +10 % de confiance gagnée (lu par la persuasion). */
    PEOPLE_HERO("people_hero", p -> p.questsDone() >= 10, null, 0, null),
    /** +5 % d'XP de compétence. */
    EXPERT("expert", p -> {
        for (Skill s : Skill.values()) if (p.level(s) >= 30) return true;
        return false;
    }, null, 0, null),
    /** Rang S de la guilde des aventuriers : +2 PV (et la gloire). */
    LEGEND("legend", null, Attributes.MAX_HEALTH, 2, AttributeModifier.Operation.ADD_VALUE),
    /** Anobli par le seigneur : +1 armure (et le respect des gens). */
    NOBLE("noble", null, Attributes.ARMOR, 1, AttributeModifier.Operation.ADD_VALUE);

    private final String id;
    @Nullable
    private final Predicate<PlayerProfile> when;
    @Nullable
    private final Holder<Attribute> attribute;
    private final double amount;
    @Nullable
    private final AttributeModifier.Operation operation;

    Title(String id, @Nullable Predicate<PlayerProfile> when, @Nullable Holder<Attribute> attribute, double amount,
          @Nullable AttributeModifier.Operation operation) {
        this.id = id;
        this.when = when;
        this.attribute = attribute;
        this.amount = amount;
        this.operation = operation;
    }

    public String id() {
        return id;
    }

    public boolean earned(PlayerProfile p) {
        return when != null && when.test(p);
    }

    @Nullable
    public Holder<Attribute> attribute() {
        return attribute;
    }

    public double amount() {
        return amount;
    }

    @Nullable
    public AttributeModifier.Operation operation() {
        return operation;
    }

    public Component displayName() {
        return Component.translatable("title.colonie." + id);
    }

    public Component bonus() {
        return Component.translatable("title.colonie." + id + ".bonus");
    }

    @Nullable
    public static Title byId(String id) {
        for (Title t : values()) if (t.id.equals(id)) return t;
        return null;
    }
}
