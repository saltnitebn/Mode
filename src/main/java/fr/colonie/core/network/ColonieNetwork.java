package fr.colonie.core.network;

import fr.colonie.client.ClientHooks;
import fr.colonie.colony.ColonyCommands;
import fr.colonie.player.PlayerClass;
import fr.colonie.player.ProfileService;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Déclaration des messages réseau du mod. Les corps de lambda « client » ne s'exécutent que sur le client. */
public final class ColonieNetwork {
    private ColonieNetwork() {}

    public static final String VERSION = "3";

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(VERSION);

        // serveur → client
        registrar.playToClient(NpcInfoPayload.TYPE, NpcInfoPayload.STREAM_CODEC,
                (payload, ctx) -> ClientHooks.openNpcInfo(payload));
        registrar.playToClient(ProfileSyncPayload.TYPE, ProfileSyncPayload.STREAM_CODEC,
                (payload, ctx) -> ClientHooks.syncProfile(payload.tag()));
        registrar.playToClient(OpenClassChoicePayload.TYPE, OpenClassChoicePayload.STREAM_CODEC,
                (payload, ctx) -> ClientHooks.openClassChoice());

        // client → serveur
        registrar.playToServer(ChooseClassPayload.TYPE, ChooseClassPayload.STREAM_CODEC, (payload, ctx) -> {
            PlayerClass c = PlayerClass.byId(payload.classId());
            if (c != null && ctx.player() instanceof ServerPlayer sp) ProfileService.chooseClass(sp, c, false);
        });
        registrar.playToServer(CastAbilityPayload.TYPE, CastAbilityPayload.STREAM_CODEC, (payload, ctx) -> {
            if (ctx.player() instanceof ServerPlayer sp) ProfileService.cast(sp, payload.slot());
        });
        registrar.playToServer(AssignJobPayload.TYPE, AssignJobPayload.STREAM_CODEC, (payload, ctx) -> {
            if (ctx.player() instanceof ServerPlayer sp) ColonyCommands.assignFromScreen(sp, payload.entityId(), payload.jobId());
        });
        registrar.playToServer(SpendTalentPayload.TYPE, SpendTalentPayload.STREAM_CODEC, (payload, ctx) -> {
            if (ctx.player() instanceof ServerPlayer sp) ProfileService.spendTalent(sp, payload.branch());
        });
    }
}
