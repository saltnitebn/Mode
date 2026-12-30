package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import fr.colonie.client.ClientHooks;
import fr.colonie.colony.ColonyCommands;
import fr.colonie.player.PlayerClass;
import fr.colonie.player.ProfileService;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.Channel;
import net.minecraftforge.network.ChannelBuilder;
import net.minecraftforge.network.PacketDistributor;

/**
 * Messages réseau du mod (canal Forge à messages typés). Les corps de lambda « client » ne s'exécutent
 * que sur le client.
 */
public final class ColonieNetwork {
    private ColonieNetwork() {}

    public static final int VERSION = 11;

    /** {@link QuestActionPayload#entityId()} spécial : abandonner la quête depuis le journal. */
    public static final int ABANDON = -1;

    private static Channel<CustomPacketPayload> channel;

    /** Les codecs qui n'utilisent pas les registres conviennent aussi au tampon de jeu. */
    private static <T> StreamCodec<RegistryFriendlyByteBuf, T> play(StreamCodec<? super RegistryFriendlyByteBuf, T> codec) {
        return codec.cast();
    }

    public static void register() {
        channel = ChannelBuilder.named(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "main"))
                .networkProtocolVersion(VERSION)
                .payloadChannel()
                .play()
                .clientbound()
                .addMain(NpcInfoPayload.TYPE, NpcInfoPayload.STREAM_CODEC, (payload, ctx) -> ClientHooks.openNpcInfo(payload))
                .addMain(ProfileSyncPayload.TYPE, play(ProfileSyncPayload.STREAM_CODEC), (payload, ctx) -> ClientHooks.syncProfile(payload.tag()))
                .addMain(OpenClassChoicePayload.TYPE, play(OpenClassChoicePayload.STREAM_CODEC), (payload, ctx) -> ClientHooks.openClassChoice())
                .addMain(BuildOrdersPayload.TYPE, BuildOrdersPayload.STREAM_CODEC, (payload, ctx) -> ClientHooks.openBuildOrders(payload))
                .addMain(JournalPayload.TYPE, JournalPayload.STREAM_CODEC, (payload, ctx) -> ClientHooks.openJournal(payload))
                .addMain(OpenScreenPayload.TYPE, play(OpenScreenPayload.STREAM_CODEC), (payload, ctx) -> ClientHooks.openScreen(payload.screen()))
                .addMain(SystemNoticePayload.TYPE, SystemNoticePayload.STREAM_CODEC, (payload, ctx) -> ClientHooks.notice(payload.text(), payload.big()))
                .addMain(GuildScreenPayload.TYPE, play(GuildScreenPayload.STREAM_CODEC), (payload, ctx) -> ClientHooks.openGuild(payload.tag()))
                .addMain(GuildHologramPayload.TYPE, play(GuildHologramPayload.STREAM_CODEC), (payload, ctx) -> ClientHooks.hologram(payload.tag()))
                .addMain(HallScreenPayload.TYPE, HallScreenPayload.STREAM_CODEC, (payload, ctx) -> ClientHooks.openHall(payload))
                .addMain(TradeScreenPayload.TYPE, TradeScreenPayload.STREAM_CODEC, (payload, ctx) -> ClientHooks.openTrade(payload))
                .serverbound()
                .addMain(ChooseClassPayload.TYPE, play(ChooseClassPayload.STREAM_CODEC), (payload, ctx) -> {
                    PlayerClass c = PlayerClass.byId(payload.classId());
                    ServerPlayer sp = ctx.getSender();
                    if (c != null && sp != null) ProfileService.chooseClass(sp, c, false);
                })
                .addMain(CastAbilityPayload.TYPE, play(CastAbilityPayload.STREAM_CODEC), (payload, ctx) -> {
                    ServerPlayer sp = ctx.getSender();
                    if (sp != null) ProfileService.cast(sp, payload.slot());
                })
                .addMain(AssignJobPayload.TYPE, play(AssignJobPayload.STREAM_CODEC), (payload, ctx) -> {
                    ServerPlayer sp = ctx.getSender();
                    if (sp != null) ColonyCommands.assignFromScreen(sp, payload.entityId(), payload.jobId());
                })
                .addMain(BuildOrderEditPayload.TYPE, play(BuildOrderEditPayload.STREAM_CODEC), (payload, ctx) -> {
                    ServerPlayer sp = ctx.getSender();
                    if (sp != null) fr.colonie.construction.OrdersUi.edit(sp, payload);
                })
                .addMain(GuildActionPayload.TYPE, play(GuildActionPayload.STREAM_CODEC), (payload, ctx) -> {
                    ServerPlayer sp = ctx.getSender();
                    if (sp != null) fr.colonie.construction.SiteScrollItem.handle(sp, payload.tag());
                })
                .addMain(HallActionPayload.TYPE, play(HallActionPayload.STREAM_CODEC), (payload, ctx) -> {
                    ServerPlayer sp = ctx.getSender();
                    if (sp != null) fr.colonie.colony.HallMenu.handle(sp, payload);
                })
                .addMain(TradeActionPayload.TYPE, play(TradeActionPayload.STREAM_CODEC), (payload, ctx) -> {
                    ServerPlayer sp = ctx.getSender();
                    if (sp != null) fr.colonie.social.TradeMenu.handle(sp, payload);
                })
                .addMain(RequestJournalPayload.TYPE, play(RequestJournalPayload.STREAM_CODEC), (payload, ctx) -> {
                    ServerPlayer sp = ctx.getSender();
                    if (sp == null) return;
                    fr.colonie.player.Tutorial.journalOpened(sp);
                    toPlayer(sp, fr.colonie.quest.QuestService.journalPayload(sp));
                })
                .addMain(QuestActionPayload.TYPE, play(QuestActionPayload.STREAM_CODEC), (payload, ctx) -> {
                    ServerPlayer sp = ctx.getSender();
                    if (sp == null) return;
                    if (payload.entityId() == ABANDON) {
                        // depuis le journal : abandonner une quête, puis renvoyer le journal à jour
                        ResourceLocation qid = ResourceLocation.tryParse(payload.questId());
                        if (qid != null && fr.colonie.quest.QuestService.abandon(sp, qid)) {
                            fr.colonie.quest.QuestDef def = fr.colonie.quest.QuestLoader.get(qid);
                            sp.sendSystemMessage(net.minecraft.network.chat.Component.translatable("msg.colonie.quest_abandoned",
                                    def == null ? qid.toString() : def.title()));
                        }
                        toPlayer(sp, fr.colonie.quest.QuestService.journalPayload(sp));
                        return;
                    }
                    if (!(sp.serverLevel().getEntity(payload.entityId()) instanceof fr.colonie.npc.ColonistEntity npc)
                            || npc.distanceTo(sp) > fr.colonie.colony.block.GuildDecorBlock.talkRange(npc)) {
                        sp.displayClientMessage(net.minecraft.network.chat.Component.translatable("msg.colonie.npc_too_far"), true);
                        return;
                    }
                    if (payload.questId().startsWith(fr.colonie.social.NpcActions.PREFIX)) {
                        fr.colonie.social.NpcActions.handle(sp, npc, payload.questId());
                        return;
                    }
                    ResourceLocation id = ResourceLocation.tryParse(payload.questId());
                    if (id == null) return;
                    if (payload.turnIn()) fr.colonie.quest.QuestService.turnIn(sp, npc, id);
                    else fr.colonie.quest.QuestService.accept(sp, npc, id);
                })
                .addMain(PlayerChoicePayload.TYPE, play(PlayerChoicePayload.STREAM_CODEC), (payload, ctx) -> {
                    ServerPlayer sp = ctx.getSender();
                    if (sp != null) fr.colonie.player.Status.choice(sp, payload.kind(), payload.value());
                })
                .addMain(SpendTalentPayload.TYPE, play(SpendTalentPayload.STREAM_CODEC), (payload, ctx) -> {
                    ServerPlayer sp = ctx.getSender();
                    if (sp != null) ProfileService.spendTalent(sp, payload.branch());
                })
                .build();
    }

    public static void toPlayer(ServerPlayer player, CustomPacketPayload payload) {
        channel.send(payload, PacketDistributor.PLAYER.with(player));
    }

    public static void toServer(CustomPacketPayload payload) {
        channel.send(payload, PacketDistributor.SERVER.noArg());
    }
}
