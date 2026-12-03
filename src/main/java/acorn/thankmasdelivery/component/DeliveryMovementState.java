package acorn.thankmasdelivery.component;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/** Keeps the delivery's movement timers and previous motion between ticks. */
public final class DeliveryMovementState implements Component<EntityStore> {
    private boolean jumping;
    private boolean onGround;
    public float movingSeconds;
    public float elapsedSeconds;
    public boolean wasMoving;
    public double lastMotionX;
    public double lastMotionZ;

    public boolean startedJumping(boolean jumpingNow) {
        boolean started = jumpingNow && !jumping;
        jumping = jumpingNow;
        return started;
    }

    public boolean landed(boolean onGroundNow) {
        boolean landed = onGroundNow && !onGround;
        onGround = onGroundNow;
        return landed;
    }

    public void reset() {
        jumping = false;
        onGround = false;
        movingSeconds = 0;
        elapsedSeconds = 0;
        wasMoving = false;
        lastMotionX = 0;
        lastMotionZ = 0;
    }

    @Override
    public DeliveryMovementState clone() {
        DeliveryMovementState copy = new DeliveryMovementState();
        copy.jumping = jumping;
        copy.onGround = onGround;
        copy.movingSeconds = movingSeconds;
        copy.elapsedSeconds = elapsedSeconds;
        copy.wasMoving = wasMoving;
        copy.lastMotionX = lastMotionX;
        copy.lastMotionZ = lastMotionZ;
        return copy;
    }
}
