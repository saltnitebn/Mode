package fr.colonie.colony;

import com.mojang.serialization.Codec;
import fr.colonie.skills.Skill;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;

/**
 * Les métiers. Chacun entraîne une compétence et a (ou non) un outil de travail.
 * Le bâtisseur ne fait que ce qu'on lui ordonne (phase 5).
 */
public enum JobType implements StringRepresentable {
    LUMBERJACK("lumberjack", Skill.BUCHERONNAGE, ToolKind.AXE, true),
    MINER("miner", Skill.MINAGE, ToolKind.PICKAXE, true),
    FARMER("farmer", Skill.AGRICULTURE, ToolKind.HOE, true),
    SMITH("smith", Skill.FORGE, ToolKind.NONE, true),
    COOK("cook", Skill.CUISINE, ToolKind.NONE, true),
    GUARD("guard", Skill.COMBAT, ToolKind.SWORD, true),
    BUILDER("builder", Skill.CONSTRUCTION, ToolKind.NONE, false),
    /** Fabrique à la demande, dans son atelier (établi et coffre), contre de l'argent ou du troc. */
    /** Retiré : chacun fabrique ce dont il a besoin. Gardé pour les mondes existants, plus jamais attribué. */
    ENGINEER("engineer", Skill.CONSTRUCTION, ToolKind.NONE, false),
    /** Tient une échoppe : achète ce que les habitants veulent vendre, le revend un peu plus cher. */
    MERCHANT("merchant", Skill.COMMERCE, ToolKind.NONE, true),
    /** Fabrique pour les habitants les objets du mod (charrettes, roues, ateliers…), sur commande, à son établi. */
    ARTISAN("artisan", Skill.CONSTRUCTION, ToolKind.NONE, true),
    /** Élève ânes, mules et chevaux dans son enclos, et les vend aux marchands, aux caravanes et aux compagnies. */
    BREEDER("breeder", Skill.AGRICULTURE, ToolKind.NONE, true),
    /**
     * Soigne les malades avec de vraies herbes (cueillies autour de la ville ou achetées au marché), dans son
     * officine ou au chevet des malades confinés. Voir {@link fr.colonie.health.Epidemics}.
     */
    HEALER("healer", Skill.SOIN, ToolKind.NONE, true);

    public static final Codec<JobType> CODEC = StringRepresentable.fromEnum(JobType::values);

    private final String id;
    private final Skill skill;
    private final ToolKind tool;
    private final boolean autoAssignable;

    JobType(String id, Skill skill, ToolKind tool, boolean autoAssignable) {
        this.id = id;
        this.skill = skill;
        this.tool = tool;
        this.autoAssignable = autoAssignable;
    }

    @Override
    public String getSerializedName() {
        return id;
    }

    public String id() {
        return id;
    }

    /** La compétence exercée (et entraînée) par ce métier. */
    public Skill skill() {
        return skill;
    }

    public ToolKind tool() {
        return tool;
    }

    /** Un colon sans emploi peut-il choisir ce métier tout seul ? */
    public boolean autoAssignable() {
        return autoAssignable;
    }

    /** L'objet qui représente ce métier dans les menus. */
    public ItemStack icon() {
        return new ItemStack(switch (this) {
            case LUMBERJACK -> Items.IRON_AXE;
            case MINER -> Items.IRON_PICKAXE;
            case FARMER -> Items.IRON_HOE;
            case SMITH -> Items.ANVIL;
            case COOK -> Items.BREAD;
            case GUARD -> Items.IRON_SWORD;
            case BUILDER -> Items.BRICKS;
            case ENGINEER -> Items.CRAFTING_TABLE;
            case MERCHANT -> Items.EMERALD;
            case ARTISAN -> fr.colonie.core.Reg.WHEEL.get();
            case BREEDER -> Items.SADDLE;
            case HEALER -> Items.ALLIUM;
        });
    }

    public Component displayName() {
        return Component.translatable("job.colonie." + id);
    }

    @Nullable
    public static JobType byId(int ordinal) {
        JobType[] all = values();
        return ordinal >= 0 && ordinal < all.length ? all[ordinal] : null;
    }

    @Nullable
    public static JobType byName(String name) {
        for (JobType j : values()) {
            if (j.id.equals(name)) return j;
        }
        return null;
    }
}
