package acorn.thankmasdelivery.effect;

import acorn.thankmasdelivery.component.DeliveryAssignmentState;
import acorn.thankmasdelivery.model.DeliveryOption;
import com.hypixel.hytale.codec.ExtraInfo;
import org.bson.BsonDocument;
import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DeliveryEffectTest {
    @Test void retiredEffectIsUnavailableAndAllOfferSlotsStillWork() {
        assertThrows(IllegalArgumentException.class, () -> DeliveryEffectRules.parseSelection("Slippery"));
        var random = new Random(42);
        for (int i = 0; i < 50; i++) {
            var choices = DeliveryOption.randomChoices(random);
            assertEquals(3, choices.size());
            for (var choice : choices) {
                assertFalse(choice.effects().isEmpty());
                assertTrue(DeliveryEffectRules.canOffer(choice.effects()));
            }
        }
    }

    @Test void oldSavesIgnoreOnlyTheRetiredEffect() {
        var mixed = BsonDocument.parse("{\"Effects\":[\"SLIPPERY\",\"MOMENTUM\"]}");
        var single = BsonDocument.parse("{\"Effects\":[\"SLIPPERY\"]}");
        assertEquals(Set.of(DeliveryEffect.MOMENTUM),
            DeliveryAssignmentState.CODEC.decode(mixed, new ExtraInfo()).effects());
        var state = DeliveryAssignmentState.CODEC.decode(single, new ExtraInfo());
        assertTrue(state.effects().isEmpty());
        var saved = DeliveryAssignmentState.CODEC.encode(state, new ExtraInfo());
        assertTrue(DeliveryAssignmentState.CODEC.decode(saved, new ExtraInfo()).effects().isEmpty());
    }
}
