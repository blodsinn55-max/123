package de.blodsinn.immortalsnail.mixin;

/**
 * Access to the synchronized surface orientation used by the server AI and
 * the client renderer. A negative value means this armadillo is not a snail.
 */
public interface SnailSurfaceAccess {
    int immortalSnail$getSurfaceDirectionId();
    void immortalSnail$setSurfaceDirectionId(int directionId);
}
