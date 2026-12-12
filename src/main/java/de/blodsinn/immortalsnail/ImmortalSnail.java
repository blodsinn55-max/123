package de.blodsinn.immortalsnail;

import com.mojang.brigadier.Command;
import de.blodsinn.immortalsnail.mixin.SnailSurfaceAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.passive.ArmadilloEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.Direction;

import static net.minecraft.server.command.CommandManager.literal;

public class ImmortalSnail implements ModInitializer {
    public static final String MOD_ID = "immortal_snail";
    public static final String SNAIL_TAG = "immortal_snail";

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
            dispatcher.register(literal("immortalsnail")
                .then(literal("summon").executes(context -> {
                    ServerPlayerEntity player = context.getSource().getPlayerOrThrow();
                    ServerWorld world = context.getSource().getWorld();
                    ArmadilloEntity snail = EntityType.ARMADILLO.create(world);
                    if (snail == null) {
                        context.getSource().sendError(Text.literal("The Immortal Snail could not be created."));
                        return 0;
                    }
                    snail.setBaby(true);
                    var followRange = snail.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_FOLLOW_RANGE);
                    if (followRange != null) followRange.setBaseValue(128.0);
                    snail.setInvulnerable(true);
                    snail.addCommandTag(SNAIL_TAG);
                    ((SnailSurfaceAccess) snail).immortalSnail$setSurfaceDirectionId(Direction.DOWN.getId());
                    snail.refreshPositionAndAngles(player.getX() + 1.0, player.getY(), player.getZ(), player.getYaw(), 0.0F);
                    if (!world.spawnEntity(snail)) {
                        context.getSource().sendError(Text.literal("The Immortal Snail could not be spawned."));
                        return 0;
                    }
                    context.getSource().sendFeedback(() -> Text.literal("The Immortal Snail has awakened."), false);
                    return Command.SINGLE_SUCCESS;
                }))
            )
        );
    }
}
