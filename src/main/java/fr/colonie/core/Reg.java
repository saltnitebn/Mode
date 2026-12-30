package fr.colonie.core;

import fr.colonie.colony.JobType;
import fr.colonie.population.CemeteryBlock;
import fr.colonie.population.GraveBlock;
import fr.colonie.population.GraveBlockEntity;
import fr.colonie.ColonieMod;
import fr.colonie.colony.block.HutBlock;
import fr.colonie.colony.block.TownHallBlock;
import fr.colonie.colony.block.TownHallBlockEntity;
import fr.colonie.colony.block.WorkTableBlockEntity;
import fr.colonie.colony.block.WorkTableMenu;
import fr.colonie.npc.ColonistEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.function.Function;

/** Tous les enregistrements du mod. */
public final class Reg {
    private Reg() {}

    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, ColonieMod.MODID);
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, ColonieMod.MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, ColonieMod.MODID);
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(ForgeRegistries.MENU_TYPES, ColonieMod.MODID);
    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, ColonieMod.MODID);

    private static <B extends Block> RegistryObject<B> block(String name, Function<BlockBehaviour.Properties, B> factory,
                                                              BlockBehaviour.Properties props) {
        return BLOCKS.register(name, () -> factory.apply(props));
    }

    private static RegistryObject<BlockItem> blockItem(String name, RegistryObject<? extends Block> block) {
        return ITEMS.register(name, () -> new BlockItem(block.get(), new Item.Properties()));
    }
    /** Le terrain et les climats du type de monde « La Terre ». */
    public static final DeferredRegister<com.mojang.serialization.MapCodec<? extends net.minecraft.world.level.levelgen.DensityFunction>> DENSITY =
            DeferredRegister.create(Registries.DENSITY_FUNCTION_TYPE, ColonieMod.MODID);
    public static final DeferredRegister<com.mojang.serialization.MapCodec<? extends net.minecraft.world.level.biome.BiomeSource>> BIOME_SOURCES =
            DeferredRegister.create(Registries.BIOME_SOURCE, ColonieMod.MODID);

    static {
        DENSITY.register("terre", () -> fr.colonie.world.EarthDensity.MAP_CODEC);
        BIOME_SOURCES.register("terre", () -> fr.colonie.world.EarthBiomes.CODEC);
    }

    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, ColonieMod.MODID);

    // ---- blocs ----
    public static final RegistryObject<TownHallBlock> TOWN_HALL = block("town_hall", TownHallBlock::new,
            BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_RED).strength(2.5f).sound(SoundType.WOOD).noOcclusion());

    public static final RegistryObject<HutBlock> HUT_LUMBERJACK = registerHut("hut_lumberjack", JobType.LUMBERJACK);
    public static final RegistryObject<HutBlock> HUT_MINER = registerHut("hut_miner", JobType.MINER);
    public static final RegistryObject<HutBlock> HUT_FARMER = registerHut("hut_farmer", JobType.FARMER);
    public static final RegistryObject<HutBlock> HUT_SMITH = registerHut("hut_smith", JobType.SMITH);
    public static final RegistryObject<HutBlock> HUT_COOK = registerHut("hut_cook", JobType.COOK);
    public static final RegistryObject<HutBlock> HUT_GUARD = registerHut("hut_guard", JobType.GUARD);
    public static final RegistryObject<HutBlock> HUT_BUILDER = registerHut("hut_builder", JobType.BUILDER);
    public static final RegistryObject<HutBlock> HUT_ENGINEER = registerHut("hut_engineer", JobType.ENGINEER);
    public static final RegistryObject<HutBlock> HUT_MERCHANT = registerHut("hut_merchant", JobType.MERCHANT);
    public static final RegistryObject<HutBlock> HUT_ARTISAN = registerHut("hut_artisan", JobType.ARTISAN);
    public static final RegistryObject<HutBlock> HUT_BREEDER = registerHut("hut_breeder", JobType.BREEDER);
    public static final RegistryObject<HutBlock> HUT_HEALER = registerHut("hut_healer", JobType.HEALER);

    private static RegistryObject<HutBlock> registerHut(String name, JobType job) {
        return block(name, props -> new HutBlock(props, job),
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.0f).sound(SoundType.WOOD).noOcclusion());
    }

    /** La balance du marchand, sur le comptoir d'une échoppe : c'est là qu'on achète et qu'on vend. */
    public static final RegistryObject<fr.colonie.colony.block.TradeCounterBlock> TRADE_COUNTER = block("trade_counter",
            fr.colonie.colony.block.TradeCounterBlock::new,
            BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(1.5f).sound(SoundType.WOOD).noOcclusion());

    public static final RegistryObject<CemeteryBlock> CEMETERY = block("cemetery", CemeteryBlock::new,
            BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(2.0f).sound(SoundType.STONE).noOcclusion());
    public static final RegistryObject<GraveBlock> GRAVE = block("grave", GraveBlock::new,
            BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(2.0f).sound(SoundType.STONE).noOcclusion());

    // ---- les meubles des guildes ----
    private static RegistryObject<fr.colonie.colony.block.GuildDecorBlock> decor(String name, fr.colonie.colony.block.GuildDecorBlock.Use use,
                                                                                 int light, double... box) {
        return block(name, p -> new fr.colonie.colony.block.GuildDecorBlock(p, use, box),
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(1.5f).sound(SoundType.WOOD).noOcclusion().lightLevel(s -> light));
    }

    /** Le tableau des contrats (clic : ceux de la guilde). */
    public static final RegistryObject<fr.colonie.colony.block.GuildDecorBlock> CONTRACT_BOARD = decor("contract_board",
            fr.colonie.colony.block.GuildDecorBlock.Use.CONTRACTS, 0, 0, 0, 13, 16, 16, 16);
    public static final RegistryObject<fr.colonie.colony.block.GuildDecorBlock> WEAPON_RACK = decor("weapon_rack",
            fr.colonie.colony.block.GuildDecorBlock.Use.NONE, 0, 0, 0, 12, 16, 16, 16);
    public static final RegistryObject<fr.colonie.colony.block.GuildDecorBlock> TANKARDS = decor("tankards",
            fr.colonie.colony.block.GuildDecorBlock.Use.NONE, 0, 1, 0, 1, 15, 5, 15);
    /** Le lustre, trois blocs de large. */
    public static final RegistryObject<fr.colonie.colony.block.GuildDecorBlock> GUILD_CHANDELIER = decor("guild_chandelier",
            fr.colonie.colony.block.GuildDecorBlock.Use.NONE, 15, 4, 2, 4, 12, 16, 12);
    public static final RegistryObject<fr.colonie.colony.block.GuildDecorBlock> COIN_PILES = decor("coin_piles",
            fr.colonie.colony.block.GuildDecorBlock.Use.NONE, 0, 1, 0, 1, 15, 5, 13);
    /** La sonnette de l'accueil (clic : appelle le maître). */
    public static final RegistryObject<fr.colonie.colony.block.GuildDecorBlock> RECEPTION_BELL = decor("reception_bell",
            fr.colonie.colony.block.GuildDecorBlock.Use.BELL, 0, 1, 0, 2, 16, 5, 14);
    public static final RegistryObject<fr.colonie.colony.block.GuildDecorBlock> GUILD_SIGN_ADVENTURERS = decor("guild_sign_adventurers",
            fr.colonie.colony.block.GuildDecorBlock.Use.NONE, 0, 6, 0, 0, 10, 15, 16);
    public static final RegistryObject<fr.colonie.colony.block.GuildDecorBlock> GUILD_SIGN_MERCHANTS = decor("guild_sign_merchants",
            fr.colonie.colony.block.GuildDecorBlock.Use.NONE, 0, 6, 0, 0, 10, 15, 16);
    public static final RegistryObject<fr.colonie.colony.block.GuildDecorBlock> TROPHY = decor("trophy",
            fr.colonie.colony.block.GuildDecorBlock.Use.NONE, 0, 3, 1, 2, 13, 15, 16);
    public static final RegistryObject<fr.colonie.colony.block.GuildDecorBlock> GOODS_CRATE = decor("goods_crate",
            fr.colonie.colony.block.GuildDecorBlock.Use.NONE, 0, 1, 0, 1, 15, 10, 15);

    // ---- objets ----
    private static final java.util.List<RegistryObject<BlockItem>> GUILD_ITEMS = java.util.stream.Stream.of(
            CONTRACT_BOARD, WEAPON_RACK, TANKARDS, GUILD_CHANDELIER, COIN_PILES, RECEPTION_BELL, GUILD_SIGN_ADVENTURERS, GUILD_SIGN_MERCHANTS, TROPHY, GOODS_CRATE)
            .map(b -> blockItem(b.getId().getPath(), b)).toList();

    public static final RegistryObject<BlockItem> TOWN_HALL_ITEM = blockItem("town_hall", TOWN_HALL);
    public static final RegistryObject<BlockItem> HUT_LUMBERJACK_ITEM = blockItem("hut_lumberjack", HUT_LUMBERJACK);
    public static final RegistryObject<BlockItem> HUT_MINER_ITEM = blockItem("hut_miner", HUT_MINER);
    public static final RegistryObject<BlockItem> HUT_FARMER_ITEM = blockItem("hut_farmer", HUT_FARMER);
    public static final RegistryObject<BlockItem> HUT_SMITH_ITEM = blockItem("hut_smith", HUT_SMITH);
    public static final RegistryObject<BlockItem> HUT_COOK_ITEM = blockItem("hut_cook", HUT_COOK);
    public static final RegistryObject<BlockItem> HUT_GUARD_ITEM = blockItem("hut_guard", HUT_GUARD);
    public static final RegistryObject<BlockItem> HUT_BUILDER_ITEM = blockItem("hut_builder", HUT_BUILDER);
    public static final RegistryObject<BlockItem> HUT_ENGINEER_ITEM = blockItem("hut_engineer", HUT_ENGINEER);
    public static final RegistryObject<BlockItem> HUT_MERCHANT_ITEM = blockItem("hut_merchant", HUT_MERCHANT);
    public static final RegistryObject<BlockItem> HUT_ARTISAN_ITEM = blockItem("hut_artisan", HUT_ARTISAN);
    public static final RegistryObject<BlockItem> HUT_BREEDER_ITEM = blockItem("hut_breeder", HUT_BREEDER);
    public static final RegistryObject<BlockItem> HUT_HEALER_ITEM = blockItem("hut_healer", HUT_HEALER);

    public static final RegistryObject<BlockItem> TRADE_COUNTER_ITEM = blockItem("trade_counter", TRADE_COUNTER);

    /** La roue de charrette (bois et un clou de fer) et la charrette, faites par l'artisan ou par le joueur. */
    public static final RegistryObject<Item> WHEEL = ITEMS.register("wheel", () -> new Item(new Item.Properties().stacksTo(16)));
    public static final RegistryObject<Item> CART = ITEMS.register("cart",
            () -> new fr.colonie.transport.CartItem(fr.colonie.transport.CartEntity.CART, new Item.Properties().stacksTo(1)));
    /** Des voitures de plus en plus grandes (et chères) : deux coffres doubles, quatre, puis huit. */
    public static final RegistryObject<Item> WAGON = ITEMS.register("wagon",
            () -> new fr.colonie.transport.CartItem(fr.colonie.transport.CartEntity.WAGON, new Item.Properties().stacksTo(1)));
    public static final RegistryObject<Item> CHARIOT = ITEMS.register("chariot",
            () -> new fr.colonie.transport.CartItem(fr.colonie.transport.CartEntity.CHARIOT, new Item.Properties().stacksTo(1)));
    public static final RegistryObject<Item> FOURGON = ITEMS.register("fourgon",
            () -> new fr.colonie.transport.CartItem(fr.colonie.transport.CartEntity.FOURGON, new Item.Properties().stacksTo(1)));
    /** Le carrosse : une charrette couverte, avec deux roues de plus, pour voyager à quatre. */
    public static final RegistryObject<Item> COACH = ITEMS.register("coach",
            () -> new fr.colonie.transport.CartItem(fr.colonie.transport.CartEntity.COACH, new Item.Properties().stacksTo(1)));

    /** Guilde des bâtisseurs : le parchemin de chantier, pour placer un bâtiment commandé (hologramme). */
    public static final RegistryObject<Item> SITE_SCROLL = ITEMS.register("site_scroll",
            () -> new fr.colonie.construction.SiteScrollItem(new Item.Properties().stacksTo(1)));

    public static final RegistryObject<BlockItem> CEMETERY_ITEM = blockItem("cemetery", CEMETERY);
    public static final RegistryObject<BlockItem> GRAVE_ITEM = blockItem("grave", GRAVE);

    // ---- entité ----
    public static final RegistryObject<EntityType<ColonistEntity>> COLONIST = ENTITIES.register("colonist",
            () -> EntityType.Builder.of(ColonistEntity::new, MobCategory.MISC)
                    .sized(0.6f, 1.8f)
                    .clientTrackingRange(10)
                    .build("colonist"));

    /** La voiture posée au sol (charrette ou carrosse). */
    public static final RegistryObject<EntityType<fr.colonie.transport.CartEntity>> CART_ENTITY = ENTITIES.register("cart",
            () -> EntityType.Builder.<fr.colonie.transport.CartEntity>of(fr.colonie.transport.CartEntity::new, MobCategory.MISC)
                    .sized(1.6f, 1.0f)
                    .clientTrackingRange(10)
                    .updateInterval(2)
                    .build("cart"));

    public static final RegistryObject<Item> COLONIST_SPAWN_EGG = ITEMS.register("colonist_spawn_egg",
            () -> new ForgeSpawnEggItem(COLONIST, 0xC8A064, 0x2F7D32, new Item.Properties()));

    // ---- bloc-entité ----
    public static final RegistryObject<BlockEntityType<TownHallBlockEntity>> TOWN_HALL_BE = BLOCK_ENTITIES.register("town_hall",
            () -> BlockEntityType.Builder.of(TownHallBlockEntity::new, TOWN_HALL.get()).build(null));
    /** La table de métier : une pour chaque hutte, sauf l'échoppe du marchand (son étal est un coffre). */
    public static final RegistryObject<BlockEntityType<WorkTableBlockEntity>> WORK_TABLE_BE = BLOCK_ENTITIES.register("work_table",
            () -> BlockEntityType.Builder.of(WorkTableBlockEntity::new, BLOCKS.getEntries().stream().map(RegistryObject::get)
                    .filter(b -> b instanceof HutBlock h && h.job() != JobType.MERCHANT).toArray(Block[]::new)).build(null));

    // ---- écrans avec cases ----
    public static final RegistryObject<MenuType<WorkTableMenu>> WORK_TABLE_MENU = MENUS.register("work_table",
            () -> net.minecraftforge.common.extensions.IForgeMenuType.create(WorkTableMenu::new));

    public static final RegistryObject<BlockEntityType<GraveBlockEntity>> GRAVE_BE = BLOCK_ENTITIES.register("grave",
            () -> BlockEntityType.Builder.of(GraveBlockEntity::new, GRAVE.get()).build(null));

    // ---- onglet créatif ----
    public static final RegistryObject<CreativeModeTab> TAB = TABS.register("colonie",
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
                        output.accept(HUT_MERCHANT_ITEM.get());
                        output.accept(TRADE_COUNTER_ITEM.get());
                        output.accept(HUT_ENGINEER_ITEM.get());
                        output.accept(HUT_ARTISAN_ITEM.get());
                        output.accept(HUT_BREEDER_ITEM.get());
                        output.accept(HUT_HEALER_ITEM.get());
                        output.accept(WHEEL.get());
                        output.accept(CART.get());
                        output.accept(WAGON.get());
                        output.accept(CHARIOT.get());
                        output.accept(FOURGON.get());
                        output.accept(COACH.get());
                        output.accept(CEMETERY_ITEM.get());
                        GUILD_ITEMS.forEach(i -> output.accept(i.get()));
                        output.accept(COLONIST_SPAWN_EGG.get());
                    })
                    .build());
}
