package io.github.rs0325.ashenfrontier.core.rescue;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;

import java.util.Set;

public final class RescueCommands {
    private RescueCommands() {}

    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("rescue")
                .executes(context -> rescue(context.getSource())));
    }

    private static int rescue(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        DimensionTransition original = player.findRespawnPositionAndUseSpawnBlock(
                true, DimensionTransition.DO_NOTHING);
        PlayerRespawnPositionEvent respawnEvent = new PlayerRespawnPositionEvent(player, original, false);
        NeoForge.EVENT_BUS.post(respawnEvent);
        DimensionTransition transition = respawnEvent.getDimensionTransition();
        Vec3 pos = transition.pos();
        player.stopRiding();
        player.teleportTo(transition.newLevel(), pos.x, pos.y, pos.z, Set.of(),
                transition.yRot(), transition.xRot());
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0;
        source.sendSuccess(() -> Component.translatable("command.ashen_frontier.rescue.success"), false);
        return 1;
    }
}
