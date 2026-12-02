package acorn.thankmasdelivery.effect;

import acorn.thankmasdelivery.model.DeliveryIdentity;

import javax.annotation.Nullable;

public enum DeliveryEffect {
    SPEED_INCREASE(
        "Speed Increase",
        "Increases speed by 50%.",
        DeliveryEffectCategory.POSITIVE,
        "Parcel_Effect_Speed"
    ),
    JUMP_HEIGHT_INCREASE(
        "Jump Height Increase",
        "Increased jump height by 50%.",
        DeliveryEffectCategory.POSITIVE,
        null
    ),
    DASH_ONLY(
        "Dash Only",
        "Restricts movement, adds dash ability",
        DeliveryEffectCategory.NEUTRAL,
        "Parcel_Effect_Dash"
    ),
    BLINDNESS(
        "Blindness",
        "Prevents players from seeing 6 blocks in front of them",
        DeliveryEffectCategory.NEGATIVE,
        null
    ),
    CONSTANT_BOUNCE(
        "Constant Bounce",
        "Automatically bounces the carrier about two blocks high every time they land.",
        DeliveryEffectCategory.NEUTRAL,
        null
    ),
    HEAVY(
        "Heavy",
        "Reduces movement speed by 40%, prevents sprinting and jumping.",
        DeliveryEffectCategory.NEGATIVE,
        "Parcel_Effect_Heavy"
    ),
    GOBLIN(
        "Goblin",
        "Transforms you into a random Goblin, Goblin Boss, or Goblin Burner for this delivery.",
        DeliveryEffectCategory.NEUTRAL,
        null
    ),
    KWEEBEC(
        "Kweebec",
        "Transforms you into a Christmas Kweebec with a random green, blue, or pink outfit for this delivery.",
        DeliveryEffectCategory.NEUTRAL,
        null
    ),
    BIG(
        "Big",
        "Makes your Goblin or Kweebec form 50% larger.",
        DeliveryEffectCategory.NEGATIVE,
        null
    ),
    SMALL(
        "Small",
        "Makes your Goblin or Kweebec form half its normal size.",
        DeliveryEffectCategory.NEUTRAL,
        null
    ),
    STIFF_NECK(
        "Stiff Neck",
        "Reduces camera sensitivity by 90%",
        DeliveryEffectCategory.NEGATIVE,
        "Parcel_Effect_Stiff_Neck"
    ),
    OUT_OF_BREATH(
        "Out of Breath",
        "Keeps your stamina empty for this delivery.",
        DeliveryEffectCategory.NEGATIVE,
        "Parcel_Effect_Out_Of_Breath"
    ),
    SECOND_WIND(
        "Second Wind",
        "Keeps your stamina full for this delivery.",
        DeliveryEffectCategory.POSITIVE,
        "Parcel_Effect_Second_Wind"
    ),
    MOMENTUM(
        "Momentum",
        "Builds up to 50% extra speed over five seconds of movement. Stopping resets the boost.",
        DeliveryEffectCategory.POSITIVE,
        null
    ),
    SLIPPERY(
        "Slippery",
        "Makes you skid when stopping or turning sharply on the ground.",
        DeliveryEffectCategory.NEUTRAL,
        null
    ),
    UNSTABLE_KNEECAPS(
        "Unstable Kneecaps",
        "Alternates between 50% extra speed and 40% reduced speed every five seconds.",
        DeliveryEffectCategory.NEUTRAL,
        null
    ),
    BUTTERFINGERS(
        "Butterfingers",
        "Drops your parcel after every 10-15 seconds of carrying it.",
        DeliveryEffectCategory.NEUTRAL,
        null
    ),
    STICKY_GLOVES(
        "Sticky Gloves",
        "Prevents throwing your parcel. Hand it directly to the recipient.",
        DeliveryEffectCategory.NEUTRAL,
        null
    ),
    BOUNCY_PRESENT(
        "Bouncy Present",
        "Makes your thrown parcel rebound up to five times before settling.",
        DeliveryEffectCategory.NEUTRAL,
        null
    );

    private final String displayName;
    private final String description;
    private final DeliveryEffectCategory category;
    @Nullable
    private final String entityEffectId;

    DeliveryEffect(
        String displayName,
        String description,
        DeliveryEffectCategory category,
        @Nullable String entityEffectId
    ) {
        this.displayName = displayName;
        this.description = description;
        this.category = category;
        this.entityEffectId = entityEffectId;
    }

    public String displayName() {
        return displayName;
    }

    public String description() {
        return description;
    }

    public DeliveryEffectCategory category() {
        return category;
    }

    public boolean isTransformation() {
        return this == GOBLIN || this == KWEEBEC;
    }

    @Nullable
    public String entityEffectId(DeliveryIdentity identity) {
        return switch (this) {
            case GOBLIN, KWEEBEC -> DeliveryForms.effectId(this, identity);
            default -> entityEffectId;
        };
    }

    @Nullable
    public String entityEffectId() {
        return entityEffectId;
    }
}
