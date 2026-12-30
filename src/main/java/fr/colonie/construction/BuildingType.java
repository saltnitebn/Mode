package fr.colonie.construction;

import fr.colonie.build.Blueprint;
import fr.colonie.build.Buildings;
import fr.colonie.build.Palette;
import fr.colonie.colony.JobType;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;

/** Ce qu'on peut commander au bâtisseur. */
public enum BuildingType {
    HOUSE("house", false),
    /** Grande maison commune : on y loge et nourrit ceux qui n'ont pas de maison de famille. */
    REFUGE("refuge", false),
    MANOR("manor", false),
    WORKSHOP("workshop", true),
    FARM("farm", false),
    /** La ferme d'un paysan : sa maison, son appentis et son champ (voir {@link fr.colonie.colony.Farm}). */
    FARMSTEAD("farmstead", false),
    WELL("well", false),
    CEMETERY("cemetery", false),
    CHURCH("church", false),
    TAVERN("tavern", false),
    STALL("stall", false),
    BARRACKS("barracks", false),
    /** Améliorer les ateliers d'un métier (count = niveau visé). */
    UPGRADE("upgrade", true),
    // ---- Guilde des bâtisseurs : bourg (seigneur) et cité (roi) ----
    /** La forge : l'atelier du forgeron, commandé tout fait. */
    FORGE("forge", false),
    /** Un pan de remparts. */
    WALLS("walls", false),
    WATCHTOWER("watchtower", false),
    /** La grande église de la cité (le plan de l'abbatiale). */
    CATHEDRAL("cathedral", false),
    /** Le port : un quai de bois sur l'eau. */
    PORT("port", false);

    public final String id;
    public final boolean needsJob;

    BuildingType(String id, boolean needsJob) {
        this.id = id;
        this.needsJob = needsJob;
    }

    public Component displayName(@Nullable JobType job) {
        Component base = Component.translatable("building.colonie." + id);
        return needsJob && job != null ? Component.translatable("building.colonie.with_job", base, job.displayName()) : base;
    }

    /** L'objet qui représente ce bâtiment dans les menus. */
    public ItemStack icon(@Nullable JobType job) {
        return switch (this) {
            case HOUSE -> new ItemStack(Items.OAK_DOOR);
            case REFUGE -> new ItemStack(Items.RED_BED);
            case MANOR -> new ItemStack(Items.RED_BANNER);
            case WORKSHOP -> job == null ? new ItemStack(Items.STICK) : job.icon();
            case FARM -> new ItemStack(Items.WHEAT);
            case FARMSTEAD -> new ItemStack(Items.IRON_HOE);
            case WELL -> new ItemStack(Items.WATER_BUCKET);
            case CEMETERY -> new ItemStack(Items.SKELETON_SKULL);
            case CHURCH -> new ItemStack(Items.BELL);
            case TAVERN -> new ItemStack(Items.BARREL);
            case STALL -> new ItemStack(Items.EMERALD);
            case BARRACKS -> new ItemStack(Items.SHIELD);
            case UPGRADE -> new ItemStack(Items.EXPERIENCE_BOTTLE);
            case FORGE -> new ItemStack(Items.ANVIL);
            case WALLS -> new ItemStack(Items.STONE_BRICK_WALL);
            case WATCHTOWER -> new ItemStack(Items.CROSSBOW);
            case CATHEDRAL -> new ItemStack(Items.BELL);
            case PORT -> new ItemStack(Items.OAK_BOAT);
        };
    }

    @Nullable
    public static BuildingType byId(String id) {
        for (BuildingType t : values()) if (t.id.equals(id)) return t;
        return null;
    }

    /** Le plan d'une variante (même graine = même plan). */
    @Nullable
    public Blueprint blueprint(Palette p, long seed, @Nullable JobType job) {
        RandomSource r = RandomSource.create(seed);
        return switch (this) {
            case HOUSE -> Buildings.house(p, r);
            case REFUGE -> Buildings.refuge(p, r);
            case MANOR -> Buildings.manor(p, r);
            case WORKSHOP -> job == null ? null : Buildings.workshop(p, r, job);
            case FARM -> Buildings.farm(p, r);
            case FARMSTEAD -> fr.colonie.build.FarmHouse.blueprint(p, null);
            case WELL -> Buildings.well(p);
            case CEMETERY -> Buildings.cemetery(p, r);
            case CHURCH -> Buildings.church(p, r, false);
            case TAVERN -> Buildings.tavern(p, r);
            case STALL -> Buildings.marketStall(p, JobType.MERCHANT, true);
            case BARRACKS -> Buildings.dormitory(p, r, 4, net.minecraft.world.level.block.Blocks.RED_BED, JobType.GUARD);
            case UPGRADE -> null;
            case FORGE -> Buildings.workshop(p, r, JobType.SMITH);
            case WALLS -> Buildings.rampart(p, r);
            case WATCHTOWER -> Buildings.watchtower(p, r);
            case CATHEDRAL -> Buildings.church(p, r, true);
            case PORT -> Buildings.dock(p, r);
        };
    }
}
