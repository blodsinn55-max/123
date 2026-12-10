package de.blodsinn.immortalsnail.ai;

import de.blodsinn.immortalsnail.ImmortalSnail;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.passive.ArmadilloEntity;
import net.minecraft.entity.player.PlayerEntity;
import java.util.EnumSet;

public class ImmortalSnailGoal extends Goal {
    private final ArmadilloEntity snail;
    private PlayerEntity target;
    private int pathUpdateCooldown;

    public ImmortalSnailGoal(ArmadilloEntity snail) {
        this.snail = snail;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    private boolean isOurSnail() {
        return snail.getCommandTags().contains(ImmortalSnail.SNAIL_TAG);
    }

    @Override
    public boolean canStart() {
        if (!isOurSnail()) return false;
        target = snail.getWorld().getClosestPlayer(snail, 64.0);
        return target != null && target.isAlive() && !target.isSpectator();
    }

    @Override
    public boolean shouldContinue() {
        return isOurSnail() && target != null && target.isAlive()
            && !target.isSpectator() && snail.squaredDistanceTo(target) <= 64.0 * 64.0;
    }

    @Override
    public void start() { pathUpdateCooldown = 0; }

    @Override
    public void stop() {
        target = null;
        snail.getNavigation().stop();
    }

    @Override
    public void tick() {
        if (target == null || !target.isAlive()) return;
        snail.getLookControl().lookAt(target, 30.0F, 30.0F);
        if (--pathUpdateCooldown <= 0) {
            pathUpdateCooldown = 10;
            snail.getNavigation().startMovingTo(target, 1.15);
        }
        if (snail.getBoundingBox().expand(0.15).intersects(target.getBoundingBox())) {
            target.kill();
            snail.discard();
        }
    }
}
