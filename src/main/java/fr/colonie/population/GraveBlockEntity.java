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
    /** Mort avant l'arrivée du joueur : il y a combien d'années (0 : mort depuis, on donne le jour). */
    private int yearsAgo;
    /** Une femme : l'épitaphe s'accorde (« morte de la fièvre »). */
    private boolean female;

    public GraveBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.GRAVE_BE.get(), pos, state);
    }

    public void engrave(String name, int age, String jobKey, String causeKey, long deathDay, boolean female) {
        this.female = female;
        this.name = name;
        this.age = age;
        this.job = jobKey;
        this.cause = causeKey;
        this.deathDay = deathDay;
        setChanged();
    }

    /** Une tombe d'avant le jour 1 : on y grave l'année plutôt que le jour. */
    public void engravePast(String name, int age, String jobKey, String causeKey, int yearsAgo, boolean female) {
        engrave(name, age, jobKey, causeKey, 0, female);
        this.yearsAgo = Math.max(1, yearsAgo);
        setChanged();
    }

    public Component epitaph() {
        if (yearsAgo > 0) {
            return Component.translatable("msg.colonie.epitaph_past", name, age,
                    job.isEmpty() ? Component.translatable("job.colonie.none") : Component.translatable(job),
                    Component.translatable(cause.isEmpty() ? "death.colonie.unknown" : PopulationService.causeKey(cause, female)), yearsAgo);
        }
        return Component.translatable("msg.colonie.epitaph", name, age,
                job.isEmpty() ? Component.translatable("job.colonie.none") : Component.translatable(job),
                Component.translatable(cause.isEmpty() ? "death.colonie.unknown" : PopulationService.causeKey(cause, female)), deathDay + 1);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("name", name);
        tag.putInt("age", age);
        tag.putString("job", job);
        tag.putString("cause", cause);
        tag.putLong("day", deathDay);
        if (yearsAgo > 0) tag.putInt("yearsAgo", yearsAgo);
        if (female) tag.putBoolean("female", true);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        name = tag.getString("name");
        age = tag.getInt("age");
        job = tag.getString("job");
        cause = tag.getString("cause");
        deathDay = tag.getLong("day");
        yearsAgo = tag.getInt("yearsAgo");
        female = tag.getBoolean("female");
    }
}
