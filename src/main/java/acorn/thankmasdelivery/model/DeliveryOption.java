package acorn.thankmasdelivery.model;

import acorn.thankmasdelivery.effect.DeliveryEffect;
import acorn.thankmasdelivery.effect.DeliveryEffectCategory;
import acorn.thankmasdelivery.effect.DeliveryEffectRules;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.random.RandomGenerator;

public record DeliveryOption(Set<DeliveryEffect> effects) {
    public static final int CHOICE_COUNT = 3;
    private static final int MAX_EFFECT_COUNT = 4;
    private static final int BLINDNESS_CHANCE_DENOMINATOR = 10;
    private static final int EASY_NEGATIVE_CHANCE_DENOMINATOR = 10;
    private static final int SIZE_CHANCE_DENOMINATOR = 10;
    private static final int[] MIN_POINTS = {1, 5, 9};
    private static final int[] MAX_POINTS = {4, 9, 12};
    private static final List<List<DeliveryOption>> CHOICES_BY_SLOT = buildChoicesBySlot();

    public DeliveryOption {
        if (effects.isEmpty() || effects.size() > MAX_EFFECT_COUNT || !DeliveryEffectRules.canOffer(effects)) {
            throw new IllegalArgumentException("A parcel needs 1-4 distinct compatible effects.");
        }
        // Enum order applies a transformation before Big/Small. Callers cannot change the set.
        effects = java.util.Collections.unmodifiableSet(EnumSet.copyOf(effects));
    }

    public int points() {
        return effects.stream().mapToInt(effect -> switch (effect.category()) {
            case POSITIVE -> 1;
            case NEUTRAL -> 2;
            case NEGATIVE -> 3;
        }).sum();
    }

    private boolean hasNegativeEffect() {
        return effects.stream().anyMatch(effect -> effect.category() == DeliveryEffectCategory.NEGATIVE);
    }

    private boolean hasSizeEffect() {
        return effects.contains(DeliveryEffect.BIG) || effects.contains(DeliveryEffect.SMALL);
    }

    /** Checks the point range for offer slot 0, 1, or 2. */
    private boolean fitsChoice(int choiceIndex) {
        int points = points();
        return choiceIndex >= 0 && choiceIndex < CHOICE_COUNT
            && points >= MIN_POINTS[choiceIndex] && points <= MAX_POINTS[choiceIndex]
            && (!effects.contains(DeliveryEffect.BLINDNESS) || choiceIndex == CHOICE_COUNT - 1);
    }

    public static List<DeliveryOption> randomChoices(RandomGenerator random) {
        List<DeliveryOption> choices = new ArrayList<>(CHOICE_COUNT);
        for (List<DeliveryOption> candidates : CHOICES_BY_SLOT) {
            // Easy: 10%, Medium: 50%, Hard: always at least one negative effect.
            boolean includeNegative = switch (choices.size()) {
                case 0 -> random.nextInt(EASY_NEGATIVE_CHANCE_DENOMINATOR) == 0;
                case 1 -> random.nextBoolean();
                default -> true;
            };
            // Exclude previous choices so overlapping point ranges cannot repeat a parcel.
            List<DeliveryOption> available = candidates.stream()
                .filter(candidate -> !choices.contains(candidate))
                .filter(candidate -> candidate.hasNegativeEffect() == includeNegative)
                .toList();
            if (choices.size() == CHOICE_COUNT - 1) {
                // Roll once per Hard offer: Blindness appears only 10% of the time.
                boolean includeBlindness = random.nextInt(BLINDNESS_CHANCE_DENOMINATOR) == 0;
                available = available.stream()
                    .filter(candidate -> candidate.effects().contains(DeliveryEffect.BLINDNESS) == includeBlindness)
                    .toList();
            }
            choices.add(chooseOption(available, random));
        }
        return List.copyOf(choices);
    }

    private static DeliveryOption chooseOption(List<DeliveryOption> available, RandomGenerator random) {
        // Choose the base parcel first so the number of size combinations cannot inflate their rarity.
        List<DeliveryOption> normal = available.stream().filter(option -> !option.hasSizeEffect()).toList();
        DeliveryOption selected = normal.get(random.nextInt(normal.size()));
        if (selected.effects().stream().noneMatch(DeliveryEffect::isTransformation)
            || random.nextInt(SIZE_CHANCE_DENOMINATOR) != 0) {
            return selected;
        }
        DeliveryEffect form = selected.effects().contains(DeliveryEffect.GOBLIN) ? DeliveryEffect.GOBLIN : DeliveryEffect.KWEEBEC;
        List<DeliveryOption> sized = available.stream()
            .filter(option -> option.hasSizeEffect() && option.effects().contains(form))
            .toList();
        if (sized.isEmpty()) {
            return selected;
        }
        // Split Big/Small evenly when both fit the difficulty and negative-effect roll.
        DeliveryEffect size = random.nextBoolean() ? DeliveryEffect.BIG : DeliveryEffect.SMALL;
        List<DeliveryOption> matching = sized.stream().filter(option -> option.effects().contains(size)).toList();
        List<DeliveryOption> variants = matching.isEmpty() ? sized : matching;
        return variants.get(random.nextInt(variants.size()));
    }

    private static List<List<DeliveryOption>> buildChoicesBySlot() {
        List<DeliveryOption> options = buildCompatibleOptions();
        List<List<DeliveryOption>> slots = new ArrayList<List<DeliveryOption>>(CHOICE_COUNT);
        for (int index = 0; index < CHOICE_COUNT; index++) {
            final int slot = index;
            slots.add(options.stream().filter(option -> option.fitsChoice(slot)).toList());
        }
        return List.copyOf(slots);
    }

    private static List<DeliveryOption> buildCompatibleOptions() {
        List<DeliveryOption> available = new ArrayList<>();
        DeliveryEffect[] allEffects = DeliveryEffect.values();
        for (int effectMask = 1; effectMask < (1 << allEffects.length); effectMask++) {
            if (Integer.bitCount(effectMask) > MAX_EFFECT_COUNT) {
                continue;
            }
            EnumSet<DeliveryEffect> effects = EnumSet.noneOf(DeliveryEffect.class);
            for (int effectIndex = 0; effectIndex < allEffects.length; effectIndex++) {
                if ((effectMask & (1 << effectIndex)) != 0) {
                    effects.add(allEffects[effectIndex]);
                }
            }
            if (DeliveryEffectRules.canOffer(effects)) {
                available.add(new DeliveryOption(effects));
            }
        }
        return List.copyOf(available);
    }
}
