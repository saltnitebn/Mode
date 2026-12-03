package fr.colonie.player;

import fr.colonie.skills.Skill;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Les 10 classes. Une classe = un style de jeu : kit de départ, compétences de départ,
 * 4 compétences actives, 3 branches de talents, bonus de mana. Choix définitif.
 */
public enum PlayerClass {
    SWORDSMAN("swordsman", 0,
            Map.of(Skill.COMBAT, 10, Skill.FORGE, 4),
            List.of(Ability.CHARGE, Ability.PARRY, Ability.WARCRY, Ability.WHIRLWIND),
            List.of(TalentEffect.MELEE_DAMAGE, TalentEffect.ARMOR, TalentEffect.MAX_HEALTH),
            () -> List.of(new ItemStack(Items.IRON_SWORD), new ItemStack(Items.SHIELD),
                    new ItemStack(Items.LEATHER_CHESTPLATE), new ItemStack(Items.LEATHER_LEGGINGS), new ItemStack(Items.BREAD, 8))),
    ARCHER("archer", 0,
            Map.of(Skill.TIR, 10, Skill.FURTIVITE, 4),
            List.of(Ability.POWER_SHOT, Ability.VOLLEY, Ability.TRAP, Ability.TRACKING),
            List.of(TalentEffect.RANGED_DAMAGE, TalentEffect.MOVE_SPEED, TalentEffect.COOLDOWN),
            () -> List.of(new ItemStack(Items.BOW), new ItemStack(Items.ARROW, 48), named(Items.STONE_SWORD, "dagger"),
                    new ItemStack(Items.LEATHER_HELMET), new ItemStack(Items.LEATHER_BOOTS), new ItemStack(Items.BREAD, 8))),
    MAGE("mage", 30,
            Map.of(Skill.MAGIE, 10, Skill.PERSUASION, 3),
            List.of(Ability.FIREBALL, Ability.BARRIER, Ability.LIGHT, Ability.BLINK),
            List.of(TalentEffect.SPELL_POWER, TalentEffect.MANA, TalentEffect.MANA_REGEN),
            () -> List.of(named(Items.BLAZE_ROD, "staff"), named(Items.BOOK, "grimoire"),
                    dyed(Items.LEATHER_CHESTPLATE, DyeColor.PURPLE), new ItemStack(Items.LAPIS_LAZULI, 8), new ItemStack(Items.BREAD, 8))),
    PRIEST("priest", 20,
            Map.of(Skill.SOIN, 10, Skill.MAGIE, 4),
            List.of(Ability.HEAL, Ability.BLESSING, Ability.PURIFY, Ability.GRACE),
            List.of(TalentEffect.HEAL_POWER, TalentEffect.MANA, TalentEffect.MAX_HEALTH),
            () -> List.of(named(Items.IRON_SHOVEL, "mace"), dyed(Items.LEATHER_CHESTPLATE, DyeColor.WHITE),
                    new ItemStack(Items.GOLDEN_APPLE, 2), new ItemStack(Items.BREAD, 8))),
    THIEF("thief", 0,
            Map.of(Skill.FURTIVITE, 10, Skill.COMBAT, 4),
            List.of(Ability.VANISH, Ability.BACKSTAB, Ability.PICKPOCKET, Ability.SMOKE),
            List.of(TalentEffect.MOVE_SPEED, TalentEffect.MELEE_DAMAGE, TalentEffect.COOLDOWN),
            () -> List.of(named(Items.IRON_SWORD, "dagger"), dyed(Items.LEATHER_BOOTS, DyeColor.BLACK),
                    dyed(Items.LEATHER_HELMET, DyeColor.BLACK), new ItemStack(Items.GOLD_NUGGET, 16), new ItemStack(Items.BREAD, 8))),
    MERCHANT("merchant", 10,
            Map.of(Skill.COMMERCE, 10, Skill.PERSUASION, 6),
            List.of(Ability.APPRAISE, Ability.BARGAIN, Ability.ELOQUENCE, Ability.CARAVAN),
            List.of(TalentEffect.TRUST_GAIN, TalentEffect.LUCK, TalentEffect.MOVE_SPEED),
            () -> List.of(new ItemStack(Items.EMERALD, 10), new ItemStack(Items.GOLD_NUGGET, 32), new ItemStack(Items.CHEST),
                    new ItemStack(Items.LEAD), new ItemStack(Items.BREAD, 16))),
    SMITH("smith", 0,
            Map.of(Skill.FORGE, 10, Skill.MINAGE, 6),
            List.of(Ability.REPAIR, Ability.SHARPEN, Ability.IRON_SKIN, Ability.HAMMER_BLOW),
            List.of(TalentEffect.CRAFT_QUALITY, TalentEffect.ARMOR, TalentEffect.MAX_HEALTH),
            () -> List.of(named(Items.IRON_PICKAXE, "hammer"), new ItemStack(Items.ANVIL), new ItemStack(Items.IRON_INGOT, 10),
                    new ItemStack(Items.COAL, 16), new ItemStack(Items.BREAD, 8))),
    FARMER("farmer", 0,
            Map.of(Skill.AGRICULTURE, 10, Skill.CUISINE, 6, Skill.BUCHERONNAGE, 4),
            List.of(Ability.GREEN_THUMB, Ability.HARVEST, Ability.ENDURANCE, Ability.COMPANION),
            List.of(TalentEffect.GATHER_YIELD, TalentEffect.MAX_HEALTH, TalentEffect.MOVE_SPEED),
            () -> List.of(new ItemStack(Items.IRON_HOE), new ItemStack(Items.WHEAT_SEEDS, 16), new ItemStack(Items.CARROT, 8),
                    new ItemStack(Items.POTATO, 8), new ItemStack(Items.BONE_MEAL, 16), new ItemStack(Items.BREAD, 8))),
    BARD("bard", 15,
            Map.of(Skill.PERSUASION, 10, Skill.COMMERCE, 4),
            List.of(Ability.CHARM, Ability.INSPIRATION, Ability.LULLABY, Ability.RUMORS),
            List.of(TalentEffect.TRUST_GAIN, TalentEffect.SPELL_POWER, TalentEffect.COOLDOWN),
            () -> List.of(named(Items.GOAT_HORN, "lute"), new ItemStack(Items.NOTE_BLOCK), new ItemStack(Items.MUSIC_DISC_CAT),
                    new ItemStack(Items.GOLD_NUGGET, 16), new ItemStack(Items.BREAD, 8))),
    BRIGAND("brigand", 0,
            Map.of(Skill.COMBAT, 10, Skill.FURTIVITE, 5),
            List.of(Ability.AMBUSH, Ability.HOLDUP, Ability.KNOCKOUT, Ability.TERROR),
            List.of(TalentEffect.MELEE_DAMAGE, TalentEffect.MAX_HEALTH, TalentEffect.LUCK),
            () -> List.of(named(Items.IRON_AXE, "hatchet"), dyed(Items.LEATHER_HELMET, DyeColor.BROWN),
                    dyed(Items.LEATHER_CHESTPLATE, DyeColor.BROWN), new ItemStack(Items.LEAD, 2),
                    new ItemStack(Items.GOLD_NUGGET, 4), new ItemStack(Items.BREAD, 8)));

    private final String id;
    private final int manaBonus;
    private final Map<Skill, Integer> startSkills;
    private final List<Ability> abilities;
    private final List<TalentEffect> branches;
    private final Supplier<List<ItemStack>> kit;

    PlayerClass(String id, int manaBonus, Map<Skill, Integer> startSkills, List<Ability> abilities,
                List<TalentEffect> branches, Supplier<List<ItemStack>> kit) {
        this.id = id;
        this.manaBonus = manaBonus;
        this.startSkills = startSkills;
        this.abilities = abilities;
        this.branches = branches;
        this.kit = kit;
    }

    public String id() {
        return id;
    }

    public int manaBonus() {
        return manaBonus;
    }

    public Map<Skill, Integer> startSkills() {
        return startSkills;
    }

    public List<Ability> abilities() {
        return abilities;
    }

    public List<TalentEffect> branches() {
        return branches;
    }

    public List<ItemStack> kit() {
        return kit.get();
    }

    public Component displayName() {
        return Component.translatable("class.colonie." + id);
    }

    @Nullable
    public static PlayerClass byId(String id) {
        for (PlayerClass c : values()) {
            if (c.id.equals(id)) return c;
        }
        return null;
    }

    private static ItemStack named(net.minecraft.world.item.Item item, String key) {
        ItemStack s = new ItemStack(item);
        s.set(DataComponents.CUSTOM_NAME, Component.translatable("item.colonie.kit." + key));
        return s;
    }

    private static ItemStack dyed(net.minecraft.world.item.Item item, DyeColor color) {
        ItemStack s = new ItemStack(item);
        s.set(DataComponents.DYED_COLOR, new DyedItemColor(color.getTextureDiffuseColor(), true));
        return s;
    }
}
