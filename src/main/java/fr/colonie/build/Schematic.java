package fr.colonie.build;

import com.mojang.serialization.Dynamic;
import fr.colonie.ColonieMod;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.BlockStateData;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Une construction importée d'un fichier de schématique, reproduite bloc pour bloc.
 * <p>
 * Formats lus : Sponge v2 et v3 ({@code .schem}, WorldEdit) et l'ancien MCEdit ({@code .schematic}, numéros de
 * blocs d'avant la 1.13). Les blocs et les blocs-entités (coffres, panneaux…) d'une version plus ancienne sont
 * mis à jour par les convertisseurs du jeu ; les blocs d'une version plus récente qui n'existent pas encore
 * sont remplacés par leur plus proche équivalent ({@link #REPLACEMENTS}) ; les blocs « infestés » redeviennent
 * des blocs normaux. Les fichiers sont dans {@code data/colonie/schematics/}.
 */
public final class Schematic {
    public final String name;
    public final int w, h, l;
    final BlockState[] palette;
    /** Indice dans la palette, en {@code (y * l + z) * w + x}. */
    final int[] blocks;
    /** Données des blocs-entités, par position (même indice que {@link #blocks}). */
    final Map<Integer, CompoundTag> blockEntities = new HashMap<>();

    /** Emprise (x0, z0, x1, z1 exclus) du monument posé par {@link #withCentrePiece}, sinon null. */
    @Nullable
    public int[] centrePiece;

    private Schematic(String name, int w, int h, int l, BlockState[] palette, int[] blocks) {
        this.name = name;
        this.w = w;
        this.h = h;
        this.l = l;
        this.palette = palette;
        this.blocks = blocks;
    }

    private static final Map<String, Schematic> CACHE = new HashMap<>();

    /** Blocs plus récents que le jeu (ou disparus) : équivalent le plus proche. Les propriétés communes sont gardées. */
    static final Map<String, String> REPLACEMENTS = Map.ofEntries(
            Map.entry("minecraft:iron_chain", "minecraft:chain"),
            Map.entry("minecraft:pale_moss_block", "minecraft:moss_block"),
            Map.entry("minecraft:pale_moss_carpet", "minecraft:moss_carpet"),
            Map.entry("minecraft:pale_hanging_moss", "minecraft:air"),
            Map.entry("minecraft:tall_dry_grass", "minecraft:dead_bush"),
            Map.entry("minecraft:short_dry_grass", "minecraft:dead_bush"),
            Map.entry("minecraft:firefly_bush", "minecraft:fern"),
            Map.entry("minecraft:bush", "minecraft:fern"),
            Map.entry("minecraft:leaf_litter", "minecraft:air"),
            Map.entry("minecraft:wildflowers", "minecraft:pink_petals"),
            Map.entry("minecraft:cactus_flower", "minecraft:air"),
            Map.entry("minecraft:resin_block", "minecraft:orange_terracotta"),
            Map.entry("minecraft:resin_bricks", "minecraft:terracotta"),
            Map.entry("minecraft:chiseled_resin_bricks", "minecraft:chiseled_red_sandstone"),
            Map.entry("minecraft:resin_clump", "minecraft:air"),
            Map.entry("minecraft:creaking_heart", "minecraft:oak_log"),
            Map.entry("minecraft:dried_ghast", "minecraft:air"));

    /** Charge (une fois) une schématique livrée avec le mod. Null si le fichier manque ou est illisible. */
    @Nullable
    public static synchronized Schematic get(String file, HolderGetter<Block> blocks) {
        if (CACHE.containsKey(file)) return CACHE.get(file);
        // « ville+monument@dx,dz » : le monument posé au centre de la ville (décalé de dx, dz)
        int plus = file.indexOf('+');
        if (plus > 0) {
            String rest = file.substring(plus + 1);
            int at = rest.indexOf('@');
            int dx = 0, dz = 0;
            if (at >= 0) {
                String[] d = rest.substring(at + 1).split(",");
                dx = Integer.parseInt(d[0].trim());
                dz = Integer.parseInt(d[1].trim());
                rest = rest.substring(0, at);
            }
            Schematic base = get(file.substring(0, plus), blocks), over = get(rest, blocks);
            Schematic s = null;
            if (base != null && over != null) {
                long t0 = System.currentTimeMillis();
                s = withCentrePiece(file, base, over, (base.w - over.w) / 2 + dx, (base.l - over.l) / 2 + dz);
                ColonieMod.LOGGER.info("Schématique {} assemblée en {} ms", file, System.currentTimeMillis() - t0);
            }
            CACHE.put(file, s);
            return s;
        }
        Schematic s = null;
        try (InputStream in = Schematic.class.getResourceAsStream("/data/" + ColonieMod.MODID + "/schematics/" + file)) {
            if (in == null) {
                ColonieMod.LOGGER.error("Schématique introuvable : {}", file);
            } else {
                long t0 = System.currentTimeMillis();
                s = read(file, NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap()), blocks);
                ColonieMod.LOGGER.info("Schématique {} chargée : {}×{}×{} en {} ms", file, s.w, s.h, s.l, System.currentTimeMillis() - t0);
            }
        } catch (Exception e) {
            ColonieMod.LOGGER.error("Schématique illisible : {}", file, e);
        }
        CACHE.put(file, s);
        return s;
    }

    static Schematic read(String name, CompoundTag root, HolderGetter<Block> blocks) {
        CompoundTag tag = root.contains("Schematic", Tag.TAG_COMPOUND) ? root.getCompound("Schematic") : root;
        if (tag.contains("Blocks", Tag.TAG_BYTE_ARRAY)) return readLegacy(name, tag, blocks);
        int w = tag.getShort("Width") & 0xFFFF, h = tag.getShort("Height") & 0xFFFF, l = tag.getShort("Length") & 0xFFFF;
        int dataVersion = tag.getInt("DataVersion");
        CompoundTag paletteTag;
        byte[] data;
        ListTag bes;
        boolean v3 = tag.contains("Blocks", Tag.TAG_COMPOUND);
        if (v3) {
            CompoundTag b = tag.getCompound("Blocks");
            paletteTag = b.getCompound("Palette");
            data = b.getByteArray("Data");
            bes = b.getList("BlockEntities", Tag.TAG_COMPOUND);
        } else {
            paletteTag = tag.getCompound("Palette");
            data = tag.getByteArray("BlockData");
            bes = tag.getList("BlockEntities", Tag.TAG_COMPOUND);
            if (bes.isEmpty()) bes = tag.getList("TileEntities", Tag.TAG_COMPOUND);
        }
        BlockState[] palette = new BlockState[paletteTag.size()];
        for (String key : paletteTag.getAllKeys()) {
            int id = paletteTag.getInt(key);
            if (id >= 0 && id < palette.length) palette[id] = state(key, dataVersion, blocks);
        }
        for (int i = 0; i < palette.length; i++) if (palette[i] == null) palette[i] = Blocks.AIR.defaultBlockState();
        int[] ids = new int[w * h * l];
        int i = 0, n = 0;
        while (i < data.length && n < ids.length) {
            int v = 0, shift = 0;
            byte b;
            do {
                b = data[i++];
                v |= (b & 0x7F) << shift;
                shift += 7;
            } while ((b & 0x80) != 0 && i < data.length);
            ids[n++] = v;
        }
        Schematic s = new Schematic(name, w, h, l, palette, ids);
        for (int k = 0; k < bes.size(); k++) {
            CompoundTag be = bes.getCompound(k);
            int[] pos = be.getIntArray("Pos");
            if (pos.length < 3) continue;
            CompoundTag flat = v3 && be.contains("Data", Tag.TAG_COMPOUND) ? be.getCompound("Data").copy() : be.copy();
            flat.remove("Pos");
            String id = be.getString("Id");
            if (!id.isEmpty()) flat.putString("id", id);
            flat.putInt("x", pos[0]);
            flat.putInt("y", pos[1]);
            flat.putInt("z", pos[2]);
            CompoundTag fixed = fixBlockEntity(flat, dataVersion);
            if (fixed != null) s.blockEntities.put(s.index(pos[0], pos[1], pos[2]), fixed);
        }
        return s;
    }

    /** Ancien format MCEdit : numéros de blocs (+ AddBlocks) et données sur 4 bits. */
    private static Schematic readLegacy(String name, CompoundTag tag, HolderGetter<Block> blocks) {
        int w = tag.getShort("Width") & 0xFFFF, h = tag.getShort("Height") & 0xFFFF, l = tag.getShort("Length") & 0xFFFF;
        byte[] raw = tag.getByteArray("Blocks");
        byte[] meta = tag.getByteArray("Data");
        byte[] add = tag.getByteArray("AddBlocks");
        Map<Integer, Integer> legacyToPalette = new HashMap<>();
        java.util.List<BlockState> palette = new java.util.ArrayList<>();
        int[] ids = new int[w * h * l];
        for (int i = 0; i < ids.length && i < raw.length; i++) {
            int id = raw[i] & 0xFF;
            if (add.length > i >> 1) id |= ((i & 1) == 0 ? add[i >> 1] & 0x0F : (add[i >> 1] & 0xF0) >> 4) << 8;
            int key = id << 4 | (i < meta.length ? meta[i] & 0x0F : 0);
            Integer p = legacyToPalette.get(key);
            if (p == null) {
                BlockState st = Blocks.AIR.defaultBlockState();
                try {
                    Dynamic<?> d = BlockStateData.getTag(key);
                    CompoundTag t = (CompoundTag) d.convert(NbtOps.INSTANCE).getValue();
                    st = fromTag(t, 1451, blocks);
                } catch (Exception ignored) {
                    // numéro inconnu : air
                }
                p = palette.size();
                palette.add(st);
                legacyToPalette.put(key, p);
            }
            ids[i] = p;
        }
        Schematic s = new Schematic(name, w, h, l, palette.toArray(new BlockState[0]), ids);
        ListTag tes = tag.getList("TileEntities", Tag.TAG_COMPOUND);
        for (int k = 0; k < tes.size(); k++) {
            CompoundTag te = tes.getCompound(k).copy();
            int x = te.getInt("x"), y = te.getInt("y"), z = te.getInt("z");
            CompoundTag fixed = fixBlockEntity(te, 99);
            if (fixed != null && x >= 0 && y >= 0 && z >= 0 && x < w && y < h && z < l) s.blockEntities.put(s.index(x, y, z), fixed);
        }
        return s;
    }

    /** « minecraft:oak_stairs[facing=east,half=top] » → bloc d'aujourd'hui (mis à jour, remplacé ou air). */
    private static BlockState state(String text, int dataVersion, HolderGetter<Block> blocks) {
        CompoundTag t = new CompoundTag();
        int br = text.indexOf('[');
        String name = br < 0 ? text : text.substring(0, br);
        t.putString("Name", name);
        if (br >= 0 && text.endsWith("]")) {
            CompoundTag props = new CompoundTag();
            for (String kv : text.substring(br + 1, text.length() - 1).split(",")) {
                int eq = kv.indexOf('=');
                if (eq > 0) props.putString(kv.substring(0, eq).trim(), kv.substring(eq + 1).trim());
            }
            t.put("Properties", props);
        }
        return fromTag(t, dataVersion, blocks);
    }

    private static int currentVersion() {
        return SharedConstants.getCurrentVersion().getDataVersion().getVersion();
    }

    private static BlockState fromTag(CompoundTag t, int dataVersion, HolderGetter<Block> blocks) {
        int now = currentVersion();
        if (dataVersion > 0 && dataVersion < now) {
            try {
                t = (CompoundTag) DataFixers.getDataFixer().update(References.BLOCK_STATE, new Dynamic<>(NbtOps.INSTANCE, t), dataVersion, now).getValue();
            } catch (Exception ignored) {
                // on garde tel quel
            }
        }
        String name = t.getString("Name");
        String repl = REPLACEMENTS.get(name);
        if (repl == null && !name.isEmpty()) {
            ResourceLocation rl = ResourceLocation.tryParse(name);
            if (rl == null || !BuiltInRegistries.BLOCK.containsKey(rl)) repl = guess(name);
        }
        if (repl != null) {
            t = t.copy();
            t.put("Name", StringTag.valueOf(repl));
        }
        BlockState st = NbtUtils.readBlockState(blocks, t);
        return uninfest(st);
    }

    /** Équivalents pour les familles de blocs plus récentes (étagères, cuivre, chêne pâle…). */
    private static String guess(String name) {
        String n = name.replace("minecraft:", "");
        int pale = n.indexOf("pale_oak_");
        if (pale >= 0) return "minecraft:" + paleOak(n.substring(pale + "pale_oak_".length()), n.startsWith("stripped_"));
        java.util.regex.Matcher wool = WOOL_SHAPE.matcher(n);
        if (wool.matches()) {
            String base = WOOL_LOOK.getOrDefault(wool.group(1), "stone");
            return "minecraft:" + base + "_" + wool.group(2);
        }
        if (n.endsWith("_shelf")) {
            String wood = n.substring(0, n.length() - "_shelf".length());
            return BuiltInRegistries.BLOCK.containsKey(ResourceLocation.withDefaultNamespace(wood + "_trapdoor"))
                    ? "minecraft:" + wood + "_trapdoor" : "minecraft:spruce_trapdoor";
        }
        if (n.contains("copper_golem_statue")) return "minecraft:air";
        if (n.contains("copper_chest")) return "minecraft:chest";
        if (n.contains("copper_bars")) return "minecraft:iron_bars";
        if (n.contains("copper_chain")) return "minecraft:chain";
        if (n.contains("copper_lantern")) return "minecraft:lantern";
        if (n.contains("copper_torch")) return "minecraft:torch";
        if (n.contains("lightning_rod")) return "minecraft:lightning_rod";
        return "minecraft:air";
    }

    /** Le chêne pâle est presque blanc : quartz pour les pans de mur, bouleau pour les petites pièces de bois. */
    private static String paleOak(String part, boolean stripped) {
        return switch (part) {
            case "planks" -> "smooth_quartz";
            case "stairs" -> "smooth_quartz_stairs";
            case "slab" -> "smooth_quartz_slab";
            case "log", "wood" -> stripped ? "quartz_pillar" : "birch_" + part;
            case "shelf" -> "birch_trapdoor";
            default -> BuiltInRegistries.BLOCK.containsKey(ResourceLocation.withDefaultNamespace("birch_" + part))
                    ? "birch_" + part : "birch_planks";
        };
    }

    /** Escaliers et dalles de laine (versions récentes) : la famille d'escaliers la plus proche en couleur. */
    private static final java.util.regex.Pattern WOOL_SHAPE = java.util.regex.Pattern.compile("([a-z_]+)_wool_(stairs|slab)");
    private static final Map<String, String> WOOL_LOOK = Map.ofEntries(
            Map.entry("white", "smooth_quartz"), Map.entry("light_gray", "polished_andesite"),
            Map.entry("gray", "stone"), Map.entry("black", "blackstone"), Map.entry("brown", "spruce"),
            Map.entry("red", "mangrove"), Map.entry("orange", "acacia"), Map.entry("yellow", "bamboo"),
            Map.entry("lime", "mossy_cobblestone"), Map.entry("green", "mossy_stone_brick"),
            Map.entry("cyan", "warped"), Map.entry("light_blue", "prismarine"), Map.entry("blue", "dark_prismarine"),
            Map.entry("purple", "purpur"), Map.entry("magenta", "purpur"), Map.entry("pink", "cherry"));

    /**
     * Pose un grand monument (une cathédrale) dans une ville : le monument est mis au niveau du sol de la ville ;
     * les maisons, arbres et lampadaires qu'il touche sont retirés en entier (pas de maisons coupées en deux), leur
     * sol devient un parvis pavé comme les rues ; ce qui est plus grand (le rempart) est gardé.
     */
    static Schematic withCentrePiece(String name, Schematic base, Schematic over, int ox, int oz) {
        int gb = base.groundLevel(0, 0, base.w, base.l), go = over.groundLevel(0, 0, over.w, over.l);
        int dy = gb - go;
        int shift = Math.max(0, -dy);
        int w = base.w, l = base.l, h = Math.max(base.h + shift, over.h + dy + shift);
        java.util.List<BlockState> pal = new java.util.ArrayList<>();
        Map<BlockState, Integer> idx = new HashMap<>();
        java.util.function.ToIntFunction<BlockState> id = st -> idx.computeIfAbsent(st, k -> {
            pal.add(k);
            return pal.size() - 1;
        });
        int air = id.applyAsInt(Blocks.AIR.defaultBlockState());
        int[] out = new int[w * h * l];
        java.util.Arrays.fill(out, air);
        java.util.function.IntBinaryOperator col = (x, z) -> z * w + x;
        for (int y = 0; y < base.h; y++) for (int z = 0; z < l; z++) for (int x = 0; x < w; x++) {
            out[((y + shift) * l + z) * w + x] = id.applyAsInt(base.get(x, y, z));
        }
        int g = gb + shift; // sol de la ville dans le résultat
        // colonnes où le monument est bâti (au-dessus de son sol)
        boolean[] built = new boolean[w * l];
        int bx0 = w, bz0 = l, bx1 = -1, bz1 = -1;
        for (int z = 0; z < over.l; z++) for (int x = 0; x < over.w; x++) {
            int X = ox + x, Z = oz + z;
            if (X < 0 || Z < 0 || X >= w || Z >= l) continue;
            for (int y = go + 1; y < over.h; y++) {
                if (!over.get(x, y, z).isAir()) {
                    built[col.applyAsInt(X, Z)] = true;
                    bx0 = Math.min(bx0, X); bz0 = Math.min(bz0, Z); bx1 = Math.max(bx1, X); bz1 = Math.max(bz1, Z);
                    break;
                }
            }
        }
        // zone dégagée : le monument et 3 blocs autour
        boolean[] zone = new boolean[w * l];
        for (int z = 0; z < l; z++) for (int x = 0; x < w; x++) {
            if (!built[col.applyAsInt(x, z)]) continue;
            for (int a = -3; a <= 3; a++) for (int b = -3; b <= 3; b++) {
                int X = x + a, Z = z + b;
                if (X >= 0 && Z >= 0 && X < w && Z < l) zone[col.applyAsInt(X, Z)] = true;
            }
        }
        // bloc des rues : le plus courant au sol là où il n'y a rien au-dessus (hors herbe et terre)
        Map<Integer, Integer> streets = new HashMap<>();
        for (int z = 0; z < l; z++) for (int x = 0; x < w; x++) {
            int a = (g * l + z) * w + x;
            if (g + 1 >= h || !pal.get(out[a + w * l]).isAir()) continue;
            BlockState st = pal.get(out[a]);
            if (st.isAir() || st.is(Blocks.GRASS_BLOCK) || st.is(Blocks.DIRT) || !st.getFluidState().isEmpty()) continue;
            streets.merge(out[a], 1, Integer::sum);
        }
        int paving = streets.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey)
                .orElse(id.applyAsInt(Blocks.GRAVEL.defaultBlockState()));
        // les constructions de la ville (blocs reliés au-dessus du sol) qui touchent la zone
        int[] label = new int[w * h * l];
        java.util.ArrayDeque<Integer> queue = new java.util.ArrayDeque<>();
        boolean[] cleared = new boolean[w * l];
        int next = 0;
        for (int z = 0; z < l; z++) for (int x = 0; x < w; x++) {
            if (!zone[col.applyAsInt(x, z)]) continue;
            for (int y = g + 1; y < h; y++) {
                int start = (y * l + z) * w + x;
                if (label[start] != 0 || out[start] == air) continue;
                int lab = ++next;
                java.util.List<Integer> members = new java.util.ArrayList<>();
                int mx0 = x, mx1 = x, mz0 = z, mz1 = z;
                label[start] = lab;
                queue.add(start);
                while (!queue.isEmpty()) {
                    int c = queue.poll();
                    members.add(c);
                    int cx = c % w, cz = c / w % l, cy = c / (w * l);
                    mx0 = Math.min(mx0, cx); mx1 = Math.max(mx1, cx); mz0 = Math.min(mz0, cz); mz1 = Math.max(mz1, cz);
                    int[][] nb = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
                    for (int[] d : nb) {
                        int nx = cx + d[0], ny = cy + d[1], nz = cz + d[2];
                        if (nx < 0 || nz < 0 || nx >= w || nz >= l || ny <= g || ny >= h) continue;
                        int n = (ny * l + nz) * w + nx;
                        if (label[n] != 0 || out[n] == air) continue;
                        label[n] = lab;
                        queue.add(n);
                    }
                }
                // assez petit pour être une maison, un arbre ou un lampadaire proche : on l'enlève en entier
                if (mx0 >= bx0 - 30 && mx1 <= bx1 + 30 && mz0 >= bz0 - 30 && mz1 <= bz1 + 30) {
                    for (int c : members) {
                        out[c] = air;
                        cleared[c % (w * l)] = true;
                    }
                }
            }
        }
        // parvis : le sol des maisons enlevées et de la zone, pavé comme les rues
        for (int z = 0; z < l; z++) for (int x = 0; x < w; x++) {
            int c = col.applyAsInt(x, z);
            if (built[c] || !(zone[c] || cleared[c])) continue;
            BlockState here = pal.get(out[(g * l + z) * w + x]);
            if (!cleared[c] && !here.is(Blocks.GRASS_BLOCK) && !here.is(Blocks.DIRT)) continue; // déjà pavé : on garde
            out[(g * l + z) * w + x] = paving;
        }
        // le monument (son air aussi, mais seulement sur ses propres colonnes et au-dessus de son sol)
        for (int y = 0; y < over.h; y++) for (int z = 0; z < over.l; z++) for (int x = 0; x < over.w; x++) {
            int X = ox + x, Z = oz + z, Y = y + dy + shift;
            if (X < 0 || Z < 0 || X >= w || Z >= l || Y < 0 || Y >= h || !built[col.applyAsInt(X, Z)]) continue;
            BlockState st = over.get(x, y, z);
            if (st.isAir() && y <= go) continue;
            out[(Y * l + Z) * w + X] = id.applyAsInt(st);
        }
        Schematic s = new Schematic(name, w, h, l, pal.toArray(new BlockState[0]), out);
        base.blockEntities.forEach((i, t) -> {
            int x = i % w, z = i / w % l, y = i / (w * l) + shift;
            int j = s.index(x, y, z);
            if (s.palette[s.blocks[j]].hasBlockEntity()) {
                CompoundTag c = t.copy();
                c.putInt("y", y);
                s.blockEntities.put(j, c);
            }
        });
        over.blockEntities.forEach((i, t) -> {
            int x = i % over.w + ox, z = i / over.w % over.l + oz, y = i / (over.w * over.l) + dy + shift;
            if (x < 0 || z < 0 || x >= w || z >= l || y < 0 || y >= h) return;
            CompoundTag c = t.copy();
            c.putInt("x", x);
            c.putInt("y", y);
            c.putInt("z", z);
            s.blockEntities.put(s.index(x, y, z), c);
        });
        s.centrePiece = new int[]{bx0, bz0, bx1 + 1, bz1 + 1};
        return s;
    }

    /** Pas de poissons d'argent cachés dans les murs. */
    private static BlockState uninfest(BlockState st) {
        if (st.getBlock() instanceof net.minecraft.world.level.block.InfestedBlock ib) {
            return ib.getHostBlock().defaultBlockState();
        }
        return st;
    }

    @Nullable
    private static CompoundTag fixBlockEntity(CompoundTag tag, int dataVersion) {
        int now = currentVersion();
        if (dataVersion >= now) return newerSignText(tag);
        if (dataVersion <= 0) return tag;
        try {
            return (CompoundTag) DataFixers.getDataFixer().update(References.BLOCK_ENTITY, new Dynamic<>(NbtOps.INSTANCE, tag), dataVersion, now).getValue();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Panneaux d'une version plus récente : leurs lignes sont du texte simple (ou un composant NBT), alors que
     * la 1.21.1 attend du JSON. On les convertit, sinon le panneau reste vide (et le journal se remplit d'erreurs).
     */
    private static CompoundTag newerSignText(CompoundTag tag) {
        // noms (têtes décoratives…) : texte simple dans les versions récentes, JSON en 1.21.1
        if (tag.contains("components", Tag.TAG_COMPOUND)) {
            CompoundTag comps = tag.getCompound("components");
            for (String key : new String[]{"minecraft:item_name", "minecraft:custom_name"}) {
                Tag v = comps.get(key);
                if (v != null) comps.putString(key, jsonText(v));
            }
            comps.remove("minecraft:lore");
        }
        if (tag.get("CustomName") instanceof net.minecraft.nbt.StringTag || tag.get("CustomName") instanceof CompoundTag) {
            tag.putString("CustomName", jsonText(tag.get("CustomName")));
        }
        for (String side : new String[]{"front_text", "back_text"}) {
            if (!tag.contains(side, Tag.TAG_COMPOUND)) continue;
            CompoundTag t = tag.getCompound(side);
            for (String key : new String[]{"messages", "filtered_messages"}) {
                if (!t.contains(key, Tag.TAG_LIST)) continue;
                net.minecraft.nbt.ListTag in = (net.minecraft.nbt.ListTag) t.get(key);
                net.minecraft.nbt.ListTag out = new net.minecraft.nbt.ListTag();
                for (Tag line : in) out.add(net.minecraft.nbt.StringTag.valueOf(jsonText(line)));
                t.put(key, out);
            }
        }
        return tag;
    }

    /** Un texte (simple, composant NBT ou déjà JSON) en JSON pour la 1.21.1. */
    private static String jsonText(Tag v) {
        String text = "";
        if (v instanceof net.minecraft.nbt.StringTag st) {
            text = st.getAsString();
            String trimmed = text.trim();
            if (trimmed.startsWith("{") || trimmed.startsWith("[") || trimmed.startsWith("\"")) return text;
        } else if (v instanceof CompoundTag c && c.contains("text")) {
            text = c.getString("text");
        }
        return new com.google.gson.JsonPrimitive(text).toString();
    }

    // ---------------------------------------------------------------- accès

    public int index(int x, int y, int z) {
        return (y * l + z) * w + x;
    }

    public BlockState get(int x, int y, int z) {
        return palette[blocks[index(x, y, z)]];
    }

    @Nullable
    public CompoundTag blockEntity(int x, int y, int z) {
        return blockEntities.get(index(x, y, z));
    }

    /**
     * Niveau du sol de la schématique : hauteur la plus fréquente du dessus de la terre (herbe, terre, chemin)
     * dans la zone donnée. Sert à poser la construction au niveau du terrain.
     */
    public int groundLevel(int x0, int z0, int x1, int z1) {
        Map<Integer, Integer> count = new HashMap<>();
        for (int z = Math.max(0, z0); z < Math.min(l, z1); z++) {
            for (int x = Math.max(0, x0); x < Math.min(w, x1); x++) {
                for (int y = h - 1; y >= 0; y--) {
                    BlockState s = get(x, y, z);
                    if (s.isAir() || !s.getFluidState().isEmpty() || s.canBeReplaced() || s.is(net.minecraft.tags.BlockTags.LEAVES)) continue;
                    if (s.is(net.minecraft.tags.BlockTags.DIRT) || s.is(Blocks.DIRT_PATH) || s.is(Blocks.GRAVEL) || s.is(Blocks.MOSS_BLOCK)) {
                        count.merge(y, 1, Integer::sum);
                    }
                    break;
                }
            }
        }
        return count.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(0);
    }

    static int[] pos(CompoundTag t) {
        Tag p = t.get("Pos");
        return p instanceof IntArrayTag a ? a.getAsIntArray() : new int[0];
    }
}
