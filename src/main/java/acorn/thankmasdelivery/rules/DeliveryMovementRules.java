package acorn.thankmasdelivery.rules;

/** Calculates parcel movement boosts and speed cycles. */
public final class DeliveryMovementRules {
    private static final double JUMP_SPEED_MULTIPLIER = Math.sqrt(1.5);
    private static final double BOUNCE_VELOCITY = 11.8;

    private DeliveryMovementRules() {
    }

    public static float momentumMultiplier(float movingSeconds) {
        return 1f + 0.1f * (float) Math.floor(Math.clamp(movingSeconds, 0f, 5f));
    }

    public static float unstableMultiplier(float elapsedSeconds) {
        return elapsedSeconds % 10f < 5f ? 1.5f : 0.6f;
    }

    public static double verticalImpulse(boolean startedJump, boolean landed, boolean jumpBoost, boolean bounce, double jumpForce) {
        // If a jump and landing happen in the same update, apply the bounce once without adding a jump boost.
        if (landed && bounce) {
            return BOUNCE_VELOCITY;
        }
        if (!startedJump || !jumpBoost || !Double.isFinite(jumpForce) || jumpForce <= 0) {
            return 0;
        }
        return jumpForce * (JUMP_SPEED_MULTIPLIER - 1);
    }
}
