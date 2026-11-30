package fr.colonie.core;

import fr.colonie.colony.JobType;
import fr.colonie.population.CemeteryBlock;
import fr.colonie.population.GraveBlock;
import fr.colonie.population.GraveBlockEntity;
import fr.colonie.ColonieMod;
import fr.colonie.colony.block.HutBlock;
import fr.colonie.colony.block.TownHallBlock;
import fr.colonie.colony.block.TownHallBlockEntity;
import fr.colonie.npc.ColonistEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Tous les enregistrements du mod. */
public final class Reg {
    private Reg() {}

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ColonieMod.MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ColonieMod.MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(BuiltInRegistries.BLOCK_ENTITY_TYPE, ColonieMod.MODID);
    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(BuiltInRegistries.ENTITY_TYPE, ColonieMod.MODID);
    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, ColonieMod.MODID);

    // ---- blocs ----
    public static final DeferredBlock<TownHallBlock> TOWN_HALL = BLOCKS.registerBlock("town_hall", TownHallBlock::new,
            BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_RED).strength(2.5f).sound(SoundType.WOOD));

    public static final DeferredBlock<HutBlock> HUT_LUMBERJACK = registerHut("hut_lumberjack", JobType.LUMBERJACK);
    public static final DeferredBlock<HutBlock> HUT_MINER = registerHut("hut_miner", JobType.MINER);
    public static final DeferredBlock<HutBlock> HUT_FARMER = registerHut("hut_farmer", JobType.FARMER);
    public static final DeferredBlock<HutBlock> HUT_SMITH = registerHut("hut_smith", JobType.SMITH);
    public static final DeferredBlock<HutBlock> HUT_COOK = registerHut("hut_cook", JobType.COOK);
    public static final DeferredBlock<HutBlock> HUT_GUARD = registerHut("hut_guard", JobType.GUARD);
    public static final DeferredBlock<HutBlock> HUT_BUILDER = registerHut("hut_builder", JobType.BUILDER);

    private static DeferredBlock<HutBlock> registerHut(String name, JobType job) {
        return BLOCKS.registerBlock(name, props -> new HutBlock(props, job),
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.0f).sound(SoundType.WOOD));
    }

    public static final DeferredBlock<CemeteryBlock> CEMETERY = BLOCKS.registerBlock("cemetery", CemeteryBlock::new,
            BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(2.0f).sound(SoundType.STONE).noOcclusion());
    public static final DeferredBlock<GraveBlock> GRAVE = BLOCKS.registerBlock("grave", GraveBlock::new,
            BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(2.0f).sound(SoundType.STONE).noOcclusion());

    // ---- objets ----
    public static final DeferredItem<BlockItem> TOWN_HALL_ITEM = ITEMS.registerSimpleBlockItem("town_hall", TOWN_HALL);
    public static final DeferredItem<BlockItem> HUT_LUMBERJACK_ITEM = ITEMS.registerSimpleBlockItem("hut_lumberjack", HUT_LUMBERJACK);
    public static final DeferredItem<BlockItem> HUT_MINER_ITEM = ITEMS.registerSimpleBlockItem("hut_miner", HUT_MINER);
    public static final DeferredItem<BlockItem> HUT_FARMER_ITEM = ITEMS.registerSimpleBlockItem("hut_farmer", HUT_FARMER);
    public static final DeferredItem<BlockItem> HUT_SMITH_ITEM = ITEMS.registerSimpleBlockItem("hut_smith", HUT_SMITH);
    public static final DeferredItem<BlockItem> HUT_COOK_ITEM = ITEMS.registerSimpleBlockItem("hut_cook", HUT_COOK);
    public static final DeferredItem<BlockItem> HUT_GUARD_ITEM = ITEMS.registerSimpleBlockItem("hut_guard", HUT_GUARD);
    public static final DeferredItem<BlockItem> HUT_BUILDER_ITEM = ITEMS.registerSimpleBlockItem("hut_builder", HUT_BUILDER);

    public static final DeferredItem<BlockItem> CEMETERY_ITEM = ITEMS.registerSimpleBlockItem("cemetery", CEMETERY);
    public static final DeferredItem<BlockItem> GRAVE_ITEM = ITEMS.registerSimpleBlockItem("grave", GRAVE);

    // ---- entité ----
    public static final DeferredHolder<EntityType<?>, EntityType<ColonistEntity>> COLONIST = ENTITIES.register("colonist",
            () -> EntityType.Builder.of(ColonistEntity::new, MobCategory.MISC)
                    .sized(0.6f, 1.8f)
                    .clientTrackingRange(10)
                    .build("colonist"));

    public static final DeferredItem<Item> COLONIST_SPAWN_EGG = ITEMS.register("colonist_spawn_egg",
            () -> new DeferredSpawnEggItem(COLONIST, 0xC8A064, 0x2F7D32, new Item.Properties()));

    // ---- bloc-entité ----
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TownHallBlockEntity>> TOWN_HALL_BE = BLOCK_ENTITIES.register("town_hall",
            () -> BlockEntityType.Builder.of(TownHallBlockEntity::new, TOWN_HALL.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<GraveBlockEntity>> GRAVE_BE = BLOCK_ENTITIES.register("grave",
            () -> BlockEntityType.Builder.of(GraveBlockEntity::new, GRAVE.get()).build(null));

    // ---- onglet créatif ----
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TAB = TABS.register("colonie",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.colonie"))
                    .icon(() -> new ItemStack(TOWN_HALL_ITEM.get()))
                    .displayItems((params, output) -> {
                        output.accept(TOWN_HALL_ITEM.get());
                        output.accept(HUT_LUMBERJACK_ITEM.get());
                        output.accept(HUT_MINER_ITEM.get());
                        output.accept(HUT_FARMER_ITEM.get());
                        output.accept(HUT_SMITH_ITEM.get());
                        output.accept(HUT_COOK_ITEM.get());
                        output.accept(HUT_GUARD_ITEM.get());
                        output.accept(HUT_BUILDER_ITEM.get());
                        output.accept(CEMETERY_ITEM.get());
                        output.accept(COLONIST_SPAWN_EGG.get());
                    })
                    .build());
}
