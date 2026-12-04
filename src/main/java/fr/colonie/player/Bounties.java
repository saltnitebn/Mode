package fr.colonie.player;

import fr.colonie.ColonieMod;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Ranks;
import fr.colonie.core.network.QuestOffer;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import fr.colonie.skills.Skill;
import fr.colonie.world.Wanderers;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Primes sur les hors-la-loi. La guilde des aventuriers affiche « Recherché : X » avec sa prime. Un autre joueur
 * qui abat le hors-la-loi touche la prime à la guilde. Et si la tête vaut assez cher, un habitant habile au combat,
 * sans travail, quitte sa ville pour la toucher : un chasseur de primes. Il traque le hors-la-loi hors des villes,
 * et le ramène, vaincu, au cachot de sa ville ({@link Justice#capture}).
 */
public final class Bounties {
    private Bounties() {}

    /** Prime minimale pour qu'un chasseur se mette en route. */
    public static final int HUNT_MIN = 10;
    /** Le chasseur met un peu de temps à arriver (il vient à pied de sa ville). */
    private static final long TRAVEL_TICKS = 1200;
    private static final Map<UUID, Long> READY_AT = new HashMap<>();

    /** La prime sur la tête de ce joueur, en émeraudes (0 : il n'est pas recherché). */
    public static int prime(PlayerProfile p) {
        return p.blood() > 0 ? 5 + p.blood() / 4 : 0;
    }

    private static QuestOffer action(String id, Component title, Component tip) {
        return new QuestOffer(fr.colonie.social.NpcActions.PREFIX + id, title, tip, QuestOffer.ACTION);
    }

    /** L'affiche de la guilde des aventuriers : les hors-la-loi recherchés, et la prime à toucher. */
    public static List<QuestOffer> actions(ServerPlayer p, ColonistEntity npc) {
        List<QuestOffer> out = new ArrayList<>();
        if (npc.record().role() != NpcRole.ADVENTURER_MASTER) return out;
        PlayerProfile mine = PlayerData.get(p);
        if (mine.bountyClaim() > 0) {
            out.add(action("bounty_claim", Component.translatable("action.colonie.bounty_claim", mine.bountyClaim()),
                    Component.translatable("action.colonie.bounty_claim.tip")));
        }
        for (ServerPlayer o : p.server.getPlayerList().getPlayers()) {
            int prime = prime(PlayerData.get(o));
            if (prime <= 0) continue;
            out.add(action("wanted:" + o.getUUID(), Component.translatable("action.colonie.wanted", o.getDisplayName(), prime),
                    Component.translatable("action.colonie.wanted.tip")));
        }
        return out;
    }

    public static boolean handle(ServerPlayer p, ColonistEntity npc, String a) {
        if (npc.record().role() != NpcRole.ADVENTURER_MASTER) return false;
        if (a.equals("bounty_claim")) {
            PlayerProfile prof = PlayerData.get(p);
            int claim = prof.bountyClaim();
            if (claim <= 0) return true;
            // la guilde paie de sa caisse (le trésor de sa ville, puis la bourse du maître) ; le reste attend
            long paid = fr.colonie.colony.Funds.withdraw(p.serverLevel(), npc.colony(), npc.record(), claim * 10L);
            if (paid <= 0) {
                p.sendSystemMessage(Component.translatable("msg.colonie.bounty_unpaid", npc.record().firstName()).withStyle(ChatFormatting.GRAY));
                return true;
            }
            int em = (int) (paid / 10);
            prof.setBountyClaim(Math.max(0, claim - em));
            fr.colonie.colony.Funds.giveCoins(p, paid);
            p.sendSystemMessage(Component.translatable("msg.colonie.bounty_paid", em, npc.record().firstName()).withStyle(ChatFormatting.GOLD));
            fr.colonie.social.Guilds.addPoints(p, fr.colonie.social.Guilds.ADVENTURER, 3);
            p.serverLevel().playSound(null, npc.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 1f, 1f);
            return true;
        }
        if (a.startsWith("wanted:")) {
            ServerPlayer o = p.server.getPlayerList().getPlayer(UUID.fromString(a.substring("wanted:".length())));
            if (o == null) return true;
            ServerLevel level = p.serverLevel();
            fr.colonie.world.Site near = fr.colonie.world.WorldPlan.get(level).at(o.blockPosition(), 400);
            p.sendSystemMessage(near == null
                    ? Component.translatable("msg.colonie.wanted_wild", o.getDisplayName()).withStyle(ChatFormatting.GRAY)
                    : Component.translatable("msg.colonie.wanted_seen", o.getDisplayName(), near.name).withStyle(ChatFormatting.GRAY));
            return true;
        }
        return false;
    }

    /** Un joueur est mort : si c'était un hors-la-loi abattu par un autre joueur, celui-ci a gagné la prime. */
    public static void onDeath(ServerPlayer victim, @Nullable Entity killer) {
        PlayerProfile v = PlayerData.get(victim);
        int prime = prime(v);
        if (prime <= 0 || !(killer instanceof ServerPlayer hunter) || hunter == victim) return;
        PlayerProfile h = PlayerData.get(hunter);
        if (Outlaw.status(h) == Outlaw.BRIGAND) return; // entre loups, pas de prime
        h.setBountyClaim(h.bountyClaim() + prime);
        hunter.sendSystemMessage(Component.translatable("msg.colonie.bounty_won", victim.getDisplayName(), prime).withStyle(ChatFormatting.GOLD));
        // le sang est payé ; reste la méfiance
        v.setBlood(0);
        v.setLarceny(Math.max(v.larceny(), Outlaw.THEFT));
        Wanderers.news(victim.serverLevel(), victim.blockPosition(), Component.translatable("msg.colonie.bounty_news", victim.getDisplayName(), hunter.getDisplayName())
                .withStyle(ChatFormatting.GRAY));
    }

    // ================================================================ les chasseurs de primes

    /** Une fois par seconde. */
    public static void tick(ServerLevel level) {
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        Map<UUID, NpcRecord> hunters = new HashMap<>();
        for (NpcRecord r : reg.all()) if (r.hunting() != null && r.status() == NpcRecord.Status.VIVANT) hunters.put(r.hunting(), r);
        // ceux qui n'ont plus de gibier rentrent chez eux
        for (Map.Entry<UUID, NpcRecord> e : new ArrayList<>(hunters.entrySet())) {
            ServerPlayer target = level.getServer().getPlayerList().getPlayer(e.getKey());
            PlayerProfile tp = target == null ? null : PlayerData.get(target);
            if (target == null) continue; // il attend que sa proie reparaisse
            if (prime(tp) <= 0 || tp.jailed() || tp.pilgrim()) {
                giveUp(level, e.getValue(), target, tp);
                hunters.remove(e.getKey());
            }
        }
        if (level.getGameTime() % 60 != 0) {
            for (Map.Entry<UUID, NpcRecord> e : hunters.entrySet()) follow(level, e.getValue(), level.getServer().getPlayerList().getPlayer(e.getKey()));
            return;
        }
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || p.isCreative()) continue;
            PlayerProfile prof = PlayerData.get(p);
            if (prime(prof) < HUNT_MIN || prof.jailed() || prof.pilgrim() || hunters.containsKey(p.getUUID())) continue;
            if (level.random.nextInt(3) != 0) continue; // la nouvelle met un peu de temps à courir
            hire(level, p, prof);
        }
        for (Map.Entry<UUID, NpcRecord> e : hunters.entrySet()) follow(level, e.getValue(), level.getServer().getPlayerList().getPlayer(e.getKey()));
    }

    /** Un habitant habile au combat, d'une ville voisine, se met en chasse. */
    @Nullable
    public static NpcRecord hire(ServerLevel level, ServerPlayer p, PlayerProfile prof) {
        NpcRecord r = Wanderers.takeFromTown(level, null, p.blockPosition(), 1500,
                Comparator.comparingInt((NpcRecord x) -> -x.skills().level(Skill.COMBAT)));
        if (r == null) return null;
        r.setHunting(p.getUUID());
        NpcRegistry.get(level.getServer()).setDirty();
        READY_AT.put(r.id(), level.getGameTime() + TRAVEL_TICKS);
        ColonyData.Colony c = ColonyData.get(level).colony(r.hall());
        p.sendSystemMessage(Component.translatable("msg.colonie.hunter_hired", r.fullName(), c == null ? "?" : ColonyData.displayName(c), prime(prof))
                .withStyle(ChatFormatting.DARK_RED));
        ColonieMod.LOGGER.info("Chasseur de primes {} lancé sur {}", r.fullName(), p.getName().getString());
        return r;
    }

    /** Le chasseur suit sa proie : il arrive hors de vue, puis l'attaque. Jamais dans une ville. */
    private static void follow(ServerLevel level, NpcRecord r, @Nullable ServerPlayer target) {
        if (target == null || target.level() != level) return;
        ColonistEntity body = Wanderers.body(level, r.id());
        if (body != null && body.isDowned()) return;
        if (body == null) {
            if (level.getGameTime() < READY_AT.getOrDefault(r.id(), 0L)) return;
            if (inTown(level, target.blockPosition())) return; // il attend qu'elle sorte
            BlockPos spot = spotNear(level, target.blockPosition());
            if (spot == null) spot = behind(level, target);
            if (spot == null) return;
            body = Wanderers.spawn(level, r, spot);
            if (body == null) return;
            arm(body, r);
        } else if (body.distanceToSqr(target) > 96 * 96 && Wanderers.unseen(level, body)) {
            // il a pris un raccourci : il reparaît plus près, hors de vue
            BlockPos spot = spotNear(level, target.blockPosition());
            if (spot != null) body.teleportTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5);
        }
        if (body.distanceToSqr(target) < 48 * 48 && body.getTarget() != target && !target.isDeadOrDying()) {
            if (body.getTarget() == null) {
                target.sendSystemMessage(Component.translatable("msg.colonie.hunter_here", r.fullName()).withStyle(ChatFormatting.DARK_RED));
            }
            body.setTarget(target);
        }
    }

    private static boolean inTown(ServerLevel level, BlockPos pos) {
        ColonyData data = ColonyData.get(level);
        BlockPos hall = data.nearestTownHall(pos, ColonyData.maxRadius());
        return hall != null && ColonyData.inColony(hall, pos);
    }

    @Nullable
    private static BlockPos spotNear(ServerLevel level, BlockPos at) {
        for (int i = 0; i < 16; i++) {
            double a = level.random.nextDouble() * Math.PI * 2, d = 28 + level.random.nextDouble() * 20;
            int x = at.getX() + (int) (Math.cos(a) * d), z = at.getZ() + (int) (Math.sin(a) * d);
            if (!level.isLoaded(new BlockPos(x, at.getY(), z))) continue;
            BlockPos s = Wanderers.surface(level, x, z);
            if (Math.abs(s.getY() - at.getY()) > 16 || !Wanderers.dry(level, s) || !level.getBlockState(s).isAir()) continue;
            if (inTown(level, s)) continue;
            if (Wanderers.unseen(level, s)) return s;
        }
        return null;
    }

    /** En rase campagne, sans rien pour cacher : dans le dos du joueur, assez loin (et dans le dos des autres). */
    @Nullable
    private static BlockPos behind(ServerLevel level, ServerPlayer target) {
        net.minecraft.world.phys.Vec3 look = net.minecraft.world.phys.Vec3.directionFromRotation(0, target.getYRot());
        for (int i = 0; i < 12; i++) {
            double a = Math.atan2(-look.z, -look.x) + (level.random.nextDouble() - 0.5) * 1.2, d = 40 + level.random.nextDouble() * 12;
            int x = (int) (target.getX() + Math.cos(a) * d), z = (int) (target.getZ() + Math.sin(a) * d);
            if (!level.isLoaded(new BlockPos(x, target.getBlockY(), z))) continue;
            BlockPos s = Wanderers.surface(level, x, z);
            if (Math.abs(s.getY() - target.getBlockY()) > 16 || !Wanderers.dry(level, s) || !level.getBlockState(s).isAir() || inTown(level, s)) continue;
            boolean seen = false;
            for (ServerPlayer o : level.players()) {
                net.minecraft.world.phys.Vec3 to = new net.minecraft.world.phys.Vec3(x + 0.5 - o.getX(), 0, z + 0.5 - o.getZ());
                net.minecraft.world.phys.Vec3 l = net.minecraft.world.phys.Vec3.directionFromRotation(0, o.getYRot());
                double len = to.length();
                if (len < 36 || (len < 128 && (to.x * l.x + to.z * l.z) / len > -0.3)) seen = true;
            }
            if (!seen) return s;
        }
        return null;
    }

    private static void arm(ColonistEntity b, NpcRecord r) {
        b.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        b.setDropChance(EquipmentSlot.MAINHAND, 0.1f);
        b.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.CHAINMAIL_CHESTPLATE));
        b.setDropChance(EquipmentSlot.CHEST, 0.05f);
        b.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
        b.setDropChance(EquipmentSlot.HEAD, 0.05f);
        Ranks.applyStats(b, Math.max(10, Ranks.level(r)));
        b.setHealth(b.getMaxHealth());
        b.refreshName();
    }

    /** Plus de gibier (capturé, pardonné, parti) : le chasseur rentre chez lui, payé s'il a ramené sa proie. */
    private static void giveUp(ServerLevel level, NpcRecord r, @Nullable ServerPlayer target, @Nullable PlayerProfile tp) {
        ColonistEntity body = Wanderers.body(level, r.id());
        if (body != null && body.isDowned()) return; // à terre : il s'en remettra, ou pas
        boolean caught = tp != null && tp.jailed();
        if (caught) {
            // payé par sa ville (ou rien si le trésor est vide)
            ColonyData.Colony town = r.hall() == null ? null : ColonyData.get(level).colony(r.hall());
            r.addCoins(fr.colonie.colony.Funds.withdraw(level, town, null, 10L * Math.max(HUNT_MIN, 5)));
        }
        r.setHunting(null);
        READY_AT.remove(r.id());
        NpcRegistry.get(level.getServer()).setDirty();
        if (body != null) body.setTarget(null);
        fr.colonie.world.Caravans.walkHome(level, r, body != null ? body.blockPosition() : target != null ? target.blockPosition() : null);
    }
}
