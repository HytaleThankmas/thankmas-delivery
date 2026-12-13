package acorn.thankmasdelivery.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DeliveryMessagesTest {
    @Test void destinationUsesTheCustomLocationAsWritten() {
        assertEquals("Delivery to Pip - Located in the workshop.",
            DeliveryMessages.destinationText("Pip", " Located in the workshop. "));
        assertEquals("Delivery to Pip - Can be found near the fountain",
            DeliveryMessages.destinationText("Pip", "Can be found near the fountain"));
    }

    @Test void missingLocationHasAStandaloneFallback() {
        assertEquals("Delivery to Pip - Location unknown", DeliveryMessages.destinationText("Pip", null));
        assertEquals("Delivery to Pip - Location unknown", DeliveryMessages.destinationText("Pip", "  "));
    }
}
