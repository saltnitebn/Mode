package fr.colonie.quest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import fr.colonie.colony.JobType;
import fr.colonie.skills.Skill;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Une quête, lue depuis {@code data/<espace>/colonie_quests/<nom>.json}. Voir {@code docs/QUETES.md} pour le format.
 */
public record QuestDef(ResourceLocation id, String title, String description, Giver giver, @Nullable JobType job,
                       int minTrust, List<ResourceLocation> requires, boolean requiresFounded, boolean repeatable,
                       int cooldownDays, List<Objective> objectives, Rewards rewards, int minRank, boolean deliverElsewhere) {

    /** Qui donne la quête : un PNJ (à rendre auprès de lui) ou la colonie elle-même (objectifs du seigneur). */
    public enum Giver { NPC, COLONY, MERCHANT_GUILD, ADVENTURER_GUILD, LORD;

        /** Guilde concernée (0 marchande, 1 aventuriers), ou -1. */
        public int guild() {
            return this == MERCHANT_GUILD ? 0 : this == ADVENTURER_GUILD ? 1 : -1;
        }
    }

    public enum ObjectiveType { DELIVER, KILL, COLONY, DUNGEON, VISIT }

    /** Statistiques de colonie pour les objectifs « colony ». */
    public enum ColonyStat { POPULATION, HOMES, HUTS, CEMETERY, TREASURY, FOUNDED, RENOWN }

    public record Objective(ObjectiveType type, @Nullable Item item, @Nullable TagKey<Item> itemTag,
                            @Nullable EntityType<?> entity, @Nullable TagKey<EntityType<?>> entityTag,
                            @Nullable ColonyStat stat, @Nullable ResourceLocation dungeon, int count, @Nullable String site) {

        public boolean matchesItem(ItemStack s) {
            if (s.isEmpty()) return false;
            if (item != null) return s.is(item);
            return itemTag != null && s.is(itemTag);
        }

        public boolean matchesEntity(EntityType<?> type) {
            if (entity != null) return entity == type;
            return entityTag != null && type.is(entityTag);
        }

        /** Ce qu'il faut faire, en clair. */
        public Component describe() {
            return switch (type) {
                case DELIVER -> Component.translatable("quest.colonie.obj.deliver", count,
                        item != null ? item.getDescription() : Component.literal("#" + itemTag.location().getPath()));
                case KILL -> Component.translatable("quest.colonie.obj.kill", count,
                        entity != null ? entity.getDescription() : Component.literal("#" + entityTag.location().getPath()));
                case COLONY -> Component.translatable("quest.colonie.obj.colony." + stat.name().toLowerCase(), count);
                case DUNGEON -> Component.translatable("quest.colonie.obj.dungeon",
                        fr.colonie.dungeon.DungeonLoader.name(dungeon));
                case VISIT -> {
                    fr.colonie.world.SiteKind k = site == null ? null : fr.colonie.world.SiteKind.byId(site);
                    yield Component.translatable("quest.colonie.obj.visit", k == null ? Component.translatable("quest.colonie.obj.visit_any") : k.displayName());
                }
            };
        }
    }

    public record Rewards(int treasury, List<ItemStack> items, int renown, double trust, int reputation,
                          @Nullable Skill skill, long xp, int guildPoints) {}

    // ---------------- lecture JSON ----------------

    public static QuestDef parse(ResourceLocation id, JsonObject json) {
        String title = GsonHelper.getAsString(json, "title");
        String description = GsonHelper.getAsString(json, "description", "");
        Giver giver = switch (GsonHelper.getAsString(json, "giver", "npc")) {
            case "colony" -> Giver.COLONY;
            case "merchant_guild" -> Giver.MERCHANT_GUILD;
            case "adventurer_guild" -> Giver.ADVENTURER_GUILD;
            case "lord" -> Giver.LORD;
            default -> Giver.NPC;
        };
        JobType job = json.has("job") ? JobType.byName(GsonHelper.getAsString(json, "job")) : null;
        int minTrust = GsonHelper.getAsInt(json, "min_trust", 0);
        List<ResourceLocation> requires = new ArrayList<>();
        for (JsonElement e : GsonHelper.getAsJsonArray(json, "requires", new JsonArray())) {
            requires.add(ResourceLocation.parse(e.getAsString()));
        }
        boolean founded = GsonHelper.getAsBoolean(json, "requires_founded", false);
        boolean repeatable = GsonHelper.getAsBoolean(json, "repeatable", false);
        int cooldown = GsonHelper.getAsInt(json, "cooldown_days", 3);
        List<Objective> objectives = new ArrayList<>();
        for (JsonElement e : GsonHelper.getAsJsonArray(json, "objectives")) objectives.add(objective(e.getAsJsonObject()));
        if (objectives.isEmpty()) throw new IllegalArgumentException("aucun objectif");
        Rewards rewards = rewards(GsonHelper.getAsJsonObject(json, "rewards", new JsonObject()));
        return new QuestDef(id, title, description, giver, job, minTrust, requires, founded, repeatable, cooldown,
                objectives, rewards, GsonHelper.getAsInt(json, "min_rank", 0), GsonHelper.getAsBoolean(json, "deliver_elsewhere", false));
    }

    private static Objective objective(JsonObject o) {
        ObjectiveType type = ObjectiveType.valueOf(GsonHelper.getAsString(o, "type").toUpperCase());
        int count = GsonHelper.getAsInt(o, "count", 1);
        return switch (type) {
            case DELIVER -> {
                String s = GsonHelper.getAsString(o, "item");
                if (s.startsWith("#")) {
                    yield new Objective(type, null, TagKey.create(Registries.ITEM, ResourceLocation.parse(s.substring(1))),
                            null, null, null, null, count, null);
                }
                Item item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(s))
                        .orElseThrow(() -> new IllegalArgumentException("objet inconnu : " + s));
                yield new Objective(type, item, null, null, null, null, null, count, null);
            }
            case KILL -> {
                String s = GsonHelper.getAsString(o, "entity");
                if (s.startsWith("#")) {
                    yield new Objective(type, null, null, null,
                            TagKey.create(Registries.ENTITY_TYPE, ResourceLocation.parse(s.substring(1))), null, null, count, null);
                }
                EntityType<?> et = BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(s))
                        .orElseThrow(() -> new IllegalArgumentException("créature inconnue : " + s));
                yield new Objective(type, null, null, et, null, null, null, count, null);
            }
            case COLONY -> new Objective(type, null, null, null, null,
                    ColonyStat.valueOf(GsonHelper.getAsString(o, "stat").toUpperCase()), null, count, null);
            case DUNGEON -> new Objective(type, null, null, null, null, null,
                    ResourceLocation.parse(GsonHelper.getAsString(o, "dungeon")), 1, null);
            case VISIT -> new Objective(type, null, null, null, null, null, null, 1, GsonHelper.getAsString(o, "site", "any"));
        };
    }

    private static Rewards rewards(JsonObject o) {
        List<ItemStack> items = new ArrayList<>();
        for (JsonElement e : GsonHelper.getAsJsonArray(o, "items", new JsonArray())) {
            JsonObject io = e.getAsJsonObject();
            String s = GsonHelper.getAsString(io, "item");
            Item item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(s))
                    .orElseThrow(() -> new IllegalArgumentException("objet inconnu : " + s));
            items.add(new ItemStack(item, GsonHelper.getAsInt(io, "count", 1)));
        }
        Skill skill = null;
        long xp = 0;
        if (o.has("xp")) {
            JsonObject xo = GsonHelper.getAsJsonObject(o, "xp");
            skill = Skill.byId(GsonHelper.getAsString(xo, "skill"));
            xp = GsonHelper.getAsLong(xo, "amount", 0);
        }
        return new Rewards(GsonHelper.getAsInt(o, "treasury", 0), items, GsonHelper.getAsInt(o, "renown", 0),
                GsonHelper.getAsFloat(o, "trust", 1f), GsonHelper.getAsInt(o, "reputation", 3), skill, xp,
                GsonHelper.getAsInt(o, "guild_points", 0));
    }
}
