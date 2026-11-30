package fr.colonie.colony;

import com.mojang.serialization.Codec;
import fr.colonie.skills.Skill;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;

/** Les métiers disponibles. Chaque métier correspond à un type de hutte. */
public enum JobType implements StringRepresentable {
    LUMBERJACK("lumberjack", Items.IRON_AXE, Skill.BUCHERONNAGE),
    MINER("miner", Items.IRON_PICKAXE, Skill.MINAGE),
    FARMER("farmer", Items.IRON_HOE, Skill.AGRICULTURE);

    public static final Codec<JobType> CODEC = StringRepresentable.fromEnum(JobType::values);

    private final String id;
    private final Item tool;
    private final Skill skill;

    JobType(String id, Item tool, Skill skill) {
        this.id = id;
        this.tool = tool;
        this.skill = skill;
    }

    @Override
    public String getSerializedName() {
        return id;
    }

    public Component displayName() {
        return Component.translatable("job.colonie." + id);
    }

    /** La compétence exercée (et entraînée) par ce métier. */
    public Skill skill() {
        return skill;
    }

    public ItemStack toolStack() {
        return new ItemStack(tool);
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
