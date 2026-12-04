package fr.colonie.dungeon;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.storage.loot.LootTable;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/** Un modèle de donjon, lu depuis {@code data/<espace>/colonie_dungeons/<nom>.json}. */
public record DungeonDef(ResourceLocation id, String name, int rooms, Block wall, Block wallAlt, Block floor, Block light,
                         List<EntityType<?>> mobs, Boss boss, ResourceKey<LootTable> loot, ResourceKey<LootTable> bossLoot,
                         int depth, int minDistance, int maxDistance, int renown, int floors) {

    public record Boss(EntityType<?> entity, String name, double health, double damage, double armor, double speed,
                       @Nullable EntityType<?> minions, int minionCount, @Nullable Item weapon) {}

    public static DungeonDef parse(ResourceLocation id, JsonObject json) {
        List<EntityType<?>> mobs = new ArrayList<>();
        for (JsonElement e : GsonHelper.getAsJsonArray(json, "mobs")) mobs.add(entity(e.getAsString()));
        JsonObject b = GsonHelper.getAsJsonObject(json, "boss");
        Boss boss = new Boss(entity(GsonHelper.getAsString(b, "entity")), GsonHelper.getAsString(b, "name"),
                GsonHelper.getAsDouble(b, "health", 150), GsonHelper.getAsDouble(b, "damage", 8),
                GsonHelper.getAsDouble(b, "armor", 6), GsonHelper.getAsDouble(b, "speed", 0.28),
                b.has("minions") ? entity(GsonHelper.getAsString(b, "minions")) : null,
                GsonHelper.getAsInt(b, "minion_count", 3),
                b.has("weapon") ? item(GsonHelper.getAsString(b, "weapon")) : null);
        var distance = GsonHelper.getAsJsonArray(json, "distance", null);
        int min = distance != null ? distance.get(0).getAsInt() : 150;
        int max = distance != null ? distance.get(1).getAsInt() : 350;
        return new DungeonDef(id, GsonHelper.getAsString(json, "name"), GsonHelper.getAsInt(json, "rooms", 4),
                block(GsonHelper.getAsString(json, "wall", "minecraft:stone_bricks")),
                block(GsonHelper.getAsString(json, "wall_alt", "minecraft:mossy_stone_bricks")),
                block(GsonHelper.getAsString(json, "floor", "minecraft:cobblestone")),
                block(GsonHelper.getAsString(json, "light", "minecraft:lantern")),
                mobs, boss, loot(GsonHelper.getAsString(json, "loot", "minecraft:chests/simple_dungeon")),
                loot(GsonHelper.getAsString(json, "boss_loot", "minecraft:chests/ruined_portal")),
                GsonHelper.getAsInt(json, "depth", 16), min, Math.max(min, max), GsonHelper.getAsInt(json, "renown", 40),
                Math.max(1, GsonHelper.getAsInt(json, "floors", 10)));
    }

    private static EntityType<?> entity(String s) {
        return BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(s))
                .orElseThrow(() -> new IllegalArgumentException("créature inconnue : " + s));
    }

    private static Block block(String s) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(s))
                .orElseThrow(() -> new IllegalArgumentException("bloc inconnu : " + s));
    }

    private static Item item(String s) {
        Item i = BuiltInRegistries.ITEM.get(ResourceLocation.parse(s));
        if (i == Items.AIR) throw new IllegalArgumentException("objet inconnu : " + s);
        return i;
    }

    private static ResourceKey<LootTable> loot(String s) {
        return ResourceKey.create(Registries.LOOT_TABLE, ResourceLocation.parse(s));
    }
}
