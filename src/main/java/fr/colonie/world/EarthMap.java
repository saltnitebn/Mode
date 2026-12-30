package fr.colonie.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.colonie.ColonieMod;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * La carte du monde réduite : côtes et frontières ({@code terre/monde.png}, fabriqué par tools/terre.py), projection
 * et pays ({@code terre/pays.json}). L'Europe et le Japon y sont agrandis, sinon une ville couvrirait un pays.
 * Lue une fois dans le mod ; ne change jamais pendant une partie.
 */
public final class EarthMap {
    /** Une ville ou un village du pays, à un endroit de la vraie carte. */
    public record Spot(String name, double lon, double lat, @Nullable String piece) {}

    /** Un pays : climat, relief, et ce qu'on y bâtit. {@code land} : les pays reliés par la terre ferme. */
    public record Country(String id, String name, String land, List<String> biomes, @Nullable String mountain, @Nullable String coast,
                          double relief, @Nullable Spot start, Spot capital, @Nullable String capitalPiece, boolean king, boolean clergy,
                          Map<SiteKind, List<Spot>> places,
                          String[] men, String[] women, String[] families) {}

    private record Bump(double x, double z, double radius, double erosion) {}

    private static final int CELL = 16;
    private static EarthMap instance;

    private final int x0, z0, w, h;
    /** Distance à la côte (racine signée) par case, et pays de la case (indice, ou -1). */
    private final float[] coast;
    private final byte[] owner;
    private final double[][] px, pz;
    final List<Country> countries = new ArrayList<>();
    final int centerX, centerZ, size;
    private final List<Bump> bumps = new ArrayList<>();
    /** Côtes poussées vers le large (« elargir » dans pays.json) : une grande ville ne tient pas sur la botte de l'Italie. */
    private final List<Bump> wider = new ArrayList<>();
    private final SimplexNoise jag = new SimplexNoise(RandomSource.create(1789));

    public static synchronized EarthMap get() {
        if (instance == null) instance = new EarthMap();
        return instance;
    }

    static InputStream open(String file) {
        InputStream in = EarthMap.class.getResourceAsStream("/data/" + ColonieMod.MODID + "/terre/" + file);
        if (in == null) throw new IllegalStateException("fichier absent du mod : terre/" + file);
        return in;
    }

    static JsonObject json(String file) {
        try (InputStreamReader r = new InputStreamReader(open(file), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(r).getAsJsonObject();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private EarthMap() {
        JsonObject root = json("pays.json");
        px = table(root.getAsJsonObject("projection").getAsJsonArray("x"));
        pz = table(root.getAsJsonObject("projection").getAsJsonArray("z"));
        JsonArray c = root.getAsJsonArray("centre");
        centerX = c.get(0).getAsInt();
        centerZ = c.get(1).getAsInt();
        size = root.get("taille").getAsInt();
        Map<Integer, Integer> byIso = new HashMap<>();
        for (JsonElement e : root.getAsJsonArray("pays")) {
            JsonObject o = e.getAsJsonObject();
            for (JsonElement iso : o.getAsJsonArray("iso")) byIso.put(iso.getAsInt(), countries.size());
            Country k = country(o);
            countries.add(k);
            // une plaine autour de la capitale et du bourg : on n'y bâtit pas à flanc de montagne
            bumps.add(new Bump(x(k.capital.lon), z(k.capital.lat), 380, 0.36));
            JsonObject cap = o.getAsJsonObject("capitale");
            if (cap.has("elargir")) wider.add(new Bump(x(k.capital.lon), z(k.capital.lat), 420, cap.get("elargir").getAsDouble()));
            if (k.start != null) bumps.add(new Bump(x(k.start.lon), z(k.start.lat), 300, 0.36));
        }
        for (JsonElement e : root.getAsJsonArray("montagnes")) {
            JsonArray m = e.getAsJsonArray();
            bumps.add(0, new Bump(x(m.get(0).getAsDouble()), z(m.get(1).getAsDouble()), m.get(2).getAsDouble(), m.get(3).getAsDouble()));
        }
        BufferedImage im;
        try (InputStream in = open("monde.png")) {
            im = ImageIO.read(in);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        w = im.getWidth();
        h = im.getHeight();
        x0 = (int) px[0][1];
        z0 = (int) pz[0][1];
        coast = new float[w * h];
        owner = new byte[w * h];
        int[] row = new int[w];
        for (int j = 0; j < h; j++) {
            im.getRGB(0, j, w, 1, row, 0, w);
            for (int i = 0; i < w; i++) {
                coast[j * w + i] = ((row[i] >> 16 & 255) - 128) / 4f;
                owner[j * w + i] = byIso.getOrDefault(row[i] & 0xFFFF, -1).byteValue();
            }
        }
    }

    private static Country country(JsonObject o) {
        JsonObject cap = o.getAsJsonObject("capitale"), vil = o.getAsJsonObject("villages");
        String id = o.get("id").getAsString();
        Map<SiteKind, List<Spot>> places = new LinkedHashMap<>();
        if (o.has("abbayes")) places.put(SiteKind.ABBAYE, spots(o.getAsJsonArray("abbayes"), null));
        places.put(SiteKind.VILLAGE, spots(vil.getAsJsonArray("lieux"), vil.has("style") ? "village_" + id + "_" : null));
        for (var e : o.getAsJsonObject("autres").entrySet()) places.put(SiteKind.valueOf(e.getKey()), spots(e.getValue().getAsJsonArray(), null));
        JsonObject names = o.has("noms") ? o.getAsJsonObject("noms") : null;
        return new Country(id, o.get("nom").getAsString(), o.get("terre").getAsString(), strings(o.get("biomes")), text(o, "montagne"), text(o, "cote"),
                o.get("relief").getAsDouble(), o.has("bourg") ? spot(o.getAsJsonObject("bourg")) : null, spot(cap),
                cap.has("piece") ? cap.get("piece").getAsString() : "capitale_" + id, cap.has("roi"), cap.has("culte"),
                places, names(names, "hommes"), names(names, "femmes"), names(names, "familles"));
    }

    private static String[] names(@Nullable JsonObject o, String key) {
        return o == null ? new String[0] : strings(o.get(key)).toArray(String[]::new);
    }

    private static Spot spot(JsonObject o) {
        return new Spot(o.has("nom") ? o.get("nom").getAsString() : "", o.get("lon").getAsDouble(), o.get("lat").getAsDouble(), text(o, "piece"));
    }

    /** {@code model} : début du nom des modèles bâtis avec l'outil (un par lieu), ou null. */
    private static List<Spot> spots(JsonArray a, @Nullable String model) {
        List<Spot> out = new ArrayList<>();
        for (JsonElement e : a) {
            Spot s = spot(e.getAsJsonObject());
            out.add(model == null ? s : new Spot(s.name, s.lon, s.lat, model + (out.size() + 1)));
        }
        return out;
    }

    @Nullable
    private static String text(JsonObject o, String key) {
        return o.has(key) ? o.get(key).getAsString() : null;
    }

    private static List<String> strings(JsonElement a) {
        List<String> out = new ArrayList<>();
        for (JsonElement e : a.getAsJsonArray()) out.add(e.getAsString());
        return out;
    }

    private static double[][] table(JsonArray a) {
        double[][] t = new double[a.size()][];
        for (int i = 0; i < t.length; i++) t[i] = new double[]{a.get(i).getAsJsonArray().get(0).getAsDouble(), a.get(i).getAsJsonArray().get(1).getAsDouble()};
        return t;
    }

    /** Interpolation dans une table triée, de la colonne {@code from} vers l'autre. */
    private static double read(double[][] t, int from, double v) {
        int to = 1 - from;
        boolean up = t[1][from] > t[0][from];
        for (int i = 1; i < t.length; i++) {
            if (i == t.length - 1 || (up ? v <= t[i][from] : v >= t[i][from])) {
                double k = Mth.clamp((v - t[i - 1][from]) / (t[i][from] - t[i - 1][from]), 0, 1);
                return Mth.lerp(k, t[i - 1][to], t[i][to]);
            }
        }
        return t[0][to];
    }

    int x(double lon) {
        return (int) read(px, 0, lon);
    }

    int z(double lat) {
        return (int) read(pz, 0, lat);
    }

    double latitude(double z) {
        return read(pz, 1, z);
    }

    /** Distance à la côte en blocs : positive sur la terre, négative en mer. */
    double shore(double x, double z) {
        // des côtes découpées : la vraie carte est trop lisse à cette échelle
        double wx = x + 13 * jag.getValue(x / 95, z / 95) + 5 * jag.getValue(x / 31 + 50, z / 31);
        double wz = z + 13 * jag.getValue(x / 95 + 300, z / 95) + 5 * jag.getValue(x / 31, z / 31 + 90);
        double u = Mth.clamp((wx - x0) / CELL - 0.5, 0, w - 1.001), v = Mth.clamp((wz - z0) / CELL - 0.5, 0, h - 1.001);
        int i = (int) u, j = (int) v;
        double a = Mth.lerp2(u - i, v - j, coast[j * w + i], coast[j * w + i + 1], coast[(j + 1) * w + i], coast[(j + 1) * w + i + 1]);
        // hors de la carte : l'océan
        double out = Math.max(Math.max(x0 - x, x - x0 - w * CELL), Math.max(z0 - z, z - z0 - h * CELL));
        if (out > 0) return -Math.max(300, out);
        double d = a * Math.abs(a);
        for (Bump b : wider) d += b.erosion * Mth.smoothstep(Math.max(0, 1 - Math.hypot(x - b.x, z - b.z) / b.radius));
        return d;
    }

    /** Le pays le plus proche de ce point, s'il est de ceux qu'on a bâtis. */
    @Nullable
    Country at(double x, double z) {
        int i = Mth.floor((x - x0) / CELL), j = Mth.floor((z - z0) / CELL);
        if (i < 0 || j < 0 || i >= w || j >= h) return null;
        int c = owner[j * w + i];
        return c < 0 ? null : countries.get(c);
    }

    public static List<Country> countries() {
        return get().countries;
    }

    @Nullable
    public static Country byId(@Nullable String id) {
        if (id == null) return null;
        for (Country c : get().countries) if (c.id.equals(id)) return c;
        return null;
    }

    // ---------------------------------------------------------------- ce que lit le générateur de terrain

    private static final double[][] CONTINENTS = {{-900, -0.85}, {-300, -0.5}, {-70, -0.32}, {-18, -0.215}, {0, -0.175}, {45, -0.105}, {260, 0.04}, {900, 0.35}};
    private static final double[][] TEMPERATURE = {{0, 0.7}, {20, 0.75}, {30, 0.6}, {40, 0.2}, {50, 0}, {58, -0.3}, {66, -0.5}, {75, -0.9}, {90, -1}};
    private static final double[][] HUMIDITY = {{0, 0.5}, {12, 0.1}, {18, -0.5}, {30, -0.5}, {38, 0}, {50, 0.1}, {90, 0}};

    double continents(double x, double z) {
        double shore = shore(x, z), c = read(CONTINENTS, 0, shore);
        if (shore < 20) return c;
        // près d'une capitale, la terre est ferme jusqu'à la côte (Rome et Bergen tiennent sur une bande étroite)
        double k = Math.min(1, (shore - 20) / 25);
        for (Bump b : bumps) {
            double d = Math.hypot(x - b.x, z - b.z) / b.radius;
            if (b.erosion > 0 && d < 1) c = Math.max(c, Mth.lerp(k * Mth.smoothstep(Math.min(1, 3 * (1 - d))), c, 0.08));
        }
        return c;
    }

    /** Plus c'est grand, plus c'est plat. */
    double erosion(double x, double z) {
        Country c = at(x, z);
        double e = c == null ? 0.15 : c.relief;
        for (Bump b : bumps) {
            double d = Math.hypot(x - b.x, z - b.z) / b.radius;
            if (d < 1) e = Mth.lerp(Mth.smoothstep(Math.min(1, 2 * (1 - d))), e, b.erosion);
        }
        return e;
    }

    double temperature(double z) {
        return read(TEMPERATURE, 0, Math.abs(latitude(z)));
    }

    double humidity(double z) {
        return read(HUMIDITY, 0, Math.abs(latitude(z)));
    }
}
