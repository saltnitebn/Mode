package fr.colonie.population;

import fr.colonie.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Ce qui est gravé sur une tombe. */
public class GraveBlockEntity extends BlockEntity {
    private String name = "";
    private int age;
    private String job = "";
    private String cause = "";
    private long deathDay;

    public GraveBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.GRAVE_BE.get(), pos, state);
    }

    public void engrave(String name, int age, String jobKey, String causeKey, long deathDay) {
        this.name = name;
        this.age = age;
        this.job = jobKey;
        this.cause = causeKey;
        this.deathDay = deathDay;
        setChanged();
    }

    public Component epitaph() {
        return Component.translatable("msg.colonie.epitaph", name, age,
                job.isEmpty() ? Component.translatable("job.colonie.none") : Component.translatable(job),
                Component.translatable(cause.isEmpty() ? "death.colonie.unknown" : cause), deathDay + 1);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("name", name);
        tag.putInt("age", age);
        tag.putString("job", job);
        tag.putString("cause", cause);
        tag.putLong("day", deathDay);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        name = tag.getString("name");
        age = tag.getInt("age");
        job = tag.getString("job");
        cause = tag.getString("cause");
        deathDay = tag.getLong("day");
    }
}
